package io.github.r41r41.raceline.race.logic;

import io.github.r41r41.raceline.core.motion.Autopilot;
import io.github.r41r41.raceline.core.motion.Input;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.VehicleProfile;

/**
 * The dev pilot for bots (and for a human's dev autopilot during a race): the ride layer's centre-line steering plus a
 * speed governor. The steering alone is not enough on a road of ice: the boat has no brakes to speak of and sliding
 * sideways cannot be corrected at speed, so it holds a target speed (throttle on below it, off above it).
 */
public final class Pilot {
    private Pilot() {}

    /** Target speed in blocks per tick for the demo course (provisional; the demo course is passable up to about 1.2). */
    public static final double DEFAULT_SPEED = 1.1;

    public static Input drive(MotionState st, VehicleProfile prof, double targetSpeed) {
        if (st == null || !st.onTrack || prof == null) return Input.NONE;
        return new Input(st.speed() < targetSpeed ? 1.0 : 0.0, Autopilot.steer(st, prof));
    }
}
