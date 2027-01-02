package data.missions.frcarriers;

import com.fs.starfarer.api.fleet.*;
import com.fs.starfarer.api.mission.*;

public class MissionDefinition implements MissionDefinitionPlugin {
    public void defineMission(MissionDefinitionAPI api) {
        api.initFleet(FleetSide.PLAYER, "Alpha", FleetGoal.ATTACK, false);
        api.initFleet(FleetSide.ENEMY, "Bravo", FleetGoal.ATTACK, true);
        api.setFleetTagline(FleetSide.PLAYER, "Condor benchmark");
        api.setFleetTagline(FleetSide.ENEMY, "Condor benchmark");
        api.addToFleet(FleetSide.PLAYER, "condor_Attack", FleetMemberType.SHIP, "Alpha", true);
        api.addToFleet(FleetSide.ENEMY, "condor_Attack", FleetMemberType.SHIP, "Bravo", true);
        api.addBriefingItem("Deploy the Condor and unpause. Reinforcements and the camera are automatic.");
        api.initMap(-6000f, 6000f, -5000f, 5000f);
        api.addPlugin(new bench.Carriers());
    }
}
