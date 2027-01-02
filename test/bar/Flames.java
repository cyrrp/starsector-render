import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.jar.JarFile;

/** Loads the game's flame class through the agent. Run with -Xverify:all. */
public class Flames {
    public static void main(String[] args) throws Exception {
        boolean enabled = !"false".equals(System.getProperty("fr.flames"));
        String name = null;
        try (var jar = new JarFile("starfarer_obf.jar")) {
            for (var entry : java.util.Collections.list(jar.entries())) {
                if (!entry.getName().startsWith("com/fs/starfarer/combat/entities/")) continue;
                var text = new String(jar.getInputStream(entry).readAllBytes(), StandardCharsets.ISO_8859_1);
                if (!text.contains("graphics/fx/engineflame32.png")) continue;
                if (name != null) throw new AssertionError("Two flame classes");
                name = entry.getName().replace(".class", "").replace('/', '.');
            }
        }
        var console = System.out;
        var output = new ByteArrayOutputStream();
        System.setOut(new PrintStream(output, true));
        try {
            Class.forName(name, true, Flames.class.getClassLoader()).getDeclaredMethods();
        } finally {
            System.setOut(console);
        }
        boolean batched = output.toString().contains("batching 2 methods");
        if (batched != enabled) throw new AssertionError(name + ": " + output);
        link();
        console.println("PASS engine flame methods, batched=" + batched);
    }

    /** The agent moves Sprite's override to the game's package. Its call into EngineFlames must still link. */
    private static void link() throws Exception {
        var ctx = com.genir.renderer.bridge.context.ContextManager.createMainContext();
        try {
            var sprite = new com.fs.graphics.Sprite(new com.fs.graphics.Texture(3553, 1, "synthetic"));
            sprite.setColor(java.awt.Color.white);
            sprite.setSize(4, 4);
            var flames = com.genir.renderer.overrides.render.EngineFlames.class;
            flames.getMethod("glBlendFunc", int.class, int.class).invoke(null, 770, 1);
            sprite.getClass().getMethod("renderEngineGlow", float.class, float.class).invoke(sprite, 0f, 0f);
            flames.getMethod("end").invoke(null);
        } finally {
            ctx.exec.shutdown();
        }
    }
}
