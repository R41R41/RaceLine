package io.github.r41r41.raceline.world;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.piece.Pieces;
import io.github.r41r41.raceline.core.piece.Pose;
import io.github.r41r41.raceline.core.piece.TrackBuilder;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;

import java.util.function.IntBinaryOperator;

/**
 * 見本のコース。直線 → バンク付きカーブ → ループ → 壁走り → 螺旋 → 坂 → ジャンプ台を含む閉じた周回（小判形）。
 *
 * <p>路面: 氷が主（長い直線の終わりだけ青氷）。帯の縁には壁があるので、氷のままカーブも壁走りも螺旋も坂も曲がり切れる（壁に当たると外向きの速さだけが消える）。
 * 吸着（紫）は、速さが足りないと落ちるループだけ。加速床はスタートの直線とジャンプ台の手前。
 * 普通のブロックの路面は入れない（氷ボートは 1 tick に 4 割ずつ減速して止まる。馬・徒歩の見本が要る時は別に作る）。
 *
 * <p>作り方: 往路（直線・カーブ・ループ）→ 壁走りの U ターン → 復路（螺旋・坂・ジャンプ台）→ 平らな U ターン、
 * の小判形。往路・復路の変位は一度作って測り、閉じる条件（前後・横・高さ）から
 * 往路の直線の長さ・復路の直線の長さ・2 つ目の U ターンの半径を決める。高さは、登りと下りを同じ形の坂で釣り合わせる。
 * 完走の確かめは DemoCompletionTest（入口の速さ 0.5〜2.0）と DemoLapTest（レースの流れ）。
 */
public final class DemoTracks {
    private DemoTracks() {}

    private static final double W = 10;
    private static final double R_WALL = 32;

    /** 位置 pos、水平な向き forward（y 成分は無視）で始まる見本のコース。pos は道の中心線の始点。 */
    public static Track build(String id, Vec3 pos, Vec3 forward) {
        Vec3 f = new Vec3(forward.x(), 0, forward.z()).normalizeOr(Vec3.Z);
        Pose start = Pose.start(pos, f, Vec3.Y);

        // 1. 往路・復路を標準の姿勢から作って、変位を測る（長さ以外は位置に依らない）
        Pose std = Pose.start(Vec3.ZERO, Vec3.Z, Vec3.Y);
        double[] d1 = measure(std, b -> leg1(b, 0));
        double[] d2 = measure(std, b -> leg2(b, 0));
        // 往路の前進 a = d1[0] + X、復路の前進 c = d2[0] + Y。a = c かつ X, Y >= 0。
        double y = Math.max(8, d1[0] - d2[0] + 8);
        double x = d2[0] - d1[0] + y;
        // 横: b + 2*R1 - e - 2*R2 = 0 から R2
        double r2 = (d1[1] + 2 * R_WALL - d2[1]) / 2.0;
        if (r2 < 10) throw new IllegalStateException("2 つ目の U ターンの半径が小さすぎる: " + r2);

        TrackBuilder b = new TrackBuilder(start);
        leg1(b, x);
        b.add(Pieces.wallRun(b.pose(), R_WALL, 60, 60, 80, W, SurfaceType.ICE));
        leg2(b, y);
        b.add(Pieces.curve(b.pose(), r2, 180, 10, W, SurfaceType.ICE));
        return b.build(id, true);
    }

    /**
     * 地形に突っ込まない見本のコース。ground は (x, z) の地面の高さ（{@link Ground}。null なら地形を見ない）。
     * 道のどこかが地面より低くなる時は、コース全体をその分だけ持ち上げる。
     */
    public static Track build(String id, Vec3 pos, Vec3 forward, IntBinaryOperator ground) {
        Track t = build(id, pos, forward);
        double up = ground == null ? 0 : lift(t, ground);
        return up <= 0 ? t : build(id, pos.add(new Vec3(0, up, 0)), forward);
    }

    /** 道の全部を地面より上に出すのに要る高さ（要らなければ 0）。 */
    static double lift(Track t, IntBinaryOperator ground) {
        double up = 0;
        for (double s = 0; s < t.length(); s += 2) {
            Frame f = t.frameAt(s);
            for (int k = -2; k <= 2; k++) {
                Vec3 p = f.at(f.width() * k / 4, 0);
                up = Math.max(up, ground.applyAsInt((int) Math.floor(p.x()), (int) Math.floor(p.z())) + 0.3 - p.y());
            }
        }
        return up;
    }

    /** 往路: 加速床の直線 → バンク付きのカーブ（S 字）→ 直線 → ループ（吸着）→ 直線（extra だけ長く）。向きは元に戻る。 */
    private static void leg1(TrackBuilder b, double extra) {
        b.add(Pieces.straight(b.pose(), 24, 0, W, SurfaceType.BOOST));
        b.add(Pieces.curve(b.pose(), 40, 90, 20, W, SurfaceType.ICE));
        b.add(Pieces.straight(b.pose(), 24, -20, W, SurfaceType.ICE));
        b.add(Pieces.curve(b.pose(), 40, -90, 20, W, SurfaceType.ICE));
        b.add(Pieces.straight(b.pose(), 28, 0, W, SurfaceType.ICE));
        b.add(Pieces.loop(b.pose(), 12, 10, W, SurfaceType.MAGNET));
        b.add(Pieces.straight(b.pose(), 10 + extra, 0, W, SurfaceType.ICE));
    }

    /** 復路: 直線 → 螺旋（登る）→ 同じ高さだけ下る坂 → 加速床 → ジャンプ台（山）→ 着地の坂 → 直線（extra だけ長く）。 */
    private static void leg2(TrackBuilder b, double extra) {
        b.add(Pieces.straight(b.pose(), 12, 0, W, SurfaceType.ICE));
        b.add(Pieces.helix(b.pose(), 14, 1, 12, 20, W, SurfaceType.ICE));
        hill(b, -12, 15, 36, SurfaceType.ICE);
        b.add(Pieces.straight(b.pose(), 12, 0, W, SurfaceType.BOOST));
        hill(b, 6, 20, 14, SurfaceType.ICE);   // ジャンプ台（ここで速ければ飛ぶ）
        b.add(Pieces.straight(b.pose(), 6, 0, W, SurfaceType.ICE));
        hill(b, -6, 15, 20, SurfaceType.ICE);  // 着地の坂
        b.add(Pieces.straight(b.pose(), 8 + extra, 0, W, SurfaceType.BLUE_ICE));
    }

    /**
     * 高さ height（符号つき）だけ上がる／下がる坂。曲がる円弧（長さ arc、角度 pitchDeg）→ 傾いたままの直線 → 水平へ戻る円弧。
     * 直線の長さは高さから決める。登りと下りは同じ形なので、同じ大きさなら高さが釣り合う。
     */
    private static void hill(TrackBuilder b, double height, double pitchDeg, double arc, SurfaceType s) {
        double th = Math.toRadians(pitchDeg);
        double r = arc / th;
        double arcRise = r * (1 - Math.cos(th));
        double straight = (Math.abs(height) - 2 * arcRise) / Math.sin(th);
        if (straight < 0) throw new IllegalArgumentException("坂が短すぎる");
        double sgn = Math.signum(height);
        b.add(Pieces.pitch(b.pose(), arc, sgn * pitchDeg, W, s));
        b.add(Pieces.straight(b.pose(), straight, Math.toDegrees(b.pose().bank()), W, s));
        b.add(Pieces.pitch(b.pose(), arc, -sgn * pitchDeg, W, s));
    }

    private interface Leg { void apply(TrackBuilder b); }

    /** 標準の姿勢から作った時の変位: [前進, 右, 上]。 */
    private static double[] measure(Pose p, Leg leg) {
        TrackBuilder b = new TrackBuilder(p);
        leg.apply(b);
        Vec3 d = b.pose().pos().sub(p.pos());
        return new double[]{d.dot(p.t()), d.dot(p.right()), d.dot(p.ref())};
    }
}
