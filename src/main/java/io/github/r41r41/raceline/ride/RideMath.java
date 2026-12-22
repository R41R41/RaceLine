package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.core.math.Quat;
import io.github.r41r41.raceline.core.math.Vec3;

/** Conversions between the core math types and Minecraft's. */
public final class RideMath {
    private RideMath() {}

    public static final double DEG = Math.PI / 180.0;

    public static Vec3 core(net.minecraft.world.phys.Vec3 v) { return new Vec3(v.x, v.y, v.z); }

    public static net.minecraft.world.phys.Vec3 mc(Vec3 v) { return new net.minecraft.world.phys.Vec3(v.x(), v.y(), v.z()); }

    public static double wrapDeg(double a) {
        a %= 360.0;
        if (a >= 180.0) a -= 360.0;
        if (a < -180.0) a += 360.0;
        return a;
    }

    /** Minecraft's view vector for (yaw, pitch) in degrees, in the local axes (+Z forward at yaw 0). */
    public static Vec3 dir(double yawDeg, double pitchDeg) {
        double y = yawDeg * DEG, p = pitchDeg * DEG;
        double cp = StrictMath.cos(p);
        return new Vec3(-StrictMath.sin(y) * cp, -StrictMath.sin(p), StrictMath.cos(y) * cp);
    }

    public static double yawOf(Vec3 d) { return StrictMath.atan2(-d.x(), d.z()) / DEG; }

    public static double pitchOf(Vec3 d) {
        double y = Math.max(-1, Math.min(1, d.y()));
        return -StrictMath.asin(y) / DEG;
    }
}
