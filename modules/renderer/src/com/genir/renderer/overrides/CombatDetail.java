package com.genir.renderer.overrides;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.GameState;

/** Runs on the submitting thread. Only affects cosmetic draws within combat. */
public final class CombatDetail {
    private static final boolean STATS = Boolean.getBoolean("fr.gpu.stats");
    private static final String STANDALONE = switch (System.getProperty("fr.detail", "")) {
        case "PERFORMANCE" -> "PERFORMANCE,26,10,true,true";
        case "CUSTOM" -> "CUSTOM," + Integer.getInteger("fr.targetFps", 26) + ","
                + Integer.getInteger("fr.minParticles", 50) + "," + System.getProperty("fr.fighterDetail", "true")
                + "," + System.getProperty("fr.reduceDebris", "true");
        case "ULTRA" -> "ULTRA";
        default -> null;
    };
    private static String setting;
    private static int target, minimum, level;
    private static boolean fighters, debris, distant;
    private static float glowReduction;
    private static long previous, update;
    private static double average;
    public static int particlePercent = 100;
    public static boolean smallEffects;
    private static long omittedParticles, omittedEffects, omittedDebris;
    private static int frames;

    public static void begin() {
        String config = STANDALONE != null ? STANDALONE : System.getProperty("fr.detail.menu", "ULTRA");
        if (!config.equals(setting)) configure(config);
        if (Global.getCurrentState() != GameState.COMBAT) {
            reset();
            glowReduction = 0;
            return;
        }
        if (target == 0 && glowReduction == 0) return;
        var engine = Global.getCombatEngine();
        if (engine == null || engine.isPaused()) {
            previous = 0;
            return;
        }
        distant = engine.getViewport() != null && engine.getViewport().getViewMult() >= (distant ? 2.25f : 2.5f);
        sample(System.nanoTime());
        if (STATS && ++frames % 200 == 0)
            System.out.println("FR detail: " + setting + " level=" + level + " omitted particles=" + omittedParticles
                    + " fighterEffects=" + omittedEffects + " debrisPasses=" + omittedDebris);
    }

    static void configure(String value) {
        setting = value;
        target = 0;
        reset();
        String[] parts = value.split(",");
        if (parts.length == 5 && (parts[0].equals("CUSTOM") || parts[0].equals("PERFORMANCE"))) {
            try {
                minimum = Math.max(10, Math.min(100, Integer.parseInt(parts[2])));
                fighters = Boolean.parseBoolean(parts[3]);
                debris = Boolean.parseBoolean(parts[4]);
                target = Math.max(15, Math.min(120, Integer.parseInt(parts[1])));
            } catch (NumberFormatException ignored) { target = 0; }
        }
        if (STATS) System.out.println("FR combat visuals " + value);
    }

    private static void reset() {
        previous = update = 0;
        average = level = 0;
        distant = false;
        particlePercent = 100;
        smallEffects = false;
    }

    static void sample(long now) {
        long elapsed = now - previous;
        previous = now;
        if (elapsed > 0 && elapsed <= 500_000_000L)
            fadeGlow(fighters && distant && level >= 2 ? (level - 1) / 3f : 0f, elapsed);
        if (target == 0 || elapsed <= 0 || elapsed > 500_000_000L || update == 0) {
            update = now;
            average = 0;
            return;
        }
        average = average == 0 ? elapsed : .85 * average + .15 * elapsed;
        if (now - update < 300_000_000L) return;
        update = now;
        double budget = 1e9 / target;
        if (average > budget * 1.08) level = Math.min(4, level + 1);
        if (average < budget * .86) level = Math.max(0, level - 1);
    }

    public static void particles(boolean active) {
        particlePercent = active && level > 0 ? 100 - (100 - minimum) * level / 4 : 100;
    }

    public static byte visibility(Object particle, byte previousChoice) {
        // Assign once on first draw. A change of load never revives an old puff
        // of smoke or removes debris already visible to the player.
        if (previousChoice == 0) {
            if (particlePercent == 100) return 1;
            int hash = System.identityHashCode(particle) * 0x9e3779b9;
            if ((hash >>> 8) % 100 < particlePercent) return 1;
            previousChoice = -1;
        }
        if (STATS && previousChoice < 0) omittedParticles++;
        return previousChoice;
    }

    static void fadeGlow(float goal, long elapsed) {
        float step = Math.min(.125f, elapsed / 600_000_000f);
        glowReduction += Math.max(-step, Math.min(step, goal - glowReduction));
    }

    public static void fighterLayer(boolean active) {
        smallEffects = active && glowReduction > 0;
    }

    public static float glowAlpha(float width, float height) {
        float extent = Math.max(Math.abs(width), Math.abs(height));
        float scale = 1 - glowReduction * Math.max(0, Math.min(1, (32 - extent) / 8));
        if (STATS && scale == 0) omittedEffects++;
        return scale;
    }

    public static void debrisLayer(boolean active) {
        particlePercent = active && debris && level >= 3 ? 0 : 100;
        if (STATS && particlePercent == 0) omittedDebris++;
    }
}
