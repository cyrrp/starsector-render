import com.fs.graphics.particle.BaseParticle;
import com.fs.graphics.particle.DynamicParticleGroup;
import com.fs.graphics.particle.SmoothParticle;
import com.genir.renderer.overrides.CombatDetail;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

/** Loads the game's effect code through the agent and checks that effects left out are never created. */
public class Effects {
    private static sun.misc.Unsafe unsafe;
    private static long clock = 1_000_000_000L;

    public static void main(String[] args) throws Exception {
        var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        unsafe = (sun.misc.Unsafe) field.get(null);

        check("com.fs.starfarer.combat.entities.ContrailEmitter", 1, "emit");
        check("com.fs.starfarer.renderers.fx.SmokeEmitter", 1, "emit");
        check("com.fs.starfarer.renderers.damage.DebrisParticleSystem", 1, "spawnDebris");
        check("com.fs.starfarer.combat.CombatEngine", 7, "addSmoothParticle", "addSmokeParticle", "addNebulaParticle",
                "addNebulaSmoothParticle", "addSwirlyNebulaParticle", "addNebulaSmokeParticle");
        clock();
        groups();
        System.out.println("PASS effects left out are never created");
    }

    /** The objects have no battle, so the game's own code can only fail. A call that returns was stopped before it. */
    private static void check(String name, int expected, String... methods) throws Exception {
        Class<?> type = Class.forName(name);
        Object target = unsafe.allocateInstance(type);
        List<Method> creating = Arrays.stream(type.getDeclaredMethods())
                .filter(m -> Arrays.asList(methods).contains(m.getName()) && !handsOver(m)).toList();
        if (creating.size() != expected) throw new AssertionError(name + ": " + creating);
        load(false);
        for (Method m : creating) if (!reachesGame(m, target)) throw new AssertionError("full speed skipped " + m);
        load(true);
        for (Method m : creating) for (int i = 0; i < 200; i++)
            if (reachesGame(m, target)) throw new AssertionError("reduced detail still reached " + m);
    }

    /** Shorter overloads that only call the full one. */
    private static boolean handsOver(Method m) {
        var types = m.getParameterTypes();
        return switch (m.getName()) {
            case "spawnDebris" -> types.length < 10;
            case "addNebulaParticle", "addNebulaSmoothParticle", "addSwirlyNebulaParticle" -> types[types.length - 1] != boolean.class;
            default -> false;
        };
    }

    private static boolean reachesGame(Method method, Object target) throws Exception {
        Object[] values = Arrays.stream(method.getParameterTypes()).map(t -> t == float.class ? (Object) 1f
                : t == int.class ? (Object) 1 : t == boolean.class ? (Object) false : null).toArray();
        try {
            method.invoke(target, values);
            return false;
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof NullPointerException) return true;
            throw e;
        }
    }

    /** A smoke emitter that is skipped every time must still run out. */
    private static void clock() throws Exception {
        load(true);
        Class<?> type = Class.forName("com.fs.starfarer.renderers.fx.SmokeEmitter");
        Object emitter = unsafe.allocateInstance(type);
        for (int i = 0; i < 4; i++) type.getMethod("emit", float.class).invoke(emitter, .5f);
        var elapsed = type.getDeclaredField("totalElapsed");
        elapsed.setAccessible(true);
        if (elapsed.getFloat(emitter) != 2f) throw new AssertionError("smoke emitter clock " + elapsed.getFloat(emitter));
    }

    /** Without the constructor, which loads an image. */
    private static BaseParticle particle() throws Exception {
        return (BaseParticle) unsafe.allocateInstance(SmoothParticle.class);
    }

    private static void groups() throws Exception {
        load(true);
        for (int kind = CombatDetail.TRAILS; kind <= CombatDetail.DEBRIS; kind++) {
            var group = new DynamicParticleGroup();
            group.add(particle());
            expect(group, 1, "a group that never drew keeps everything");
            group = new DynamicParticleGroup();
            CombatDetail.layer = kind;
            group.render(0, 0);
            CombatDetail.layer = 0;
            for (int i = 0; i < 100; i++) group.add(particle());
            expect(group, 0, "added by code without a check");
            DynamicParticleGroup.class.getMethod("addChosen", BaseParticle.class).invoke(group, particle());
            expect(group, 1, "already decided");
        }
        var other = new DynamicParticleGroup();
        other.render(0, 0);
        for (int i = 0; i < 100; i++) other.add(particle());
        expect(other, 100, "other groups");
    }

    private static void expect(DynamicParticleGroup group, int size, String what) {
        if (group.size() != size) throw new AssertionError(what + ": " + group.size());
    }

    /** Sets a preset that leaves out nothing or everything. */
    private static void load(boolean slow) throws Exception {
        var configure = CombatDetail.class.getDeclaredMethod("configure", String.class);
        var sample = CombatDetail.class.getDeclaredMethod("sample", long.class);
        var least = CombatDetail.class.getDeclaredField("minimum");
        for (var member : new java.lang.reflect.AccessibleObject[]{configure, sample, least}) member.setAccessible(true);
        configure.invoke(null, "PERFORMANCE,26,10,true,true");
        if (!slow) return;
        least.setInt(null, 0);
        for (int i = 0; i < 60; i++) sample.invoke(null, clock += 80_000_000L);
    }
}
