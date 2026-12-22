package io.github.r41r41.raceline.ride;

import net.minecraft.world.entity.Entity;

/** Static accessors for sessions and shared dev switches. */
public final class RideRuntime {
    private RideRuntime() {}

    public static final boolean LOG = Boolean.getBoolean("raceline.rideLog");
    public static final int LOG_EVERY = Integer.getInteger("raceline.rideLogEvery", 5);

    public static RideSession session(Entity e, boolean create) {
        RideHolder h = (RideHolder) e;
        RideSession s = h.raceline$getRide();
        if (s == null && create) {
            s = new RideSession();
            h.raceline$setRide(s);
        }
        return s;
    }

    public static boolean active(Entity e) {
        RideSession s = ((RideHolder) e).raceline$getRide();
        return s != null && s.state != null;
    }

    /** The session that carries this entity visually: its own, or its vehicle's (riders tilt with the vehicle). */
    public static RideSession carrier(Entity e) {
        RideSession s = live(e);
        if (s != null) return s;
        Entity v = e.getVehicle();
        return v == null ? null : live(v);
    }

    /** A session that is on the road now; a display mirror that stopped receiving updates counts as gone. */
    private static RideSession live(Entity e) {
        RideSession s = ((RideHolder) e).raceline$getRide();
        if (s == null || s.state == null) return null;
        if (!s.authority && e.level().getGameTime() - s.updateTick > 8) return null;
        return s;
    }

    /** Server-side: is this entity (or what it rides) currently carried by a fresh road session? Used to relax anti-cheat. */
    public static boolean serverRelaxed(Entity player) {
        if (fresh(player)) return true;
        Entity v = player.getVehicle();
        while (v != null) {
            if (fresh(v)) return true;
            v = v.getVehicle();
        }
        return false;
    }

    private static boolean fresh(Entity e) {
        RideSession s = ((RideHolder) e).raceline$getRide();
        if (s == null || s.state == null) return false;
        return e.level().getGameTime() - s.updateTick <= 40;
    }
}
