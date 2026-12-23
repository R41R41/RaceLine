package io.github.r41r41.raceline.hoop.logic;

import io.github.r41r41.raceline.core.math.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleBinaryOperator;

/** The sample course: a winding way down, for elytra (or a boat of courage), not lower than a little above the ground. */
public final class DemoHoops {
    private DemoHoops() {}

    static final int COUNT = 12;
    static final double GAP = 22, SWING = 14, DROP = 4;

    /** @param ground the height of the ground at (x, z) */
    public static List<Hoop> build(String dimension, Vec3 from, Vec3 look, DoubleBinaryOperator ground) {
        Vec3 f = new Vec3(look.x(), 0, look.z()).normalizeOr(Vec3.Z);
        Vec3 side = new Vec3(f.z(), 0, -f.x());
        List<Vec3> pts = new ArrayList<>();
        double y = from.y();
        for (int i = 0; i < COUNT; i++) {
            Vec3 p = from.add(f.scale(12 + GAP * i)).add(side.scale(SWING * Math.sin(i * 0.8)));
            double r = radius(i);
            y = Math.max(y - (i == 0 ? 0 : DROP), ground.applyAsDouble(p.x(), p.z()) + r + 2);
            pts.add(new Vec3(p.x(), y, p.z()));
        }
        List<Hoop> out = new ArrayList<>();
        for (int i = 0; i < COUNT; i++) {
            Vec3 a = pts.get(Math.max(0, i - 1)), b = pts.get(Math.min(COUNT - 1, i + 1));
            out.add(new Hoop(dimension, pts.get(i), radius(i), i == 0 ? f : b.sub(a), i % 4 == 3 ? 50 : i % 2 == 1 ? 20 : 10));
        }
        return out;
    }

    /** The ones worth more are smaller. */
    private static double radius(int i) { return i % 4 == 3 ? 2.0 : i % 2 == 1 ? 3.0 : 4.0; }
}
