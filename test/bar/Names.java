import java.util.Set;
import com.genir.renderer.bridge.context.ContextManager;
import com.genir.renderer.bridge.commands.GL15;
import org.lwjgl.opengl.Display;
import static org.lwjgl.opengl.GL15.*;

public class Names {
    public static void main(String[] args) throws Exception {
        var ctx = ContextManager.createMainContext();
        try {
            ctx.bufferGenerator.reserve(16);
            int unbound = GL15.glGenBuffers();
            int bound = GL15.glGenBuffers();
            GL15.glBindBuffer(34962, bound);
            ctx.destroyClient();
            ctx.exec.swapFramesAndSync();
            ctx.exec.injectOutOfOrder(() -> {
                glBindBuffer(34962, 1);
                // Simulate an initialized instance buffer without a real GL driver.
                var vbo = ctx.exec.quads.getClass().getDeclaredField("vbo");
                vbo.setAccessible(true);
                int quadVbo = glGenBuffers();
                vbo.setInt(ctx.exec.quads, quadVbo);
                ctx.destroy();
                if (!Display.deletedAtDestroy.contains(quadVbo) || vbo.getInt(ctx.exec.quads) != 0)
                    throw new AssertionError("Quad VBO must be released before display teardown");
                return null;
            }).get();
            if (Display.stops != 1 || !generated.equals(Set.of(unbound, bound, 1))
                    || deleted.size() != 14) throw new AssertionError("unexpected names " + generated);
            System.out.println("PASS VBO cleanup issued=" + unbound + "," + bound + " retained=" + generated);
        } finally {
            ctx.exec.shutdown();
        }
    }
}
