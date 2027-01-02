package com.genir.renderer.bridge.context;

import com.genir.renderer.overrides.GameState;
import com.genir.renderer.overrides.loading.textures.TextureData;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL30.*;

/** Shared source registry. Only the main render context creates and updates the array. */
public final class TextureAtlas {
    public static final boolean ENABLED = Boolean.getBoolean("fr.gpu") && Boolean.getBoolean("fr.atlas");
    private static final boolean STATS = Boolean.getBoolean("fr.gpu.stats");
    private final int side = Integer.highestOneBit(Math.max(64, Math.min(4096, Integer.getInteger("fr.atlas.pageSize", 4096))));
    private final long budget = (long)Math.max(0, Math.min(1024, Integer.getInteger("fr.atlas.mib", 256))) << 20;
    private final int layers = (int)Math.min(64, budget / AtlasCache.footprint(side, side));
    private final Map<Integer,AtlasCache.Image> sources = new HashMap<>();
    private final Map<Integer,Region> regions = new ConcurrentHashMap<>();
    private long used;
    private volatile boolean dirty;
    private volatile boolean disabled = layers == 0;
    private long changed;
    private int array;
    private AtlasCache cache;
    private CompletableFuture<AtlasCache.Plan> pending;
    private ByteBuffer staging;
    private final Map<String,Region> uploaded = new HashMap<>();
    private int rejected;
    private long spriteDraws, sprites, particleDraws, particles, changes;

    record Region(float u, float v, float w, float h, int layer, boolean clamp) {
        float code() { return (clamp ? 1 : -1) * (layer + 1); }
    }

    public void capture(String path, int id, TextureData data, boolean clamp) {
        if (disabled || id <= 0 || data.buffer == null || path == null || data.isDDS()) return;
        String p = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        int kind;
        if (p.contains("graphics/ships/") || p.contains("graphics/ship/") || p.contains("graphics/fighters/")) kind = 0;
        else if (p.contains("graphics/weapons/") || p.contains("graphics/missiles/")) kind = 1;
        else if (p.contains("graphics/fx/") || p.contains("graphics/particle") || p.contains("graphics/debris/")) kind = 2;
        else return;
        int w = data.width, h = data.height;
        int channels = data.hasAlpha ? 4 : 3;
        if (w < 1 || h < 1 || w > side - 2 * AtlasCache.PAD || h > side - 2 * AtlasCache.PAD ||
                data.buffer.remaining() != w * h * channels) return;
        var image = AtlasCache.Image.capture(kind, w, h, clamp, data.buffer, channels);
        synchronized (this) {
            invalidate(id);
            if (used + image.bytes() > budget || sources.size() >= 100000) { rejected++; return; }
            sources.put(id, image);
            used += image.bytes();
            dirty = true;
            changed = System.nanoTime();
        }
    }

    public synchronized void invalidate(int id) {
        var old = sources.remove(id);
        if (old != null) used -= old.bytes();
        regions.remove(id);
    }

    Region lookup(int id) { return disabled ? null : regions.get(id); }

    private static Path directory() {
        try {
            String path = System.getProperty("fr.atlas.cache");
            if ("off".equalsIgnoreCase(path)) return null;
            return path == null ? Path.of(System.getProperty("user.home"), ".cache", "starsector-fr", "atlas-v2") : Path.of(path);
        } catch (RuntimeException unavailable) { return null; }
    }

    void update() {
        if (disabled || !GameState.assetLoadingFinished || (!dirty && pending == null)) return;
        try {
            if (pending != null) {
                // AFAP 0.5.1 snapshots ordinary textures during title initialization.
                // Plan pages during loading, but keep GL_TEXTURE_2D_ARRAY out of
                // that snapshot until the game submits its first normal frame.
                if (!GameState.firstFrameSubmitted || !pending.isDone()) return;
                var plan = pending.join();
                pending = null;
                install(plan);
            }
            if (dirty) {
                if (!GLContext.getCapabilities().OpenGL33 || side > glGetInteger(GL_MAX_TEXTURE_SIZE)) {
                    disable("GL limits");
                    return;
                }
                if (cache == null) cache = new AtlasCache(side, Math.min(layers, glGetInteger(GL_MAX_ARRAY_TEXTURE_LAYERS)), directory());
                List<AtlasCache.Image> batch;
                synchronized (this) {
                    if (System.nanoTime() - changed < 250_000_000L) return;
                    batch = new ArrayList<>(sources.values());
                    dirty = false;
                }
                pending = CompletableFuture.supplyAsync(() -> cache.build(batch));
            }
        } catch (RuntimeException | LinkageError failure) {
            disable(failure.toString());
        }
    }

    private void disable(String why) {
        System.err.println("FR atlas fallback: " + why);
        disabled = true;
        close();
    }

    private void allocate() {
        array = glGenTextures();
        if (array == 0) throw new IllegalStateException("No texture array");
        glBindTexture(GL_TEXTURE_2D_ARRAY, array);
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MAX_LEVEL, AtlasCache.LEVEL);
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        int depth = Math.min(layers, glGetInteger(GL_MAX_ARRAY_TEXTURE_LAYERS));
        for (int l = 0; l <= AtlasCache.LEVEL; l++) {
            glTexImage3D(GL_TEXTURE_2D_ARRAY, l, GL_RGBA8, side >> l, side >> l, depth, 0, GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer)null);
            if (glGetTexLevelParameteri(GL_TEXTURE_2D_ARRAY, l, GL_TEXTURE_DEPTH) != depth)
                throw new IllegalStateException("Array storage unavailable");
        }
    }

    // A plan stores just the occupied rectangles. Empty atlas space never touches disk or the upload bus.
    void install(AtlasCache.Plan plan) {
        if (plan.pages().isEmpty()) return;
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D_ARRAY);
        int unpack = glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        var live = new HashMap<String,Region>();
        glPushClientAttrib(GL_CLIENT_PIXEL_STORE_BIT);
        try {
            glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
            glPixelStorei(GL_UNPACK_SKIP_IMAGES, 0);
            glPixelStorei(GL_UNPACK_IMAGE_HEIGHT, 0);
            if (array == 0) allocate();
            else glBindTexture(GL_TEXTURE_2D_ARRAY, array);
            for (var page : plan.pages()) {
                int offset = 0;
                for (var tile : page.tiles()) {
                    var img = tile.image();
                    var region = new Region((tile.x() + AtlasCache.PAD)/(float)side, (tile.y() + AtlasCache.PAD)/(float)side,
                            img.w()/(float)side, img.h()/(float)side, tile.layer(), img.clamp());
                    live.put(img.key(), region);
                    if (!region.equals(uploaded.get(img.key()))) copy(page.bytes(), offset, tile);
                    offset += img.bytes();
                }
            }
        } finally {
            glBindTexture(GL_TEXTURE_2D_ARRAY, previous);
            glPopClientAttrib();
            glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpack);
        }
        uploaded.clear();
        uploaded.putAll(live);
        synchronized (this) {
            regions.clear();
            sources.forEach((id, img) -> {
                Region r = uploaded.get(img.key());
                if (r != null) regions.put(id, r);
            });
        }
        long hits = plan.pages().stream().filter(AtlasCache.Page::hit).count();
        System.out.println("FR atlas ready: textures=" + regions.size() + " pages=" + plan.pages().size()
                + " cached=" + hits + " reusedSlots=" + plan.reused() + " skipped=" + (rejected + plan.skipped())
                + " side=" + side + " layers=" + layers);
    }

    private void copy(byte[] bytes, int offset, AtlasCache.Tile tile) {
        int w = tile.image().width(), h = tile.image().height();
        if (staging == null || staging.capacity() < w*h*4) staging = BufferUtils.createByteBuffer(w*h*4);
        for (int l = 0; l <= AtlasCache.LEVEL; l++) {
            int size = w*h*4;
            staging.clear().put(bytes, offset, size).flip();
            glTexSubImage3D(GL_TEXTURE_2D_ARRAY, l, tile.x() >> l, tile.y() >> l, tile.layer(),
                    w, h, 1, GL_RGBA, GL_UNSIGNED_BYTE, staging);
            offset += size;
            w >>= 1;
            h >>= 1;
        }
    }

    int texture() { return array; }

    void count(boolean sprite, int instances, int switches) {
        if (!STATS) return;
        if (sprite) { sprites += instances; spriteDraws++; changes += switches; }
        else { particles += instances; particleDraws++; }
        long n = spriteDraws + particleDraws;
        if (n == 1 || n % 1000 == 0) System.out.println("FR atlas draws: sprites=" + sprites + " batches=" + spriteDraws
                + " textureChanges=" + changes + " particles=" + particles + " batches=" + particleDraws);
    }

    synchronized void close() {
        disabled = true;
        if (array != 0) glDeleteTextures(array);
        array = 0;
        sources.clear();
        uploaded.clear();
        regions.clear();
        staging = null;
    }
}
