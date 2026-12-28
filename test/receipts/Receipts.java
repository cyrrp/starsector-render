import com.genir.renderer.bridge.context.*;
import com.genir.renderer.overrides.loading.textures.*;
import java.nio.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

public class Receipts {
    static final byte[] first = {1, 2, 3}, second = {1, 2, 4};
    static final byte[] scratch = new byte[2];
    static final TextureData data = new TextureData();
    static boolean restoreAfterRead;
    static final Callable<byte[]> read = () -> {
        byte[] bytes = DDSIntegration.readTextureBytes(data);
        if (restoreAfterRead) Files.write(data.ddsImagePath, first);
        return bytes;
    };
    static byte[] accepted;
    static final Consumer<byte[]> commit = bytes -> accepted = bytes;

    static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    static byte[] digest(byte[] bytes) throws Exception {
        var sha = MessageDigest.getInstance("SHA-256");
        sha.update(ByteBuffer.allocate(20).putInt(3).putInt(5).putInt(4).putInt(8).putInt(2).array());
        return sha.digest(bytes);
    }

    static DeferredDDS manage(Context c, int id) throws Exception {
        c.textureManager.manageTexture(c, 3553, id, data, read, commit);
        var r = DeferredDDS.capture(data, id);
        check(r != null && r.pending() && r.matches(id, 3, 5, 4, 8), "pending " + id);
        return r;
    }

    static void bind(Context c, int id) {
        c.textureManager.glBindTexture(c, 3553, id);
        c.exec.wait((context, args, index) -> {});
    }

    static void test(Context c, Path file) throws Exception {
        check(DeferredDDS.decoder().contains("stub7938"), "driver identity");
        org.lwjgl.opengl.GL11.missing = true;
        check(DeferredDDS.decoder() == null, "incomplete driver identity");
        org.lwjgl.opengl.GL11.missing = false;
        data.imagePath = file.resolveSibling("image.png");
        data.ddsImagePath = Files.write(file, first);
        data.imageWidth = 3; data.imageHeight = 5; data.width = 4; data.height = 8; data.mipCount = 2;
        var r = manage(c, 5);
        var other = new TextureData();
        other.ddsImagePath = file;
        check(DeferredDDS.capture(other, 5) == null && DeferredDDS.capture(data, 6) == null, "carrier or id");
        check(!r.matches(6,3,5,4,8) && !r.matches(5,2,5,4,8) && !r.matches(5,3,6,4,8)
                && !r.matches(5,3,5,8,8) && !r.matches(5,3,5,4,9), "caller dimensions");
        data.ddsImagePath = file.resolveSibling("other.dds");
        check(!r.matches(5,3,5,4,8), "changed path");
        data.ddsImagePath = file;
        data.mipCount++;
        check(!r.matches(5,3,5,4,8), "changed levels");
        data.mipCount--;
        data.width++;
        check(!r.matches(5,3,5,4,8), "changed carrier");
        data.width--;
        data.buffer = ByteBuffer.allocate(1);
        check(!r.matches(5,3,5,4,8) && DeferredDDS.capture(data,5) == null, "buffer");
        data.buffer = null;
        check(Arrays.equals(r.content(scratch), digest(first)) && accepted == null, "original content");
        Files.write(file, second);
        check(Arrays.equals(r.content(scratch), digest(second)), "same-length replacement");

        var early = manage(c, 6);
        r.observe();
        bind(c, 6);
        check(!early.pending() && early.content(scratch) == null && DeferredDDS.capture(data,6) == null
                && early.uploaded() == null && r.uploaded() == null, "early or foreign bind");
        // Stage a real FR read. Change the file again before FR executes the queued commit.
        accepted = null;
        restoreAfterRead = true;
        c.textureManager.glBindTexture(c, 3553, 5);
        check(!r.pending() && r.uploaded() == null, "bind before commit");
        c.exec.wait((context, args, index) -> {});
        restoreAfterRead = false;
        check(Arrays.equals(Files.readAllBytes(file), first), "restored on disk");
        var mark = DeferredDDS.class.getDeclaredMethod("readback", Context.class, int.class, int.class, int.class);
        mark.setAccessible(true);
        check(r.uploaded() == null, "commit without a read");
        mark.invoke(null, c, 6, 4, 8);
        check(r.uploaded() == null, "different binding");
        mark.invoke(null, c, 5, 4, 7);
        check(r.uploaded() == null, "different geometry");
        mark.invoke(null, c, 5, 4, 8);
        check(Arrays.equals(accepted, second) && Arrays.equals(r.uploaded(), digest(second)), "committed bytes");

        c.textureManager.textureModified(5);
        check(r.uploaded() == null, "overwritten texture");
        var deleted = manage(c, 7);
        c.textureManager.glDeleteTextures(7);
        check(!deleted.pending() && deleted.content(scratch) == null && DeferredDDS.capture(data,7) == null, "delete");
        var replaced = manage(c, 8);
        replaced.observe();
        var fresh = manage(c, 8); // Same id, data and functions, new callback record.
        check(!replaced.pending() && replaced.content(scratch) == null, "replaced callback");
        bind(c, 8);
        check(replaced.uploaded() == null && fresh.uploaded() == null, "stale observer");
        var ended = manage(c, 9);
        ended.observe();
        DeferredDDS.end();
        bind(c, 9);
        check(ended.uploaded() == null, "end");
        var stale = manage(c, 10);
        var next = ContextManager.createMainContext();
        try {
            manage(next, 10);
            check(!stale.matches(10,3,5,4,8), "changed manager");
        } finally {
            next.textureManager.shutdown();
            next.exec.shutdown();
        }
    }

    public static void main(String[] args) throws Exception {
        org.lwjgl.opengl.GL11.stub();
        var file = Files.createTempFile("receipt", ".dds");
        var c = ContextManager.createMainContext();
        try {
            test(c, file);
            System.out.println("PASS deferred DDS identity, invalidation and commit bytes");
        } finally {
            DeferredDDS.end();
            c.textureManager.shutdown();
            c.exec.shutdown();
            Files.deleteIfExists(file);
        }
    }
}
