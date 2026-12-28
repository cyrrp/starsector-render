import java.io.*;
import java.util.*;
import java.nio.file.*;
import com.genir.renderer.overrides.loading.textures.*;
import org.json.*;

public class DDSPaths {
    static Path mods;

    static void check(boolean ok, Object what) {
        if (!ok) throw new AssertionError(what);
    }

    @SuppressWarnings("unchecked")
    static Map<Path, TextureData> read() throws Exception {
        var find = DDSIntegration.class.getDeclaredMethod("findDDSMetadata");
        var read = DDSIntegration.class.getDeclaredMethod("readDDSMetadata", List.class);
        var cache = DDSIntegration.class.getDeclaredField("cache");
        find.setAccessible(true);
        read.setAccessible(true);
        cache.setAccessible(true);
        var files = (List<File>)find.invoke(null);
        var start = System.nanoTime();
        var result = (Map<Path, TextureData>)read.invoke(null, files);
        cache.set(null, result);
        System.out.printf("%d files, %d entries, %.3f s%n", files.size(), result.size(), (System.nanoTime()-start)*1e-9);
        return result;
    }

    static TextureData load(Path path) throws Exception {
        var load = TextureLoader.class.getDeclaredMethod("loadTextureData", String.class, String.class);
        load.setAccessible(true);
        return (TextureData)load.invoke(new TextureLoader(), "", path.toString());
    }

    public static void main(String[] args) throws Exception {
        mods = Path.of(System.getProperty("com.fs.starfarer.settings.paths.mods")).toAbsolutePath().normalize();
        synthetic();
    }

    static JSONObject row(String mod, String image, String dds) throws JSONException {
        return new JSONObject().put("ModFolderName", mod).put("RelativeImagePath", image)
                .put("DDSFilePath", dds).put("Width", 10).put("Height", 20)
                .put("Mean", new JSONArray("[0,0,0]")).put("Median", new JSONArray("[0,0,0]"))
                .put("Weighted", new JSONArray("[0,0,0]"));
    }

    static void synthetic() throws Exception {
        String mod = "Мод с пробелами";
        Path folder = mods.resolve("DDSCache").resolve(mod);
        Path graphics = Files.createDirectories(folder.resolve("графика"));
        Path file = Files.writeString(graphics.resolve("Тест 1.dds"), "test");
        Files.createSymbolicLink(folder.resolve("link.dds"), file);
        Files.createSymbolicLink(folder.resolve("linked"), graphics);
        String prefix = "\\mods\\DDSCache\\" + mod + "\\";
        String suffix = "графика\\Тест 1.dds";
        String dds = prefix + suffix;
        var rows = new JSONArray();
        for (String invalid : List.of("\\абсолютный.png", "C:\\abs.png", "\\\\srv\\src.png", "..\\out.png",
                "a\\..\\out.png", "a\\.", "a\\\\test.png", "a\\b\0c.png")) {
            rows.put(row(mod, invalid, dds));
        }
        for (String invalid : List.of("C:" + dds, "\\" + dds, "\\wrong\\DDSCache\\" + mod + "\\" + suffix,
                prefix + "..\\" + mod + "\\" + suffix, prefix + "link.dds", prefix + "linked\\Тест 1.dds",
                prefix + "графика\\тест 1.dds", prefix + "missing.dds", prefix + "\\" + suffix)) {
            rows.put(row(mod, "a\\invalid.png", invalid));
        }
        rows.put(row("../x", "img.png", dds));
        rows.put(row(mod, "графика\\Тест 1.png", dds));
        rows.put(row(mod, "графика\\тест 1.png", prefix + "графика\\тест 1.dds"));
        rows.put(row(mod, "mixed/image.png", dds.substring(1)));
        rows.put(row(mod, "other\\image.png", dds.replace('\\','/')));
        // Native Unix metadata keeps FR's original behavior even for absent files.
        rows.put(row(mod, "unix/zero.png", "/mods/DDSCache/" + mod + "/zero.dds"));
        Files.writeString(folder.resolve("dds_metadata.json"), rows.toString());

        Path core = Files.createDirectories(mods.resolve("DDSCache/starsector-core"));
        Path coreFile = Files.writeString(core.resolve("a.dds"), "test");
        Files.writeString(core.resolve("dds_metadata.json"), new JSONArray().put(row("starsector-core",
                "a.png", "\\mods\\DDSCache\\starsector-core\\a.dds")).toString());

        var cache = read();
        check(cache.size() == 5, cache.keySet());
        for (String image : List.of("графика/Тест 1.png", "mixed/image.png", "other/image.png")) {
            Path key = mods.resolve(mod).resolve(image);
            var data = DDSIntegration.getTexture(key);
            check(data != null && data.imagePath.normalize().equals(key), key);
            check(data.ddsImagePath.normalize().equals(file), data.ddsImagePath);
        }
        var original = DDSIntegration.getTexture(mods.resolve(mod).resolve("unix/zero.png"));
        check(original.ddsImagePath.normalize().equals(folder.resolve("zero.dds")), original.ddsImagePath);
        check(DDSIntegration.getTexture(Path.of("a.png").toAbsolutePath()).ddsImagePath.normalize()
                .equals(coreFile), "core");
        // Only the other sprite owns the upper-case DDS.
        Path originals = Files.createDirectories(mods.resolve(mod).resolve("графика"));
        Path fallback = originals.resolve("тест 1.png");
        var png = new java.awt.image.BufferedImage(3, 5, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        javax.imageio.ImageIO.write(png, "png", fallback.toFile());
        var decoded = load(fallback);
        check(!decoded.isDDS() && decoded.buffer != null && decoded.imageWidth == 3 && decoded.imageHeight == 5,
                "original PNG when DDS is missing");
        check(load(originals.resolve("Тест 1.png")).isDDS(), "exact-case DDS");
        System.out.println("PASS paths, roots, case, links, missing DDS and Unix metadata");
    }
}
