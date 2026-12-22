package io.github.r41r41.raceline.core.math;

/**
 * 3 次元ベクトル（不変、double）。Minecraft のクラスは使わない（版ごとに名前が違うため）。
 * sin/cos などは StrictMath を使う。Math の intrinsic は CPU で最後の桁が変わりうるので、
 * サーバーと手元で同じ結果を出す（決定的）ために StrictMath に固定している。
 * 座標系は Minecraft と同じ（x 東、y 上、z 南）。右手系の外積をそのまま使う。
 */
public record Vec3(double x, double y, double z) {
    public static final Vec3 ZERO = new Vec3(0, 0, 0);
    public static final Vec3 X = new Vec3(1, 0, 0);
    public static final Vec3 Y = new Vec3(0, 1, 0);
    public static final Vec3 Z = new Vec3(0, 0, 1);

    public Vec3 add(Vec3 o) { return new Vec3(x + o.x, y + o.y, z + o.z); }
    public Vec3 sub(Vec3 o) { return new Vec3(x - o.x, y - o.y, z - o.z); }
    public Vec3 scale(double k) { return new Vec3(x * k, y * k, z * k); }
    public Vec3 neg() { return new Vec3(-x, -y, -z); }
    public double dot(Vec3 o) { return x * o.x + y * o.y + z * o.z; }

    public Vec3 cross(Vec3 o) {
        return new Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x);
    }

    public double lengthSq() { return x * x + y * y + z * z; }
    public double length() { return Math.sqrt(lengthSq()); } // sqrt は IEEE で正確（決定的）
    public double distance(Vec3 o) { return sub(o).length(); }

    /** 長さ 1 にする。ほぼ 0 のベクトルは fallback を返す。 */
    public Vec3 normalizeOr(Vec3 fallback) {
        double l = length();
        return l < 1e-12 ? fallback : scale(1.0 / l);
    }

    public Vec3 normalize() { return normalizeOr(ZERO); }

    public Vec3 lerp(Vec3 o, double t) {
        return new Vec3(x + (o.x - x) * t, y + (o.y - y) * t, z + (o.z - z) * t);
    }

    /** this から n 方向の成分を引く（n は長さ 1）。 */
    public Vec3 rejectFrom(Vec3 n) { return sub(n.scale(dot(n))); }

    /** 軸 axis（長さ 1）まわりに angle ラジアン回す（ロドリゲスの式）。 */
    public Vec3 rotateAbout(Vec3 axis, double angle) {
        double c = StrictMath.cos(angle), s = StrictMath.sin(angle);
        return scale(c).add(axis.cross(this).scale(s)).add(axis.scale(axis.dot(this) * (1 - c)));
    }

    /** v に直交する任意の単位ベクトル。 */
    public Vec3 anyPerpendicular() {
        Vec3 a = Math.abs(x) < 0.9 ? X : Y;
        return cross(a).normalize();
    }

    public boolean isFinite() {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
    }
}
