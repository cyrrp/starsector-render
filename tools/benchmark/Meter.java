import java.io.*;
import java.lang.management.*;
import java.nio.file.*;

/** Passive CPU-time sampler. No transformation or game API calls. */
public final class Meter {
    public static void premain(String args) {
        // Align frame times with an optional Flight Recorder trace.
        System.out.println("FRBENCH clock " + System.nanoTime() + " " + System.currentTimeMillis());
        var main = Thread.currentThread().threadId();
        Thread.ofPlatform().name("Benchmark meter").daemon(true).start(() -> {
            ThreadMXBean bean = ManagementFactory.getThreadMXBean();
            try (var out = new PrintWriter(Files.newBufferedWriter(Path.of(System.getProperty("fr.bench.dir"), "cpu.csv")))) {
                if (!bean.isThreadCpuTimeSupported()) return;
                long render = -1;
                out.println("timeNs,mainNs,renderNs");
                while (true) {
                    long paused = Long.getLong("fr.bench.paused", 0L);
                    if (paused != 0 && System.nanoTime() - paused > 12_000_000_000L) {
                        System.out.println("FRBENCH pause sample unavailable");
                        System.exit(0);
                    }
                    if (render == -1) {
                        for (var t : bean.getThreadInfo(bean.getAllThreadIds())) {
                            if (t != null && t.getThreadName().endsWith("-FR-Render")) {
                                render = t.getThreadId();
                                System.out.println("FRBENCH measuring " + t.getThreadName());
                                break;
                            }
                        }
                    }
                    if (render != -1) {
                        long cpu = bean.getThreadCpuTime(render);
                        out.println(System.nanoTime() + "," + bean.getThreadCpuTime(main) + "," + cpu);
                        out.flush();
                        if (cpu < 0) render = -1;
                    }
                    Thread.sleep(250);
                }
            } catch (Exception ex) {
                ex.printStackTrace();
            }
        });
    }
}
