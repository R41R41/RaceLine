package io.github.r41r41.raceline.core.math;

/**
 * 四元数（不変、double）。(w, x, y, z)。回転の合成・ベクトルの回転・基底からの変換に使う。
 */
public record Quat(double w, double x, double y, double z) {
    public static final Quat IDENTITY = new Quat(1, 0, 0, 0);

    public static Quat fromAxisAngle(Vec3 axis, double angle) {
        double h = angle * 0.5, s = StrictMath.sin(h);
        Vec3 a = axis.normalize();
        return new Quat(StrictMath.cos(h), a.x() * s, a.y() * s, a.z() * s);
    }

    /**
     * 回転行列の列 (ax, ay, az)（ローカルの +X, +Y, +Z がワールドで向く先。右手系で直交・単位）から作る。
     * Minecraft のエンティティのローカル軸は +Z が前、+Y が上、+X が左なので、
     * 道のフレーム（T 前, N 上, B 右）からは fromBasis(B.neg(), N, T) で作る。
     */
    public static Quat fromBasis(Vec3 ax, Vec3 ay, Vec3 az) {
        double m00 = ax.x(), m10 = ax.y(), m20 = ax.z();
        double m01 = ay.x(), m11 = ay.y(), m21 = ay.z();
        double m02 = az.x(), m12 = az.y(), m22 = az.z();
        double tr = m00 + m11 + m22;
        double w, x, y, z;
        if (tr > 0) {
            double s = Math.sqrt(tr + 1.0) * 2;
            w = 0.25 * s;
            x = (m21 - m12) / s;
            y = (m02 - m20) / s;
            z = (m10 - m01) / s;
        } else if (m00 > m11 && m00 > m22) {
            double s = Math.sqrt(1.0 + m00 - m11 - m22) * 2;
            w = (m21 - m12) / s;
            x = 0.25 * s;
            y = (m01 + m10) / s;
            z = (m02 + m20) / s;
        } else if (m11 > m22) {
            double s = Math.sqrt(1.0 + m11 - m00 - m22) * 2;
            w = (m02 - m20) / s;
            x = (m01 + m10) / s;
            y = 0.25 * s;
            z = (m12 + m21) / s;
        } else {
            double s = Math.sqrt(1.0 + m22 - m00 - m11) * 2;
            w = (m10 - m01) / s;
            x = (m02 + m20) / s;
            y = (m12 + m21) / s;
            z = 0.25 * s;
        }
        return new Quat(w, x, y, z).normalize();
    }

    public Quat mul(Quat o) {
        return new Quat(
                w * o.w - x * o.x - y * o.y - z * o.z,
                w * o.x + x * o.w + y * o.z - z * o.y,
                w * o.y - x * o.z + y * o.w + z * o.x,
                w * o.z + x * o.y - y * o.x + z * o.w);
    }

    public Quat conjugate() { return new Quat(w, -x, -y, -z); }

    public Quat normalize() {
        double l = Math.sqrt(w * w + x * x + y * y + z * z);
        return l < 1e-15 ? IDENTITY : new Quat(w / l, x / l, y / l, z / l);
    }

    public Vec3 rotate(Vec3 v) {
        // v' = v + 2w(q×v) + 2 q×(q×v)
        Vec3 q = new Vec3(x, y, z);
        Vec3 t = q.cross(v).scale(2);
        return v.add(t.scale(w)).add(q.cross(t));
    }

    public double dot(Quat o) { return w * o.w + x * o.x + y * o.y + z * o.z; }

    /** 球面線形補間（最短側）。カメラや他人の姿勢の描画の補間に使う。 */
    public Quat slerp(Quat o, double t) {
        double d = dot(o);
        Quat b = o;
        if (d < 0) {
            d = -d;
            b = new Quat(-o.w, -o.x, -o.y, -o.z);
        }
        if (d > 0.9995) {
            return new Quat(w + (b.w - w) * t, x + (b.x - x) * t, y + (b.y - y) * t, z + (b.z - z) * t).normalize();
        }
        double th = StrictMath.acos(d);
        double sin = StrictMath.sin(th);
        double a = StrictMath.sin((1 - t) * th) / sin, c = StrictMath.sin(t * th) / sin;
        return new Quat(w * a + b.w * c, x * a + b.x * c, y * a + b.y * c, z * a + b.z * c).normalize();
    }
}
