package com.genir.renderer.overrides;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.GameState;

/** Runs on the submitting thread. Only affects cosmetic draws within combat. */
public final class CombatDetail {
    private static final boolean STATS = Boolean.getBoolean("fr.gpu.stats");
    private static final String STANDALONE = switch (System.getProperty("fr.detail", "")) {
        case "PERFORMANCE" -> "PERFORMANCE,26,10,true,true"; // the same values as below
        case "CUSTOM" -> "CUSTOM," + Integer.getInteger("fr.targetFps", 26) + ","
                + Integer.getInteger("fr.minParticles", 50) + "," + System.getProperty("fr.fighterDetail", "true")
                + "," + System.getProperty("fr.reduceDebris", "true");
        case "ULTRA" -> "ULTRA";
        default -> null;
    };
    private static final String PERFORMANCE = "PERFORMANCE,26,10,true,true";
    private static final long SECOND = 1_000_000_000L;
    private static final long DROP_AFTER = SECOND, RETURN_AFTER = 5 * SECOND, LONGEST_WAIT = 60 * SECOND, RELAPSE = 20 * SECOND;
    // Automatic switch: PERFORMANCE replaces the chosen preset in very slow battles.
    private static String chosen, range;
    private static int low, high;
    private static boolean switched;
    private static long autoPrevious, held, wait, sinceReturn;
    private static double autoAverage;
    private static String setting;
    private static int target, minimum, level;
    private static boolean fighters, debris, distant;
    private static float glowReduction;
    private static long previous, update;
    private static double average;
    public static int particlePercent = 100;
    public static boolean smallEffects;
    public static final int TRAILS = 1, PARTICLES = 2, DEBRIS = 3;
    /** The kind of effect being drawn. A particle group learns its own kind from this. */
    public static int layer;
    private static int choices;
    private static long omittedParticles, omittedEffects, omittedDebris, uncreated, unadded;
    private static int frames;

    public static void begin() {
        String config = STANDALONE != null ? STANDALONE : System.getProperty("fr.detail.menu", "ULTRA");
        String automatic = System.getProperty("fr.detail.auto", STANDALONE != null ? "off" : System.getProperty("fr.detail.auto.menu", "off"));
        if (!config.equals(chosen) || !automatic.equals(range)) choose(config, automatic);
        if (Global.getCurrentState() != GameState.COMBAT) {
            choose(config, automatic);
            reset();
            glowReduction = 0;
            return;
        }
        if (target == 0 && glowReduction == 0 && low == 0) return;
        var engine = Global.getCombatEngine();
        if (engine == null || engine.isPaused()) {
            previous = autoPrevious = 0;
            return;
        }
        automatic(System.nanoTime());
        distant = engine.getViewport() != null && engine.getViewport().getViewMult() >= (distant ? 2.25f : 2.5f);
        sample(System.nanoTime());
        if (STATS && ++frames % 200 == 0)
            System.out.println("FR detail: " + setting + " level=" + level + " omitted particles=" + omittedParticles
                    + " fighterEffects=" + omittedEffects + " debrisPasses=" + omittedDebris + " never created=" + uncreated + " created and dropped=" + unadded);
    }

    /** Takes the player's preset and the frame rates "low,high" that switch to PERFORMANCE and back. */
    static void choose(String preset, String automatic) {
        chosen = preset;
        range = automatic;
        low = high = 0;
        String[] parts = automatic.split(",");
        if (parts.length == 2 && !preset.startsWith("PERFORMANCE")) try {
            int from = Integer.parseInt(parts[0].strip()), to = Integer.parseInt(parts[1].strip());
            if (from > 0 && to > from) {
                low = from;
                high = to;
            }
        } catch (NumberFormatException ignored) { }
        switched = false;
        autoPrevious = held = 0;
        autoAverage = 0;
        wait = RETURN_AFTER;
        sinceReturn = RELAPSE;
        if (!preset.equals(setting)) configure(preset);
    }

    /**
     * Switch after a second below the low rate and return after five above the high one. A preset that immediately
     * becomes slow again doubles the next wait, so the two never alternate in a steady battle.
     */
    static void automatic(long now) {
        long elapsed = now - autoPrevious;
        boolean first = autoPrevious == 0;
        autoPrevious = now;
        if (low == 0 || first || elapsed <= 0) return;
        elapsed = Math.min(elapsed, SECOND / 2); // one long stall is not a slow battle
        autoAverage = autoAverage == 0 ? elapsed : .85 * autoAverage + .15 * elapsed;
        if (!switched) sinceReturn = Math.min(RELAPSE, sinceReturn + elapsed);
        boolean due = switched ? autoAverage < (double) SECOND / high : autoAverage > (double) SECOND / low;
        held = due ? held + elapsed : 0;
        if (held < (switched ? wait : DROP_AFTER)) return;
        held = 0;
        if (switched) sinceReturn = 0;
        else wait = sinceReturn < RELAPSE ? Math.min(LONGEST_WAIT, wait * 2) : RETURN_AFTER;
        switched = !switched;
        configure(switched ? PERFORMANCE : chosen);
        System.out.println("FR combat visuals: " + (switched ? "PERFORMANCE below " + low + " FPS" : "preset restored above " + high + " FPS"));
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
        layer = active ? PARTICLES : 0;
    }

    public static void trails(boolean active) {
        particles(active);
        layer = active ? TRAILS : 0;
    }

    // The game asks these before it creates an effect. See EffectGuard.
    public static boolean skipTrail() { return skip(TRAILS, true); }
    public static boolean skipParticle() { return skip(PARTICLES, true); }
    public static boolean skipDebris() { return skip(DEBRIS, true); }

    /** For code that creates its particle without asking first. */
    public static boolean skipAdded(int kind) { return skip(kind, false); }

    /** PERFORMANCE ends without engine trails. Everything else keeps the preset's minimum share. */
    private static boolean skip(int kind, boolean first) {
        if (level == 0 || kind == 0) return false;
        boolean skip;
        if (kind == DEBRIS) skip = debris && level >= 3;
        else {
            int least = kind == TRAILS && PERFORMANCE.equals(setting) ? 0 : minimum;
            skip = (++choices * 0x9e3779b9 >>> 8) % 100 >= 100 - (100 - least) * level / 4;
        }
        if (STATS && skip) { if (first) uncreated++; else unadded++; }
        return skip;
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
        layer = active ? DEBRIS : 0;
        if (STATS && particlePercent == 0) omittedDebris++;
    }
}
