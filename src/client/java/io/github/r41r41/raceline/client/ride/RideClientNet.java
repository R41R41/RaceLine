package io.github.r41r41.raceline.client.ride;

import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.ride.RideDriver;
import io.github.r41r41.raceline.ride.RidePayloads;
import io.github.r41r41.raceline.ride.RideRuntime;
import io.github.r41r41.raceline.ride.RideSession;
import io.github.r41r41.raceline.ride.RideStateData;
import io.github.r41r41.raceline.ride.RideSync;
import io.github.r41r41.raceline.world.TrackLookups;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/** Client side of the ride payloads. */
public final class RideClientNet {
    private RideClientNet() {}

    /** Dev autopilot (set by the server's command; the system property turns it on from the start for unattended tests). */
    public static volatile boolean autopilot = Boolean.getBoolean("raceline.devAutopilot");

    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(RidePayloads.StateS2C.TYPE, (payload, context) -> onState(context.client(), payload.data()));
        ClientPlayNetworking.registerGlobalReceiver(RidePayloads.CarryS2C.TYPE, (payload, context) -> {
            carry = payload.data();
            carryNano = System.nanoTime();
        });
        ClientPlayNetworking.registerGlobalReceiver(RidePayloads.AutopilotS2C.TYPE, (payload, context) -> autopilot = payload.on());
    }

    /** The road state to continue with after going through a portal into another dimension (installed by RideClient once we drive that entity). */
    static volatile RideStateData carry;
    static volatile long carryNano;

    public static void send(RideStateData d) {
        ClientPlayNetworking.send(new RidePayloads.StateC2S(d));
    }

    private static void onState(Minecraft mc, RideStateData d) {
        Level level = mc.level;
        if (level == null || mc.player == null) return;
        Entity e = level.getEntity(d.entityId());
        if (e == null || RideClient.drivenLocally(mc, e)) return;
        if (!d.active()) {
            RideSession s = RideRuntime.session(e, false);
            if (s != null && !s.authority) s.clear();
            return;
        }
        Track tr = TrackLookups.client().get(RideDriver.dimensionId(level), d.trackId());
        RideSync.apply(e, d, tr, level.getGameTime(), null);
    }
}
