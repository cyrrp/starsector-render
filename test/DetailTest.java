package com.genir.renderer.overrides;

public class DetailTest {
    private static void run(String mode, int percent, boolean debris) {
        CombatDetail.configure(mode);
        long now = 1_000_000_000L;
        for (int i = 0; i < 60; i++) CombatDetail.sample(now += 80_000_000L);
        CombatDetail.particles(true);
        if (CombatDetail.particlePercent != percent)
            throw new AssertionError(mode);
        Object particle = new Object();
        byte choice = CombatDetail.visibility(particle, (byte) 0);
        if (choice == 0 || CombatDetail.visibility(particle, choice) != choice) throw new AssertionError("unstable");
        CombatDetail.particles(false);
        if (CombatDetail.particlePercent != 100) throw new AssertionError("layer leak");
        CombatDetail.debrisLayer(true);
        byte piece = CombatDetail.visibility(particle, (byte) 0);
        if ((piece > 0) != debris || CombatDetail.visibility(particle, (byte) 1) != 1) throw new AssertionError("existing debris vanished");
        CombatDetail.debrisLayer(false);
        for (int i = 0; i < 260; i++) CombatDetail.sample(now += 10_000_000L);
        CombatDetail.particles(true);
        if (CombatDetail.particlePercent != 100 || CombatDetail.visibility(particle, choice) != choice ||
                CombatDetail.visibility(particle, piece) != piece) throw new AssertionError("old particles appeared on recovery");
        CombatDetail.debrisLayer(true);
        if (CombatDetail.visibility(particle, (byte) 0) != 1) throw new AssertionError("recovery");
        CombatDetail.debrisLayer(false);
    }

    private static void trails(String mode, int expected) {
        CombatDetail.configure(mode);
        long now = 1_000_000_000L;
        for (int i = 0; i < 1000; i++) if (CombatDetail.skipTrail()) throw new AssertionError("trail left out at full speed");
        for (int i = 0; i < 60; i++) CombatDetail.sample(now += 80_000_000L);
        int kept = 0;
        for (int i = 0; i < 10_000; i++) if (!CombatDetail.skipTrail()) kept++;
        if (Math.abs(kept - expected * 100) > 150) throw new AssertionError("trails " + mode + " kept " + kept);
        for (int i = 0; i < 260; i++) CombatDetail.sample(now += 10_000_000L);
        if (CombatDetail.skipTrail()) throw new AssertionError("trails did not return");
    }

    private static long clock = 1_000_000_000L;
    private static void frames(int fps, double seconds) {
        for (int i = 0; i < fps * seconds; i++) CombatDetail.automatic(clock += 1_000_000_000L / fps);
    }
    private static void reduced(boolean expected, String when) {
        // PERFORMANCE lowers the particle share once its own slow frames add up. The other presets here never do.
        long now = 1_000_000_000L;
        for (int i = 0; i < 60; i++) CombatDetail.sample(now += 80_000_000L);
        CombatDetail.particles(true);
        if ((CombatDetail.particlePercent == 10) != expected) throw new AssertionError("automatic switch: " + when);
        CombatDetail.particles(false);
    }

    private static void automatic() {
        for (String preset : new String[]{"ULTRA", "CUSTOM,15,40,true,true"}) {
            CombatDetail.choose(preset, "12,16");
            frames(14, 20); reduced(false, "between the limits");
            CombatDetail.automatic(clock += 3_000_000_000L);
            frames(30, 2); reduced(false, "one stall");
            frames(10, 3); reduced(true, "slow battle");
            frames(14, 30); reduced(true, "not fast enough to return");
            frames(20, 3); reduced(true, "too soon to return");
            frames(20, 4); reduced(false, "recovered");
            frames(10, 3); reduced(true, "slow again");
            frames(20, 7); reduced(true, "a failed return waits longer");
            frames(20, 6); reduced(false, "recovered after the longer wait");
            frames(20, 30); frames(10, 3); frames(20, 7); reduced(false, "a lasting recovery restores the short wait");
            frames(10, 3);
            CombatDetail.choose(preset, "off"); reduced(false, "turned off");
            frames(5, 20); reduced(false, "stays off");
        }
        for (String invalid : new String[]{"", "16,12", "12", "a,b", "0,16"}) {
            CombatDetail.choose("ULTRA", invalid);
            frames(5, 20); reduced(false, "invalid " + invalid);
        }
        CombatDetail.choose("PERFORMANCE,26,10,true,true", "12,16");
        frames(5, 20); frames(60, 90); reduced(true, "chosen PERFORMANCE stays");
    }

    public static void main(String[] args) {
        automatic();
        trails("ULTRA", 100);
        trails("PERFORMANCE,26,10,true,true", 0);
        trails("CUSTOM,45,65,true,false", 65);
        run("ULTRA", 100, true);
        run("PERFORMANCE,26,10,true,true", 10, false);
        run("CUSTOM,45,65,true,false", 65, true);
        run("CUSTOM,invalid,40,false,true", 100, true);
        for (int i=1; i<=8; i++) {
            CombatDetail.fadeGlow(1, 100_000_000L);
            if (CombatDetail.glowAlpha(16,16) != 1-i*.125f) throw new AssertionError("fade out");
        }
        if (CombatDetail.glowAlpha(28,20)!=.5f || CombatDetail.glowAlpha(32,20)!=1) throw new AssertionError("size ramp");
        for (int i=1; i<=8; i++) {
            CombatDetail.fadeGlow(0, 100_000_000L);
            if (CombatDetail.glowAlpha(16,16) != i*.125f) throw new AssertionError("fade in");
        }
        System.out.println("PASS visual presets, particle lifetime, glow transitions, recovery, invalid input, engine trails and the automatic switch");
    }
}
