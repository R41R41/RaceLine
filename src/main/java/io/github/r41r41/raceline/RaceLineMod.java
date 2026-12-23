package io.github.r41r41.raceline;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class RaceLineMod implements ModInitializer {
    public static final String MOD_ID = "raceline";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        // The version string is filled in per node by Stonecutter (see stonecutter.gradle.kts).
        String mc = /*$ minecraft*/ "26.4.1";
        LOGGER.info("RaceLine loaded ({})", mc);
        // Each layer owns its own init; keep this order (world before the layers that read tracks).
        io.github.r41r41.raceline.world.TrackWorld.init();
        io.github.r41r41.raceline.ride.Ride.init();
        io.github.r41r41.raceline.race.Race.init();
        io.github.r41r41.raceline.hoop.Hoops.init();
        io.github.r41r41.raceline.editor.Editor.init();
        // Optional portal mod: only touches its classes when it is installed.
        io.github.r41r41.raceline.portal.PortalCompat.init();
    }
}
