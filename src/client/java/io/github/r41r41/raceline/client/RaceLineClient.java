package io.github.r41r41.raceline.client;

import io.github.r41r41.raceline.RaceLineMod;
import net.fabricmc.api.ClientModInitializer;

public class RaceLineClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        String mc = /*$ minecraft*/ "26.4.1";
        RaceLineMod.LOGGER.info("RaceLine loaded ({}) [client]", mc);
        io.github.r41r41.raceline.client.world.TrackWorldClient.init();
        io.github.r41r41.raceline.client.ride.RideClient.init();
        io.github.r41r41.raceline.client.race.RaceClient.init();
        io.github.r41r41.raceline.client.editor.EditorClient.init();
        io.github.r41r41.raceline.client.hoop.HoopClient.init();
    }
}
