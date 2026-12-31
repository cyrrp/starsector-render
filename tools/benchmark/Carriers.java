package bench;

import com.fs.starfarer.api.*;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.input.InputEventAPI;
import org.lwjgl.util.vector.Vector2f;
import java.util.*;

/** Only installed in a dedicated benchmark process. */
public final class Carriers extends BaseEveryFrameCombatPlugin {
    private CombatEngineAPI engine;
    private int ticks;
    private long start, previous;
    private int phase;
    private int[] sizes;
    private final Vector2f center = new Vector2f();
    private final StringBuilder csv = new StringBuilder();
    private final List<ShipAPI> carriers = new ArrayList<>();
    private final String dest = System.getProperty("fr.bench.dir");

    public void init(CombatEngineAPI engine) {
        this.engine = engine;
    }

    private void setup() {
        sizes = Arrays.stream(System.getProperty("fr.bench.dp", "1200,1600,2000").split(",")).mapToInt(Integer::parseInt).toArray();
        csv.append("dp,timeNs,seconds,frameNs,simStep,ships,carriers,wings,fighters,visibleWidth,xcore\n");
        Global.getSettings().setFloat("fps", 300f);
        engine.setDoNotEndCombat(true);
        for (ShipAPI s : engine.getShips()) {
            if (!s.isFighter() && s.isAlive() && s.getHullSpec().getHullId().equals("condor")) {
                carriers.add(s);
                s.getLocation().set(0, s.getOwner() == 0 ? -2100 : 2100);
                s.resetDefaultAI();
            }
        }
        nextWave();
    }

    private void nextWave() {
        int total = sizes[phase] / 10;
        int wings = 0;
        float dp = 0;
        for (int side = 0; side < 2; side++) {
            var fleet = engine.getFleetManager(side);
            fleet.setSuppressDeploymentMessages(true);
            int count = 0;
            for (var c : carriers) if (c.getOwner() == side) count++;
            for (int i = count; i < (total + 1 - side) / 2; i++) {
                var point = new Vector2f(((i-1) % 17 - 8) * 340, (side == 0 ? -1 : 1) * (1100 + 245 * ((i-1) / 17)));
                var ship = fleet.spawnShipOrWing("condor_Attack", point, side == 0 ? 90 : 270, 0);
                carriers.add(ship);
            }
        }
        for (var s : carriers) {
            wings += s.getVariant().getWings().size();
            dp += s.getFleetMember().getUnmodifiedDeploymentPointsCost();
            s.getMutableStats().getHullDamageTakenMult().modifyMult("frbench", 0f);
        }
        System.out.println("FRBENCH dp=" + dp + " carriers=" + carriers.size() + " wings=" + wings + " state=" + Global.getCurrentState());
        if (dp != sizes[phase] || wings != 2 * total) throw new IllegalStateException("Unexpected fleet composition");
        start = previous = System.nanoTime();
    }

    public void advance(float dt, List<InputEventAPI> events) {
        if (dest == null || Global.getCurrentState() != GameState.COMBAT || engine.isPaused()) return;
        if (ticks == 0 && engine.getShips().stream().filter(s -> s.getHullSpec().getHullId().equals("condor")).count() < 2) return;
        ticks++;
        try {
            if (ticks == 1) setup();
            var view = engine.getViewport();
            view.setExternalControl(true);
            view.set(-4000f, -2250f, 8000f, 4500f);
            view.setViewMult(5f);
            view.setCenter(center);
            engine.getFogOfWar(0).revealAroundPoint(this, 0, 0, 10000);
            long now = System.nanoTime();
            double elapsed = (now-start) / 1e9;
            int alive = 0, wings = 0;
            for (var ship : carriers) if (ship.isAlive() && engine.isInPlay(ship)) {
                alive++;
                wings += ship.getAllWings().size();
            }
            int fighters = 0;
            for (var ship : engine.getShips()) if (ship.isFighter() && ship.isAlive()) fighters++;
            csv.append(sizes[phase] + "," + now + "," + elapsed + "," + (now-previous) + "," + dt + "," + engine.getShips().size() + "," + alive + "," + wings + "," + fighters + "," + view.getVisibleWidth() + ",\"" + System.getProperty("xcore.status") + "\"\n");
            previous = now;
            if (ticks % 200 == 0) System.out.println("FRBENCH " + elapsed + "s " + alive + " carriers " + wings + " wings " + fighters + " fighters");
            if (elapsed >= Integer.getInteger("fr.bench.seconds", 45)) {
                System.out.println(csv);
                csv.setLength(0);
                if (++phase < sizes.length) {
                    nextWave();
                    return;
                }
                System.out.println("FRBENCH complete");
                System.exit(0);
            }
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(2);
        }
    }
}
