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

    public static void main(String[] args) {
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
        System.out.println("PASS visual presets, particle lifetime, glow transitions, recovery and invalid input");
    }
}
