package com.genir.renderer.overrides.render.font;

public class HudTest {
    public static void main(String[] args) {
        System.setProperty("fr.hud", "true");
        if (PerformanceHud.visible(true, false) || !PerformanceHud.visible(false, true)) throw new AssertionError("default visibility");
        System.setProperty("fr.hud.menu.campaign", "true");
        System.setProperty("fr.hud.menu.combat", "false");
        System.setProperty("fr.hud.menu.hardware", "false");
        if (!PerformanceHud.visible(true, false) || PerformanceHud.visible(false, true) || PerformanceHud.hardware())
            throw new AssertionError("menu visibility");
        String[] columns = {"time", "\\Processor(0)\\%", "\\Processor(1)\\%", "\\Processor(2)\\%",
                "\\Processor(3)\\%", "\\Processor(4)\\%", "\\Processor(_Total)\\%"};
        String cpu = PerformanceHud.cores(columns, new String[]{"t", "4.6", "7,8", "-1", "105", "?", "98"});
        if (!cpu.equals("CPU 01   5%       CPU 02   8%       CPU 03   0%       CPU 04   100%\nCPU 05   --"))
            throw new AssertionError(cpu);
        String gpu = PerformanceHud.gpu(new String[]{"35", "1536", "24576"});
        if (!gpu.equals("GPU  35%     VRAM  1.5 / 24.0 GiB")) throw new AssertionError(gpu);
        for (int width : new int[]{1280, 1600, 2560}) for (float zoom : new float[]{1f, 1.25f, 1.5f}) {
            float origin = width * .5f - 50;
            float dx = PerformanceHud.align(2f / width, -1, zoom, origin, 2, 405, true);
            if (Math.abs(origin + (dx + 407 + 18) * zoom - width) > .01f) throw new AssertionError("right edge");
            float left = PerformanceHud.inset(2f / width, -1, zoom, 10, 2, 405);
            if (Math.abs(10 + (left + 2) * zoom - width / 4f) > .01f) throw new AssertionError("quarter of the width");
            left = PerformanceHud.inset(2f / 400, -1, zoom, 10, 2, 405);
            if (Math.abs(10 + (left + 2) * zoom) > .01f) throw new AssertionError("narrow window");
            float dy = PerformanceHud.align(2f / 900, -1, zoom, 20, -60, 60, false);
            if (Math.abs(20 + (dy - 60) * zoom - 14 * zoom) > .01f) throw new AssertionError("bottom edge");
        }
        System.out.println("PASS per-processor counters, missing data, GPU and VRAM formatting");
    }
}
