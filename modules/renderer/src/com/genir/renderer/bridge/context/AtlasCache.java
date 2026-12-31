package com.genir.renderer.bridge.context;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.CRC32C;

/** CPU-only atlas preparation. No GL names or machine paths enter the cache. */
final class AtlasCache {
    static final int LEVEL = 3, PAD = 1 << LEVEL;
    private static final int MAGIC = 0x46524132; // Invalidate on format or sampling changes.
    private final Path directory;
    private final int side, limit;

    AtlasCache(int side, int limit, Path directory) {
        this.side = side;
        this.limit = limit;
        this.directory = directory;
    }

    record Image(String key, int kind, int w, int h, boolean clamp, byte[] pixels) {
        int width() { return aligned(w); }
        int height() { return aligned(h); }
        private static int aligned(int n) { return (n + 3 * PAD - 1) & -PAD; }
        int bytes() { return footprint(width(), height()); }

        static Image capture(int kind, int w, int h, boolean clamp, ByteBuffer input, int channels) {
            byte[] pixels = new byte[w * h * channels];
            input.duplicate().get(pixels);
            var digest = sha();
            digest.update(ByteBuffer.allocate(20).putInt(MAGIC).putInt(kind).putInt(w).putInt(h)
                    .putInt(clamp ? 1 : 0).array());
            return new Image(HexFormat.of().formatHex(digest.digest(pixels)), kind, w, h, clamp, pixels);
        }
    }

    static int footprint(int width, int height) {
        int size = 0;
        for (int level = 0; level <= LEVEL; level++) size += (width >> level) * (height >> level) * 4;
        return size;
    }

    record Tile(Image image, int layer, int x, int y) {}
    record Page(int layer, List<Tile> tiles, byte[] bytes, boolean hit) {}
    record Plan(List<Page> pages, int skipped, int reused) {}

    private static MessageDigest sha() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    // A coarse occupancy grid keeps live slots fixed when mods are added or removed.
    private final class Layer {
        final int index;
        final BitSet occupied = new BitSet();
        final List<Tile> tiles = new ArrayList<>();
        final int cells = side / PAD;
        int kind = -1;

        Layer(int index) { this.index = index; }

        boolean place(Image image, int x, int y) {
            if (x < 0 || y < 0 || x > side - image.width() || y > side - image.height()
                    || x % PAD != 0 || y % PAD != 0) return false;
            int w = image.width() / PAD, h = image.height() / PAD;
            int origin = (y / PAD) * cells + x / PAD;
            for (int row = 0; row < h; row++) {
                int start = origin + row * cells;
                int blocked = occupied.nextSetBit(start);
                if (blocked >= 0 && blocked < start + w) return false;
            }
            for (int row = 0; row < h; row++) {
                int start = origin + row * cells;
                occupied.set(start, start + w);
            }
            if (kind == -1) kind = image.kind();
            tiles.add(new Tile(image, index, x, y));
            return true;
        }

        boolean fit(Image image) {
            int w = image.width() / PAD;
            for (int row = 0; row <= cells - image.height() / PAD; row++) {
                int end = (row + 1) * cells;
                for (int at = occupied.nextClearBit(row * cells); at <= end - w;) {
                    int next = occupied.nextSetBit(at);
                    if (next >= 0 && next < at + w) at = occupied.nextClearBit(next);
                    else if (place(image, (at % cells) * PAD, row * PAD)) return true;
                    else at = occupied.nextClearBit(at + 1);
                }
            }
            return false;
        }
    }

    Plan build(Collection<Image> inputs) {
        Map<String,Image> remaining = new HashMap<>();
        for (Image image : inputs) remaining.put(image.key, image);
        var layers = new Layer[limit];
        for (int i = 0; i < limit; i++) layers[i] = new Layer(i);
        int original = remaining.size();
        if (directory != null) restore(layers, remaining);
        int reused = original - remaining.size();
        var sorted = new ArrayList<>(remaining.values());
        sorted.sort(Comparator.comparingInt(Image::kind)
                .thenComparing(Comparator.comparingInt(Image::height).reversed())
                .thenComparing(Comparator.comparingInt(Image::width).reversed()).thenComparing(Image::key));
        int skipped = 0;
        for (Image image : sorted) {
            boolean placed = false;
            // Prefer pages of the same kind, then an empty page, then use spare space.
            for (int pass = 0; pass < 3 && !placed; pass++) {
                for (Layer layer : layers) {
                    int priority = layer.kind == image.kind ? 0 : layer.kind == -1 ? 1 : 2;
                    if (priority == pass && layer.fit(image)) { placed = true; break; }
                }
            }
            if (!placed) skipped++;
        }
        var pages = new ArrayList<Page>();
        for (Layer layer : layers) {
            if (layer.tiles.isEmpty()) continue;
            layer.tiles.sort(Comparator.comparingInt(Tile::y).thenComparingInt(Tile::x));
            pages.add(prepare(layer));
        }
        if (directory != null && (original != reused || skipped > 0 || pages.stream().anyMatch(p -> !p.hit)))
            saveLayout(pages);
        return new Plan(pages, skipped, reused);
    }

    private void restore(Layer[] layers, Map<String,Image> remaining) {
        try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(directory.resolve("layout.bin"))))) {
            if (in.readInt() != MAGIC || in.readInt() != side) return;
            int n = in.readInt();
            if (n < 0 || n > 100000) return;
            for (int i = 0; i < n; i++) {
                String key = HexFormat.of().formatHex(in.readNBytes(32));
                int layer = in.readInt(), x = in.readInt(), y = in.readInt();
                Image image = remaining.get(key);
                if (image != null && layer >= 0 && layer < limit && layers[layer].place(image, x, y))
                    remaining.remove(key);
            }
        } catch (IOException | SecurityException ignored) {
            // A missing or partial layout just leaves more images to pack.
        }
    }

    private void saveLayout(List<Page> pages) {
        save("layout.bin", out -> {
            out.writeInt(MAGIC);
            out.writeInt(side);
            out.writeInt(pages.stream().mapToInt(p -> p.tiles.size()).sum());
            for (var page : pages) for (var tile : page.tiles) {
                out.write(HexFormat.of().parseHex(tile.image.key));
                out.writeInt(tile.layer);
                out.writeInt(tile.x);
                out.writeInt(tile.y);
            }
        });
    }

    private Page prepare(Layer layer) {
        var hash = sha();
        int size = 0;
        for (var tile : layer.tiles) {
            hash.update(HexFormat.of().parseHex(tile.image.key));
            hash.update(ByteBuffer.allocate(8).putInt(tile.x).putInt(tile.y).array());
            size += tile.image.bytes();
        }
        byte[] signature = hash.digest();
        byte[] bytes = new byte[size];
        String name = "layer-" + layer.index + ".bin";
        if (directory != null) {
            try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(directory.resolve(name))))) {
                if (Arrays.equals(signature, in.readNBytes(32))) {
                    in.readFully(bytes);
                    if (in.readLong() == checksum(bytes) && in.read() == -1)
                        return new Page(layer.index, layer.tiles, bytes, true);
                }
            } catch (IOException | SecurityException ignored) { }
        }
        int offset = 0;
        for (var tile : layer.tiles) {
            expand(tile.image, bytes, offset);
            offset += tile.image.bytes();
        }
        if (directory != null) save(name, out -> {
            out.write(signature);
            out.write(bytes);
            out.writeLong(checksum(bytes));
        });
        return new Page(layer.index, layer.tiles, bytes, false);
    }

    private static long checksum(byte[] bytes) {
        var crc = new CRC32C();
        crc.update(bytes, 0, bytes.length);
        return crc.getValue();
    }

    private interface Writer { void write(DataOutputStream out) throws IOException; }

    private void save(String name, Writer writer) {
        try {
            Files.createDirectories(directory);
            Path tmp = Files.createTempFile(directory, "atlas-", ".tmp");
            try {
                try (var out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))) {
                    writer.write(out);
                }
                try {
                    Files.move(tmp, directory.resolve(name), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, directory.resolve(name), StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException | SecurityException ignored) {
            // An unwritable cache must never disable rendering.
        }
    }

    private static int edge(int n, int size, boolean clamp) {
        return clamp ? Math.min(size - 1, Math.max(0, n)) : Math.floorMod(n, size);
    }

    // Pad and downsample each rectangle independently. One texel of gutter remains at the last level.
    private static void expand(Image image, byte[] dst, int start) {
        int width = image.width(), height = image.height();
        int channels = image.pixels.length / (image.w * image.h);
        int out = start;
        for (int y = 0; y < height; y++) {
            int row = edge(y - PAD, image.h, image.clamp) * image.w;
            for (int x = 0; x < width; x++) {
                int p = (row + edge(x - PAD, image.w, image.clamp)) * channels;
                dst[out++] = image.pixels[p];
                dst[out++] = image.pixels[p + 1];
                dst[out++] = image.pixels[p + 2];
                dst[out++] = channels == 4 ? image.pixels[p + 3] : (byte)255;
            }
        }
        for (int level = 1; level <= LEVEL; level++) {
            int base = out;
            int pitch = width * 4;
            for (int y = 0; y < height; y += 2) {
                for (int x = 0; x < width; x += 2) {
                    int p = start + y * pitch + x * 4;
                    for (int c = p; c < p + 4; c++) {
                        int sum = (dst[c]&255) + (dst[c+4]&255) + (dst[c+pitch]&255) + (dst[c+pitch+4]&255);
                        dst[out++] = (byte)((sum + 2) >> 2);
                    }
                }
            }
            start = base;
            width >>= 1;
            height >>= 1;
        }
    }
}
