package com.genir.renderer.overrides.render.font;

public class HudTest {
    public static void main(String[] args) {
        String[] columns = {"time", "\\Processor(0)\\%", "\\Processor(1)\\%", "\\Processor(2)\\%",
                "\\Processor(3)\\%", "\\Processor(4)\\%", "\\Processor(_Total)\\%"};
        String cpu = PerformanceHud.cores(columns, new String[]{"t", "4.6", "7,8", "-1", "105", "?", "98"});
        if (!cpu.equals("CPU 01   5%       CPU 02   8%       CPU 03   0%       CPU 04   100%\nCPU 05   --"))
            throw new AssertionError(cpu);
        String gpu = PerformanceHud.gpu(new String[]{"35", "1536", "24576"});
        if (!gpu.equals("GPU  35%     VRAM  1.5 / 24.0 GiB")) throw new AssertionError(gpu);
        System.out.println("PASS per-processor counters, missing data, GPU and VRAM formatting");
    }
}
