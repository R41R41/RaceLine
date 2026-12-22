package io.github.r41r41.raceline.race.logic;

/** The speed rule of the anti-cheat: nothing may be faster than the vehicle's top speed times a factor. */
public final class SpeedGuard {
    private SpeedGuard() {}

    /** Default factor on top of {@code maxSpeed} (provisional). Slopes, boost pads and jumps legitimately exceed maxSpeed. */
    public static final double DEFAULT_FACTOR = 1.6;

    /** Is the speed (blocks/tick) above the allowed one? */
    public static boolean tooFast(double speedPerTick, double maxSpeedPerTick, double factor) {
        return speedPerTick > maxSpeedPerTick * factor;
    }

    /** Is the distance moved over {@code ticks} ticks more than the allowed amount (a teleport or a shortcut)? */
    public static boolean tooFar(double distance, int ticks, double maxSpeedPerTick, double factor) {
        return distance > maxSpeedPerTick * factor * Math.max(1, ticks) + 1.0;
    }
}
