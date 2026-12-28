import java.util.Set;
import com.genir.renderer.bridge.context.ContextManager;
import com.genir.renderer.bridge.commands.GL15;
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
                ctx.destroy();
                return null;
            }).get();
            if (org.lwjgl.opengl.Display.stops != 1 || !generated.equals(Set.of(unbound, bound, 1))
                    || deleted.size() != 13) throw new AssertionError("unexpected names " + generated);
            System.out.println("PASS VBO cleanup issued=" + unbound + "," + bound + " retained=" + generated);
        } finally {
            ctx.exec.shutdown();
        }
    }
}
