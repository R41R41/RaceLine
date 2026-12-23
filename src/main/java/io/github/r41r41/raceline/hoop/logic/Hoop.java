package io.github.r41r41.raceline.hoop.logic;

import io.github.r41r41.raceline.core.math.Vec3;

/**
 * One hoop in the air: a disk (centre, radius, facing) in a dimension. It can be passed from either side.
 *
 * @param points what it is worth in a score course
 */
public record Hoop(String dimension, Vec3 pos, double radius, Vec3 normal, int points) {
    public static final double MIN_RADIUS = 0.75, MAX_RADIUS = 32;
    public static final int MAX_POINTS = 1000;
    /** The middle part (this share of the radius) counts double in a score course. */
    public static final double BULLSEYE = 1.0 / 3.0;

    /** Where a movement went through the hoop: how far along it (0..1], how far from the centre (blocks), and in the facing direction or against it. */
    public record Cross(double fraction, double fromCentre, boolean forward) {}

    public Hoop {
        normal = normal.normalizeOr(Vec3.Z);
        radius = Math.max(MIN_RADIUS, Math.min(MAX_RADIUS, radius));
        points = Math.max(1, Math.min(MAX_POINTS, points));
    }

    /** Did the straight movement from a to b go through this hoop? Null if not. Starting exactly on the disk does not count (arriving on it does). */
    public Cross cross(Vec3 a, Vec3 b) {
        double d0 = a.sub(pos).dot(normal), d1 = b.sub(pos).dot(normal);
        boolean fwd = d0 < 0 && d1 >= 0, back = d0 > 0 && d1 <= 0;
        if (!fwd && !back) return null;
        double f = d0 / (d0 - d1);
        double r = a.lerp(b, f).distance(pos);
        return r <= radius ? new Cross(f, r, fwd) : null;
    }

    public boolean bullseye(Cross c) { return c.fromCentre() <= radius * BULLSEYE; }

    public Hoop withPos(Vec3 p) { return new Hoop(dimension, p, radius, normal, points); }

    public Hoop withRadius(double r) { return new Hoop(dimension, pos, r, normal, points); }

    public Hoop withNormal(Vec3 n) { return new Hoop(dimension, pos, radius, n, points); }

    public Hoop withPoints(int p) { return new Hoop(dimension, pos, radius, normal, p); }

    /** A facing from a view direction: yaw and pitch rounded to 15 degrees, so that hoops placed by hand line up. */
    public static Vec3 snap(Vec3 dir) {
        Vec3 d = dir.normalizeOr(Vec3.Z);
        double step = Math.toRadians(15);
        double pitch = Math.round(Math.asin(Math.max(-1, Math.min(1, d.y()))) / step) * step;
        double yaw = Math.round(Math.atan2(d.x(), d.z()) / step) * step;
        return new Vec3(Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch)).normalizeOr(Vec3.Z);
    }

    /** Turn the facing: yaw about the vertical, pitch up or down (stops at straight up / down). */
    public Hoop turned(double yawDeg, double pitchDeg) {
        double pitch = Math.asin(Math.max(-1, Math.min(1, normal.y()))) + Math.toRadians(pitchDeg);
        pitch = Math.max(-Math.PI / 2, Math.min(Math.PI / 2, pitch));
        double yaw = Math.atan2(normal.x(), normal.z()) + Math.toRadians(yawDeg);
        return withNormal(new Vec3(Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch)));
    }
}
