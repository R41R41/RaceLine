package io.github.r41r41.raceline.core.motion;

import io.github.r41r41.raceline.core.math.Vec3;

/**
 * 剛体の変換（回転 + 平行移動）。ポータルの入口から出口への写しを、ポータルの型に頼らずに持つ（試験できるように、Minecraft にも頼らない）。
 * 回転は行優先の 3x3 行列。
 */
public record Xform(double[] m, Vec3 t) {

    public static final Xform IDENTITY = new Xform(new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1}, Vec3.ZERO);

    /** 板（ポータル）の形: 中心・表の向き・板の上の向き。右は、ポータルMOD の定義と同じ {@code right = normal × up}。 */
    public record Plate(Vec3 center, Vec3 normal, Vec3 up) {
        public Vec3 right() { return normal.cross(up); }
    }

    /**
     * 入口の板から出口の板への写し。ポータルMOD の {@code PortalTransformation.between} と同じ式:
     * R = -rb·raᵀ + ub·uaᵀ - nb·naᵀ（右と表を反転、上は保つ。板の面内で 180° 回して表から裏へ抜ける向きに写す）。
     */
    public static Xform between(Plate from, Plate to) {
        Vec3 ra = from.right(), ua = from.up(), na = from.normal();
        Vec3 rb = to.right(), ub = to.up(), nb = to.normal();
        double[] r = new double[9];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                r[i * 3 + j] = -c(rb, i) * c(ra, j) + c(ub, i) * c(ua, j) - c(nb, i) * c(na, j);
            }
        }
        Vec3 rot = apply(r, from.center());
        return new Xform(r, to.center().sub(rot));
    }

    /** 回転行列（行優先）と、原点が写る先から作る。 */
    public static Xform of(double[] m, Vec3 originImage) { return new Xform(m.clone(), originImage); }

    public Vec3 point(Vec3 p) { return apply(m, p).add(t); }

    public Vec3 vector(Vec3 v) { return apply(m, v); }

    public Xform inverse() {
        double[] tr = {m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8]};
        return new Xform(tr, apply(tr, t).neg());
    }

    private static Vec3 apply(double[] m, Vec3 v) {
        return new Vec3(m[0] * v.x() + m[1] * v.y() + m[2] * v.z(),
                m[3] * v.x() + m[4] * v.y() + m[5] * v.z(),
                m[6] * v.x() + m[7] * v.y() + m[8] * v.z());
    }

    private static double c(Vec3 v, int i) { return i == 0 ? v.x() : i == 1 ? v.y() : v.z(); }
}
