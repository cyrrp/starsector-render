package com.genir.renderer.bridge.context;

import com.genir.renderer.overrides.loading.ResourceLoaderLock;
import com.genir.renderer.overrides.loading.textures.TextureData;
import org.lwjgl.opengl.GL11;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.*;
import java.util.Map;

/** An optional observation of FR's existing lazy upload. It never binds or replaces the loader. */
public final class DeferredDDS {
    // Implemented by FR's manager and its existing callback record at build time.
    interface Registry { Object pendingDDS(int id, Object carrier); }
    interface Upload { TextureData texData(); }

    static Object lookup(int id, Object carrier, Enum<?>[] states, Map<Integer, ?> callbacks) {
        if (id <= 0 || id >= states.length || states[id] == null || !states[id].name().equals("UNLOADED"))
            return null;
        var callback = (Upload) callbacks.get(id);
        return callback != null && callback.texData() == carrier ? callback : null;
    }

    private static volatile DeferredDDS observing;
    private final TextureManager manager;
    private final Object callback;
    private final TextureData data;
    private final Path path;
    private final int id, w, h, tw, th, levels;
    private volatile byte[] uploaded;
    private volatile boolean read;

    private DeferredDDS(TextureManager manager, Object callback, TextureData data, int id) {
        this.manager = manager;
        this.callback = callback;
        this.data = data;
        this.path = data.ddsImagePath;
        this.id = id;
        w = data.imageWidth;
        h = data.imageHeight;
        tw = data.width;
        th = data.height;
        levels = data.mipCount;
    }

    public static DeferredDDS capture(Object carrier, int id) {
        if (!(carrier instanceof TextureData data) || data.getClass() != TextureData.class
                || !data.isDDS() || data.buffer != null) return null;
        synchronized (ResourceLoaderLock.executorLock) {
            var manager = ContextManager.getThreadContext().textureManager;
            var callback = ((Registry) manager).pendingDDS(id, data);
            return callback != null ? new DeferredDDS(manager, callback, data, id) : null;
        }
    }

    public boolean matches(int texture, int width, int height, int pitch, int rows) {
        return texture == id && width == w && height == h && pitch == tw && rows == th
                && data.imageWidth == w && data.imageHeight == h && data.width == tw && data.height == th
                && data.mipCount == levels && data.buffer == null && path.equals(data.ddsImagePath)
                && manager == ContextManager.getThreadContext().textureManager;
    }

    public boolean pending() {
        synchronized (ResourceLoaderLock.executorLock) {
            return ((Registry) manager).pendingDDS(id, data) == callback;
        }
    }

    // Once per traversal on the render thread, without binding a texture or changing the state cache.
    public static String decoder() {
        return ContextManager.getThreadContext().exec.get(context -> {
            StringBuilder id = new StringBuilder(com.genir.renderer.Version.getVersion());
            for (int name : new int[]{GL11.GL_VENDOR, GL11.GL_RENDERER, GL11.GL_VERSION}) {
                String value = GL11.glGetString(name);
                if (value == null || value.isBlank()) return null;
                id.append('\0').append(value);
            }
            return id.toString();
        });
    }

    private MessageDigest digest() throws NoSuchAlgorithmException {
        var sha = MessageDigest.getInstance("SHA-256");
        sha.update(ByteBuffer.allocate(20).putInt(w).putInt(h).putInt(tw).putInt(th).putInt(levels).array());
        return sha;
    }

    public byte[] content(byte[] buffer) throws IOException, NoSuchAlgorithmException {
        if (buffer.length == 0) return null;
        if (!pending() || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return null;
        var sha = digest();
        try (var in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            for (int n; (n = in.read(buffer)) > 0;) sha.update(buffer, 0, n);
        }
        return pending() ? sha.digest() : null;
    }

    // Only the synchronous normal pass may arm one upload at a time. No render-thread locks.
    public void observe() {
        if (pending()) observing = this;
    }

    public static void committed(Object callback, byte[] bytes) {
        var source = observing;
        if (source != null && source.callback == callback) {
            try {
                source.uploaded = source.digest().digest(bytes);
            } catch (NoSuchAlgorithmException unavailable) {
                // No proof for this upload.
            }
        }
    }

    // FR already queries these values for its FBO read. Do not query GL a second time.
    static void readback(Context context, int id, int width, int height) {
        var source = observing;
        if (source != null && context.textureManager == source.manager)
            source.read = source.uploaded != null && source.id == id && source.tw == width && source.th == height;
    }

    static void modified(TextureManager owner, int id) {
        var source = observing;
        if (source != null && owner == source.manager && id == source.id) observing = null;
    }

    public byte[] uploaded() {
        if (observing != this || !read) return null;
        return uploaded;
    }

    public static void end() {
        observing = null;
    }
}
