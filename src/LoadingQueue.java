package com.genir.renderer.bridge.context;

import com.fs.graphics.Sprite;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** Only the loading bar may pass adjacent, unrelated sprite uploads. */
public final class LoadingQueue {
    private record Scope(Object owner, int background, int title, int progress) {
        boolean unrelated(int id) {
            return id > 0 && id != background && id != title && id != progress;
        }
    }

    private static volatile Scope active;

    private static int texture(Sprite sprite) {
        var tex = sprite == null ? null : sprite.getTexture();
        return tex == null || tex.isDeferred() ? 0 : tex.getTextureID();
    }

    public static void begin(Object exec, Sprite background, Sprite title, Sprite progress) {
        int b = texture(background), t = texture(title), p = texture(progress);
        // Display.update can consume errors from the main context under LWJGL debugging.
        active = !org.lwjgl.LWJGLUtil.DEBUG && b > 0 && t > 0 && p > 0 ? new Scope(exec, b, t, p) : null;
    }

    public static void end() {
        active = null;
    }

    private record Bar<T>(Callable<T> render) implements Callable<T> {
        public T call() throws Exception { return render.call(); }
    }

    public static <T> Callable<T> bar(Callable<T> job) {
        return active == null ? job : new Bar<>(job);
    }

    public static ExecutorService create(int n, ThreadFactory factory, String name) {
        return n == 1 && "FR-Render".equals(name)
                ? new Render(factory) : Executors.newFixedThreadPool(n, factory);
    }

    private static final class Render extends ThreadPoolExecutor {
        private AtomicReference<FutureTask<?>> tail;

        Render(ThreadFactory factory) {
            super(1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), factory);
        }

        // Every ordinary submission, even one made directly by another agent, ends the run.
        @Override public synchronized void execute(Runnable job) {
            tail = null;
            super.execute(job);
        }

        synchronized Future<?> upload(Runnable job) {
            if (tail == null) tail = new AtomicReference<>();
            var run = tail;
            var future = new FutureTask<Void>(() -> {
                var draw = run.getAndSet(null);
                if (draw != null && !draw.isDone()) draw.run();
                job.run();
            }, null);
            super.execute(future);
            return future;
        }

        @Override public synchronized <T> Future<T> submit(Callable<T> job) {
            if (!(job instanceof Bar) || tail == null) return super.submit(job);
            var draw = new FutureTask<T>(job);
            // Enqueue first to preserve rejection, draining and completion semantics.
            super.execute(draw);
            var previous = tail.get();
            if (!draw.isDone() && (previous == null || previous.isDone())) tail.set(draw);
            else tail = null;
            return draw;
        }
    }

    public static Future<?> frame(ExecutorService pool, Runnable job, Object exec, Frame frame) {
        var scope = active;
        if (scope != null && exec == scope.owner && pool instanceof Render render
                && frame.getFences().isEmpty() && upload(frame)
                && scope.unrelated(Float.floatToRawIntBits(frame.getArgs()[1]))) {
            return render.upload(job);
        }
        return pool.submit(job);
    }

    private static boolean upload(Frame frame) {
        if (frame.getCommandsSize() != 5) return false;
        var c = frame.getCommands();
        return c[0].getClass().getName().equals("com.genir.renderer.bridge.commands.GL11$GlBindTexture")
            && c[1].getClass().getName().equals("com.genir.renderer.overrides.loading.textures.TextureSetup$1TextureSetup$configure")
            && c[2].getClass().getName().equals("com.genir.renderer.bridge.commands.GL11$1glPixelStorei")
            && c[3].getClass().getName().equals("com.genir.renderer.bridge.context.stall.AttribTracker$1AttribTracker$assertTextureBinding")
            && c[4].getClass().getName().equals("com.genir.renderer.bridge.commands.GL11$1glTexImage2D")
            && Float.floatToRawIntBits(frame.getArgs()[0]) == 3553;
    }
}
