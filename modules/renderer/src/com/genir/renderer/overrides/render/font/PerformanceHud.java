package com.genir.renderer.overrides.render.font;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;

/** Optional Windows system readings. Never start a process or poll hardware on the render thread. */
final class PerformanceHud {
    private static final Pattern COUNTER = Pattern.compile("\\((\\d+)\\)\\\\");
    private static volatile String cpu = "CPU  --", gpu = "GPU  --";
    private String previous = "", previousCpu = "", previousGpu = "", panel;
    private static boolean reported;
    private static boolean positioned;

    static boolean hardware() {
        return Boolean.parseBoolean(System.getProperty("fr.hud.menu.hardware", System.getProperty("fr.hud", "false")));
    }

    static boolean visible(boolean campaign, boolean combat) {
        if (campaign) return Boolean.parseBoolean(System.getProperty("fr.hud.menu.campaign",
                System.getProperty("fr.hud.campaign", hardware() ? "false" : "true")));
        if (combat) return Boolean.parseBoolean(System.getProperty("fr.hud.menu.combat",
                System.getProperty("fr.hud.combat", "true")));
        return true;
    }

    // Convert clip space back to local text coordinates, including UI scaling.
    static float align(float scale, float bias, float zoom, float origin, float offset, float extent, boolean right) {
        if (!(scale > 0 && zoom > 0)) return 0;
        float low = ((-1 - bias) / scale - origin) / zoom - offset;
        float high = ((1 - bias) / scale - origin) / zoom - offset - extent;
        return right ? Math.max(low, high - 18) : Math.max(low, Math.min(high, low + 14));
    }

    /** Start the block a quarter of the way across, clear of the buttons in the top left corner. */
    static float inset(float scale, float bias, float zoom, float origin, float offset, float extent) {
        if (!(scale > 0 && zoom > 0)) return 0;
        float low = ((-1 - bias) / scale - origin) / zoom - offset;
        return Math.max(low, Math.min(low + .5f / scale / zoom, align(scale, bias, zoom, origin, offset, extent, true)));
    }

    static void placement(float x, float y, float w, float h) {
        if (!positioned && reported && w > 300) {
            System.out.println("FR HUD combat position: left=" + x + " bottom=" + y + " width=" + w + " height=" + h);
            positioned = true;
        }
    }

    private static class Samplers {
        static {
            start(true, "typeperf.exe", "\\Processor(*)\\% Processor Time", "-si", "1");
            start(false, "nvidia-smi.exe", "--id=0", "--query-gpu=utilization.gpu,memory.used,memory.total",
                    "--format=csv,noheader,nounits", "--loop=1");
        }
        static void ensureRunning() {}
    }

    String panel(String fps) {
        Samplers.ensureRunning();
        String c = cpu, g = gpu;
        if (!reported && g.contains("VRAM") && c.contains("%") && Boolean.getBoolean("fr.gpu.stats")) {
            reported = true;
            System.out.println("FR HUD live: " + c.chars().filter(ch -> ch == '%').count() + " CPUs, " + g);
        }
        if (!previous.equals(fps) || previousCpu != c || previousGpu != g) {
            previous = fps;
            previousCpu = c;
            previousGpu = g;
            panel = fps + "     " + g + "\n" + c;
        }
        return panel;
    }

    private static void start(boolean processor, String... command) {
        Thread sampler = new Thread(() -> {
            try {
                Path system = Path.of(System.getenv("SystemRoot"), "System32");
                if (!system.isAbsolute()) return;
                command[0] = system.resolve(command[0]).toString();
                Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
                Thread cleanup = new Thread(process::destroy);
                try (var input = process.inputReader()) {
                    Runtime.getRuntime().addShutdownHook(cleanup);
                    String[] header = null;
                    for (String line; (line = input.readLine()) != null;) {
                        if (processor) {
                            if (!line.startsWith("\"")) continue;
                            String[] values = line.substring(1, line.length() - 1).split("\",\"");
                            if (header == null) header = values;
                            else cpu = cores(header, values);
                        } else {
                            String[] values = line.split(", *");
                            if (values.length == 3) gpu = gpu(values);
                        }
                    }
                } finally {
                    process.destroy();
                    Runtime.getRuntime().removeShutdownHook(cleanup);
                }
            } catch (IOException | RuntimeException unavailable) {
                // The driver utility or local performance counters may be missing.
            } finally {
                if (processor) cpu = "CPU  --";
                else gpu = "GPU  --";
            }
        }, processor ? "FR CPU meter" : "FR GPU meter");
        sampler.setDaemon(true);
        sampler.start();
    }

    static String cores(String[] header, String[] values) {
        StringBuilder lines = new StringBuilder();
        int count = 0;
        for (int i = 1; i < Math.min(header.length, values.length); i++) {
            var id = COUNTER.matcher(header[i]);
            if (!id.find()) continue;
            if (count > 0) lines.append(count % 4 == 0 ? "\n" : "       ");
            int number = Integer.parseInt(id.group(1)) + 1;
            lines.append("CPU ").append(number < 10 ? "0" : "").append(number).append("   ");
            try {
                double value = Double.parseDouble(values[i].replace(',', '.'));
                lines.append(Math.max(0, Math.min(100, Math.round(value)))).append('%');
            } catch (NumberFormatException unavailable) {
                lines.append("--");
            }
            count++;
        }
        return count == 0 ? "CPU  --" : lines.toString();
    }

    static String gpu(String[] values) {
        return String.format(Locale.ROOT, "GPU  %d%%     VRAM  %.1f / %.1f GiB",
                Integer.parseInt(values[0].trim()), Integer.parseInt(values[1].trim()) / 1024.0,
                Integer.parseInt(values[2].trim()) / 1024.0);
    }
}
