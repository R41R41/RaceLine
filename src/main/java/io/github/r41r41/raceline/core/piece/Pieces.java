package io.github.r41r41.raceline.core.piece;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;

import java.util.ArrayList;
import java.util.List;

/**
 * 部品（直線・カーブ・バンク付きカーブ・ループ・螺旋・ジャンプ台・壁走り）を、前の姿勢から点の列として作る。
 * エディタが「差し込むと滑らかにつながる」ために使う。
 *
 * <p>選び方: 曲線は解析式 c(τ), τ∈[0,1] で表し、各点のハンドルは c'(τ)·Δτ/3（エルミートの接線を Bezier の制御点にしたもの）。
 * 接線が正確なので、15° 刻みの点で円・ループが相対 1e-5 ほどの誤差で表せる。
 * 部品どうしは位置・接線・基準の上・バンクが一致するので、継ぎ目で位置とフレームが連続する（曲率は段差が出ることがある）。
 * 角度は度。バンクは、直線は右へ倒れる向きが正、カーブ・螺旋は内側へ倒れる向きが正。
 */
public final class Pieces {
    private Pieces() {}

    private interface PathFn {
        Vec3 pos(double tau);
        /** dpos/dτ */
        Vec3 d(double tau);
        /** 基準の上（接線に直交させて使う） */
        Vec3 ref(double tau);
        /** バンク（ラジアン、右へ倒れる向きが正） */
        double bank(double tau);
    }

    private static double smooth(double x) { return x * x * (3 - 2 * x); }
    private static double dsmooth(double x) { return 6 * x * (1 - x); }
    private static double lerp(double a, double b, double x) { return a + (b - a) * x; }

    private static Piece build(PathFn f, int segs, double width, SurfaceType surface) {
        List<Track.Node> nodes = new ArrayList<>();
        double dTau = 1.0 / segs;
        for (int i = 0; i <= segs; i++) {
            double tau = i * dTau;
            Vec3 d = f.d(tau);
            Vec3 t = d.normalize();
            Vec3 ref = f.ref(tau).rejectFrom(t).normalize();
            double b = f.bank(tau);
            Vec3 up = ref.scale(StrictMath.cos(b)).add(t.cross(ref).scale(StrictMath.sin(b))).normalize();
            Vec3 h = d.scale(dTau / 3.0);
            nodes.add(new Track.Node(f.pos(tau), h.neg(), h, up, width, surface));
        }
        Vec3 t1 = f.d(1).normalize();
        Pose end = new Pose(f.pos(1), t1, f.ref(1).rejectFrom(t1).normalize(), f.bank(1));
        return new Piece(nodes, end);
    }

    private static int arcSegs(double angleRad) {
        return Math.max(2, (int) Math.ceil(angleRad / (Math.PI / 12)));
    }

    /** 直線。バンクは終わりまでに bankEndDeg（右へ倒れる向きが正）へひねる。 */
    public static Piece straight(Pose p, double length, double bankEndDeg, double width, SurfaceType surface) {
        double b1 = Math.toRadians(bankEndDeg);
        PathFn f = new PathFn() {
            public Vec3 pos(double x) { return p.pos().add(p.t().scale(length * x)); }
            public Vec3 d(double x) { return p.t().scale(length); }
            public Vec3 ref(double x) { return p.ref(); }
            public double bank(double x) { return lerp(p.bank(), b1, smooth(x)); }
        };
        return build(f, Math.max(1, (int) Math.ceil(length / 8.0)), width, surface);
    }

    /**
     * カーブ。angleDeg が正で右、負で左。bankEndInsideDeg は終わりのバンク（内側へ倒れる向きが正）。
     * 基準の上 ref のまわりに水平に曲がる。
     */
    public static Piece curve(Pose p, double radius, double angleDeg, double bankEndInsideDeg, double width, SurfaceType surface) {
        double side = Math.signum(angleDeg);
        if (side == 0) throw new IllegalArgumentException("angle が 0");
        double th = Math.toRadians(Math.abs(angleDeg));
        double b1 = side * Math.toRadians(bankEndInsideDeg);
        Vec3 t0 = p.t(), b0 = p.right();
        PathFn f = new PathFn() {
            public Vec3 pos(double x) {
                double ph = th * x;
                return p.pos().add(t0.scale(radius * StrictMath.sin(ph))).add(b0.scale(side * radius * (1 - StrictMath.cos(ph))));
            }
            public Vec3 d(double x) {
                double ph = th * x;
                return t0.scale(radius * th * StrictMath.cos(ph)).add(b0.scale(side * radius * th * StrictMath.sin(ph)));
            }
            public Vec3 ref(double x) { return p.ref(); }
            public double bank(double x) { return lerp(p.bank(), b1, smooth(x)); }
        };
        return build(f, arcSegs(th), width, surface);
    }

    /**
     * ループ（縦の円）。offsetRight は出口を右へずらす量（入口と出口がぶつからないように。0 なら同じ位置）。
     * ずらしは smoothstep なので、入口と出口の接線は元の向きのまま。
     * 面の法線は円の中心を向く（頂上で下向き）。バンクは入口のまま保つ。
     */
    public static Piece loop(Pose p, double radius, double offsetRight, double width, SurfaceType surface) {
        Vec3 t0 = p.t(), r0 = p.ref(), b0 = p.right();
        double twoPi = 2 * Math.PI;
        PathFn f = new PathFn() {
            public Vec3 pos(double x) {
                double ph = twoPi * x;
                return p.pos().add(t0.scale(radius * StrictMath.sin(ph))).add(r0.scale(radius * (1 - StrictMath.cos(ph))))
                        .add(b0.scale(offsetRight * smooth(x)));
            }
            public Vec3 d(double x) {
                double ph = twoPi * x;
                return t0.scale(twoPi * radius * StrictMath.cos(ph)).add(r0.scale(twoPi * radius * StrictMath.sin(ph)))
                        .add(b0.scale(offsetRight * dsmooth(x)));
            }
            public Vec3 ref(double x) {
                double ph = twoPi * x;
                return t0.scale(-StrictMath.sin(ph)).add(r0.scale(StrictMath.cos(ph)));
            }
            public double bank(double x) { return p.bank(); }
        };
        return build(f, 24, width, surface);
    }

    /**
     * 螺旋。turns が正で右回り（負で左回り）、rise は登る高さ（負で下る）。
     * 登り始めと登り終わりは smoothstep で水平に戻るので、前後の部品と傾きなくつながる。
     * bankInsideDeg は中ほどのバンク（内側へ倒れる向きが正。入口・出口では p のバンクへ滑らかに戻る）。
     */
    public static Piece helix(Pose p, double radius, double turns, double rise, double bankInsideDeg, double width, SurfaceType surface) {
        double side = Math.signum(turns);
        if (side == 0) throw new IllegalArgumentException("turns が 0");
        double big = 2 * Math.PI * Math.abs(turns);
        double b1 = side * Math.toRadians(bankInsideDeg);
        Vec3 t0 = p.t(), b0 = p.right(), r0 = p.ref();
        PathFn f = new PathFn() {
            public Vec3 pos(double x) {
                double ph = big * x;
                return p.pos().add(t0.scale(radius * StrictMath.sin(ph))).add(b0.scale(side * radius * (1 - StrictMath.cos(ph))))
                        .add(r0.scale(rise * smooth(x)));
            }
            public Vec3 d(double x) {
                double ph = big * x;
                return t0.scale(radius * big * StrictMath.cos(ph)).add(b0.scale(side * radius * big * StrictMath.sin(ph)))
                        .add(r0.scale(rise * dsmooth(x)));
            }
            public Vec3 ref(double x) { return p.ref(); }
            public double bank(double x) {
                // 中ほどで b1、両端で p.bank()（sin カーブの山）
                return lerp(p.bank(), b1, StrictMath.sin(Math.PI * x));
            }
        };
        return build(f, arcSegs(big), width, surface);
    }

    /**
     * 縦に曲がる（ピッチを変える）。pitchDeg が正で上向きへ、負で下向きへ。arcLength は円弧の長さ。
     * 終わりの姿勢は傾いたまま（後ろに直線やジャンプ台をつなぐ）。
     */
    public static Piece pitch(Pose p, double arcLength, double pitchDeg, double width, SurfaceType surface) {
        double sgn = Math.signum(pitchDeg);
        if (sgn == 0) throw new IllegalArgumentException("pitch が 0");
        double th = Math.toRadians(Math.abs(pitchDeg));
        double radius = arcLength / th;
        Vec3 t0 = p.t(), r0 = p.ref();
        PathFn f = new PathFn() {
            public Vec3 pos(double x) {
                double ph = th * x;
                return p.pos().add(t0.scale(radius * StrictMath.sin(ph))).add(r0.scale(sgn * radius * (1 - StrictMath.cos(ph))));
            }
            public Vec3 d(double x) {
                double ph = th * x;
                return t0.scale(radius * th * StrictMath.cos(ph)).add(r0.scale(sgn * radius * th * StrictMath.sin(ph)));
            }
            public Vec3 ref(double x) {
                double ph = th * x;
                return t0.scale(-sgn * StrictMath.sin(ph)).add(r0.scale(StrictMath.cos(ph)));
            }
            public double bank(double x) { return p.bank(); }
        };
        return build(f, arcSegs(th), width, surface);
    }

    /**
     * ジャンプ台。登りへ曲がる円弧（長さの 40%）と、その傾きのままの直線（60%）。
     * 道をここで終わらせれば、その先は離れて飛ぶ（着地は別の道・部品）。
     */
    public static Piece jumpRamp(Pose p, double length, double pitchDeg, double width, SurfaceType surface) {
        Piece a = pitch(p, length * 0.4, Math.abs(pitchDeg), width, surface);
        Piece b = straight(a.end(), length * 0.6, Math.toDegrees(a.end().bank()), width, surface);
        return a.then(b);
    }

    /**
     * 壁走り。カーブしながら面が 90°（bankDeg）まで立ち上がり、壁の上を angleDeg 曲がり、また寝て出る。
     * 立ち上がり・寝る区間はそれぞれ rampDeg ぶんの角度のカーブ。壁の区間の面を押す力は v²/radius（速さが要る）。
     */
    public static Piece wallRun(Pose p, double radius, double angleDeg, double rampDeg, double bankDeg, double width, SurfaceType surface) {
        double sgn = Math.signum(angleDeg);
        Piece in = curve(p, radius, sgn * rampDeg, bankDeg, width, surface);
        Piece mid = curve(in.end(), radius, angleDeg, bankDeg, width, surface);
        Piece out = curve(mid.end(), radius, sgn * rampDeg, 0, width, surface);
        return in.then(mid).then(out);
    }
}
