import com.genir.renderer.bridge.context.ContextManager;
import com.genir.renderer.overrides.loading.textures.*;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL11;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.Arrays;
import java.nio.*;
import java.nio.file.*;
import javax.imageio.ImageIO;

public class Normals {
    static final String NAME = "cache/part___SHIP_normal.png";

    static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    static int format() {
        return com.genir.renderer.bridge.commands.GL11.glGetTexLevelParameteri(3553,0,4099);
    }

    public static void main(String[] args) throws Exception {
        var c = ContextManager.createMainContext();
        try {
            ImageIO.setUseCache(false);
            var file = Path.of("part___SHIP_normal.png").toAbsolutePath();
            var image = new BufferedImage(8,8,BufferedImage.TYPE_4BYTE_ABGR);
            image.setRGB(1,1,0xff882233);
            ImageIO.write(image,"png",file.toFile());
            byte[] png = Files.readAllBytes(file);
            var stream = new ByteArrayInputStream(png);
            check(!NormalMaps.enable(bytes -> null, file.getParent()));
            check(NormalMaps.read("",NAME,stream) == null);
            GLContext.getCapabilities().GL_ARB_texture_compression_bptc = true;
            var dds = ByteBuffer.allocate(148+112).order(ByteOrder.LITTLE_ENDIAN);
            dds.putInt(12,8).putInt(16,8).putInt(28,4).putInt(128,98);
            check(NormalMaps.enable(bytes -> Arrays.equals(png,bytes) ? dds.array() : null, file.getParent()));
            check(NormalMaps.read("TEXTURE_ALPHA_ADDER",NAME,stream) == null);
            Files.write(file.resolveSibling("other_normal.png"),png);
            check(NormalMaps.read("","cache/other_normal.png",stream) == null);
            check(NormalMaps.read("","cache/../part___SHIP_normal.png",stream) == null);
            check(stream.available() == png.length);
            dds.putInt(28,3);
            var plain = NormalMaps.read("",NAME,stream);
            check(plain.getClass() == TextureData.class);
            dds.putInt(28,4).putInt(64,plain.mean.getRGB()).putInt(68,plain.weighted.getRGB())
                    .putInt(72,plain.median.getRGB());
            var packed = NormalMaps.read("",NAME,new ByteArrayInputStream(png));
            check(packed instanceof NormalMaps && !packed.isDDS() && packed.buffer == null
                    && packed.width == plain.width && packed.height == plain.height
                    && packed.imageWidth == plain.imageWidth && packed.imageHeight == plain.imageHeight
                    && packed.hasAlpha == plain.hasAlpha
                    && packed.mean.equals(plain.mean) && packed.median.equals(plain.median)
                    && packed.weighted.equals(plain.weighted));

            Files.write(file,new byte[]{1,2});
            var shadow = NormalMaps.read("",NAME,new ByteArrayInputStream(png));
            check(shadow.getClass() == TextureData.class && plain.buffer.equals(shadow.buffer));
            Files.write(file,png);
            TextureBuilder.uploadTexture(NAME,1,packed);
            check(c.textureTracker.getTextureData(c,3553,0,4096) == 8);
            check(format() == 0x8e8c && GL13.calls == 4 && GL11.png == 0);
            GL11.error = 1282;
            TextureBuilder.uploadTexture(NAME,2,packed);
            check(format() == 6408 && GL11.png == 1);
            // The previous upload cannot publish a format over a newer use of the same ID.
            TextureBuilder.uploadTexture(NAME,2,packed);
            TextureBuilder.uploadTexture(NAME,2,plain);
            c.exec.swapFramesAndSync();
            c.exec.injectOutOfOrder(() -> null).get();
            check(format() == 6408 && GL11.png == 2);
            c.stallDetector.enableDetection();
            for (int i=0; i<81; i++) {
                if (i%2 == 0) {
                    TextureBuilder.uploadTexture(NAME,i+3,packed);
                    c.exec.swapFrames();
                }
                c.stallDetector.update();
            }
            c.exec.swapFramesAndSync();
            c.exec.injectOutOfOrder(() -> null).get();
            check(GL13.calls == 44*4);
            System.out.println("PASS BC7 selection, explicit mips, GL fallback, ID reuse and async uploads");
        } finally {
            c.exec.shutdown();
        }
    }
}
