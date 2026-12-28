package com.genir.renderer.overrides.loading.textures;

import com.genir.renderer.bridge.context.ContextManager;
import com.genir.renderer.overrides.loading.ResourceHandleAdapter;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.*;
import java.util.function.Function;
import java.nio.file.*;
import javax.imageio.ImageIO;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GLContext;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL14.GL_GENERATE_MIPMAP;

/** Optional SPP normal maps. Preserve FR's PNG analysis, including colors and the RGBA fallback. */
public final class NormalMaps extends TextureData {
    private static final int TARGET = GL_TEXTURE_2D, BC7 = 0x8e8c;
    private static volatile Function<byte[],byte[]> reader;
    private static Path directory;
    private final byte[] source, blocks;

    private NormalMaps(byte[] png, byte[] dds) {
        source = png;
        blocks = dds;
        var header = ByteBuffer.wrap(dds).order(ByteOrder.LITTLE_ENDIAN);
        width = imageWidth = header.getInt(16);
        height = imageHeight = header.getInt(12);
        hasAlpha = true;
        mean = new Color(header.getInt(64), true);
        weighted = new Color(header.getInt(68), true);
        median = new Color(header.getInt(72), true);
    }

    public static boolean enable(Function<byte[],byte[]> lookup, Path cache) {
        boolean supported = ContextManager.getThreadContext().exec.get(context -> {
            var caps = GLContext.getCapabilities();
            return caps.OpenGL42 || caps.GL_ARB_texture_compression_bptc;
        });
        if (supported) {
            directory = cache;
            reader = lookup;
        }
        return supported;
    }

    // AFAP may have restored the game without running the initial GraphicsLib pass.
    public static void resume() {
        if (reader != null || !Boolean.getBoolean("starsector.prepatcher.agentActive")) return;
        try {
            var type = Class.forName("com.fs.starfarer.api.StarsectorPrepatcherNormalCache",
                    false, NormalMaps.class.getClassLoader());
            type.getMethod("resumeBc7", Class.class).invoke(null, NormalMaps.class);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            // SPP without the optional interface.
        }
    }

    private static boolean rgba(TextureData data) {
        return data.hasAlpha && data.width == data.imageWidth && data.height == data.imageHeight
                && data.buffer != null && data.buffer.remaining() == 4L * data.width * data.height;
    }

    public static ByteBuffer pixels(BufferedImage image, int[] colors) {
        var data = TextureBuilder.readAndAnalyzeImage(image);
        if (!rgba(data)) return null;
        colors[0] = data.mean.getRGB();
        colors[1] = data.weighted.getRGB();
        colors[2] = data.median.getRGB();
        return data.buffer;
    }

    // Called on the loading thread. Only the renderer touches the GL binding.
    public static ByteBuffer mipmaps(ByteBuffer pixels, int width, int height) {
        int size = 0;
        for (int w = width, h = height;; w = Math.max(1,w/2), h = Math.max(1,h/2)) {
            size += w * h * 4;
            if (w == 1 && h == 1) break;
        }
        var result = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder()).put(pixels.duplicate());
        if (!result.hasRemaining()) return result.flip();
        return ContextManager.getThreadContext().exec.get(context -> {
            int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
            int id = glGenTextures();
            if (id == 0) return null;
            try {
                glBindTexture(TARGET, id);
                glTexParameteri(TARGET, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
                glTexParameteri(TARGET, GL_GENERATE_MIPMAP, 1);
                glTexImage2D(TARGET, 0, GL_RGBA, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
                int w = width, h = height;
                for (int level = 1; w > 1 || h > 1; level++) {
                    w = Math.max(1, w / 2);
                    h = Math.max(1, h / 2);
                    glGetTexImage(TARGET, level, GL_RGBA, GL_UNSIGNED_BYTE, result);
                    result.position(result.position() + 4 * w * h);
                }
                return glGetError() == GL_NO_ERROR ? result.flip() : null;
            } catch (RuntimeException | LinkageError unavailable) {
                return null;
            } finally {
                glBindTexture(TARGET, previous);
                glDeleteTextures(id);
            }
        });
    }

    /** Null leaves the selected stream untouched for the original reader. */
    public static TextureData read(String type, String name, InputStream input) throws IOException {
        var lookup = reader;
        if (lookup == null || name == null || !name.startsWith("cache/") || !name.endsWith("_normal.png")
                || name.indexOf("___", 6) < 0 || name.indexOf('/', 6) >= 0
                || name.indexOf('\\') >= 0 || name.indexOf(':') >= 0
                || "TEXTURE_ALPHA_ADDER".equals(type)) return null;
        Path expected = directory.resolve(name.substring(6));
        if (input instanceof ResourceHandleAdapter adapter) {
            Path path = adapter.getFilePath();
            if (path == null || !expected.equals(path.toAbsolutePath().normalize())) return null;
        } else if (!Files.isRegularFile(expected, LinkOption.NOFOLLOW_LINKS)) return null;
        byte[] source;
        try (input) { source = input.readAllBytes(); }
        try {
            // After startup the loader may supply a stream without a path. Keep a shadowing mod's PNG intact.
            boolean matches = input instanceof ResourceHandleAdapter || (Files.size(expected) == source.length
                    && java.util.Arrays.equals(source, Files.readAllBytes(expected)));
            var dds = matches ? lookup.apply(source) : null;
            var png = ByteBuffer.wrap(source);
            if (dds != null && source.length >= 26 && png.getShort(24) == 0x0806
                    && fits(dds, png.getInt(16), png.getInt(20))) return new NormalMaps(source, dds);
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            // Preserve the actual selected PNG.
        }
        return decode(source);
    }

    private static TextureData decode(byte[] source) throws IOException {
        return TextureBuilder.readAndAnalyzeImage(ImageIO.read(new ByteArrayInputStream(source)));
    }

    static boolean fits(byte[] dds, int w, int h) {
        if (dds.length < 148 || w < 1 || h < 1 || w > 8192 || h > 8192) return false;
        var header = ByteBuffer.wrap(dds).order(ByteOrder.LITTLE_ENDIAN);
        if (header.getInt(128) != 98 || header.getInt(12) != h || header.getInt(16) != w) return false;
        int n = 0, size = 148;
        for (;; w = Math.max(w/2,1), h = Math.max(h/2,1)) {
            size += bytes(w,h);
            n++;
            if (w == 1 && h == 1) return dds.length == size && header.getInt(28) == n;
        }
    }

    private static int bytes(int w, int h) {
        return 16 * ((w + 3) / 4) * ((h + 3) / 4);
    }

    // The dimensions are final at submission. An explicit format query must use FR's GL
    // getter because the render command may still have to fall back to RGBA.
    private static final int RENDERER_FORMAT = Integer.MIN_VALUE;

    public static Integer format(int value) {
        return value == RENDERER_FORMAT ? null : Integer.valueOf(value);
    }

    public static boolean upload(String name, int id, TextureData data) {
        if (!(data instanceof NormalMaps normal)) return false;
        var ctx = ContextManager.getThreadContext();
        com.genir.renderer.bridge.commands.GL11.glBindTexture(TARGET, id);
        com.genir.renderer.bridge.commands.GL11.glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        ctx.textureTracker.updateTextureData(id, 0, RENDERER_FORMAT, data.width, data.height);
        ctx.exec.execute((context, params, offset) -> {
            if (!normal.uploadLevels(name)) {
                try {
                    var fallback = decode(normal.source);
                    TextureSetup.configureOnServer(name);
                    glTexImage2D(TARGET, 0, GL_RGBA, normal.width, normal.height, 0, GL_RGBA, GL_UNSIGNED_BYTE, fallback.buffer);
                } catch (IOException error) {
                    throw new UncheckedIOException(name, error);
                }
            }
        });
        return true;
    }

    private boolean uploadLevels(String name) {
        try {
            var buffer = ByteBuffer.allocateDirect(blocks.length - 148).order(ByteOrder.nativeOrder());
            buffer.put(blocks, 148, buffer.capacity()).flip();
            glTexParameteri(TARGET, GL_GENERATE_MIPMAP, 0);
            for (int w = width, h = height, i = 0;; w = Math.max(w/2,1), h = Math.max(h/2,1), i++) {
                buffer.limit(buffer.position() + bytes(w,h));
                GL13.glCompressedTexImage2D(TARGET, i, BC7, w, h, 0, buffer);
                buffer.position(buffer.limit());
                if (w == 1 && h == 1) break;
            }
            TextureSetup.configureOnServer(name);
            return glGetError() == GL_NO_ERROR;
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }
}
