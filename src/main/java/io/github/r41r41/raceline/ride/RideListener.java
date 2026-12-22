package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.track.Track;
import net.minecraft.world.entity.Entity;

/**
 * Server-side observer of rides (for the race layer). Called on the server thread, once per update of a ride:
 * every tick for rides the server drives, and every report (about once per tick) for rides a client drives.
 * Register with {@link RideApi#addListener}.
 */
public interface RideListener {
    /** An entity got onto a road. */
    default void onStart(Entity entity, Track track, MotionState state) {}

    /**
     * The ride advanced. progress is the unwrapped distance along the road (laps * length + s), so a closed road keeps
     * counting up across the start line. Use {@link RideApi#gateCrossed} to turn two values into "passed the gate".
     */
    default void onProgress(Entity entity, Track track, double progressBefore, double progressAfter, MotionState state) {}

    /** The ride ended (left the road for good, dismounted, timed out). */
    default void onEnd(Entity entity, Track track, String reason) {}
}
