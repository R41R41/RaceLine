package io.github.r41r41.raceline.core;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.piece.Pieces;
import io.github.r41r41.raceline.core.piece.Pose;
import io.github.r41r41.raceline.core.piece.TrackBuilder;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;

/**
 * 試験用の「氷ボートで楽しく完走できる見本の道」の案。world 層の DemoTracks（触らない）と同じ作りで、路面と半径だけを氷の物理に合わせた。
 * <ul>
 *   <li>直線は氷（青氷は曲がりの前で止まれないので入れない）。曲がる所は半径 60・バンク 35° の氷の大きな曲がり。</li>
 *   <li>S 字は、曲がりの間に直線を挟んで、その直線の中でバンクを逆へひねる（曲がりの途中でバンクが反転すると外へ引かれて落ちる）。</li>
 *   <li>半径の小さい所（ループ・螺旋・壁・U ターン・坂）は吸着。氷から吸着へ入ると 1 tick に 4% ずつ 1.5 ブロック/tick へ落ち着く。</li>
 *   <li>帯の幅 10。</li>
 * </ul>
 */
public final class IceFriendlyDemo {
    private IceFriendlyDemo() {}

    private static final double W = 10;
    private static final double R_WALL = 16;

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
        b.add(Pieces.wallRun(b.pose(), R_WALL, 90, 45, 90, W, SurfaceType.MAGNET));
        leg2(b, y);
        b.add(Pieces.curve(b.pose(), r2, 180, 10, W, SurfaceType.MAGNET));
        return b.build(id, true);
    }

    /** 往路: 加速床の直線 → バンク付きのカーブ（S 字）→ 直線 → ループ → 直線（extra だけ長く）。向きは元に戻る。 */
    private static void leg1(TrackBuilder b, double extra) {
        b.add(Pieces.straight(b.pose(), 24, 0, W, SurfaceType.ICE));
        b.add(Pieces.curve(b.pose(), 60, 90, 35, W, SurfaceType.ICE));
        b.add(Pieces.straight(b.pose(), 30, -35, W, SurfaceType.ICE));
        b.add(Pieces.curve(b.pose(), 60, -90, 35, W, SurfaceType.ICE));
        b.add(Pieces.straight(b.pose(), 30, 0, W, SurfaceType.ICE));
        b.add(Pieces.straight(b.pose(), 14, 0, W, SurfaceType.ICE));
        b.add(Pieces.loop(b.pose(), 12, 10, W, SurfaceType.MAGNET));
        b.add(Pieces.straight(b.pose(), 10 + extra, 0, W, SurfaceType.ICE));
    }

    /** 復路: 直線 → 螺旋（登る）→ 同じ高さだけ下る坂 → 加速床 → ジャンプ台（山）→ 着地の坂 → 直線（extra だけ長く）。 */
    private static void leg2(TrackBuilder b, double extra) {
        b.add(Pieces.straight(b.pose(), 12, 0, W, SurfaceType.ICE));
        b.add(Pieces.helix(b.pose(), 14, 1, 12, 20, W, SurfaceType.MAGNET));
        hill(b, -12, 20, 7, SurfaceType.MAGNET);
        b.add(Pieces.straight(b.pose(), 10, 0, W, SurfaceType.ICE));
        hill(b, 6, 25, 6, SurfaceType.MAGNET);   // ジャンプ台（ここで速ければ飛ぶ）
        b.add(Pieces.straight(b.pose(), 6, 0, W, SurfaceType.ICE));
        hill(b, -6, 25, 6, SurfaceType.MAGNET);  // 着地の坂
        b.add(Pieces.straight(b.pose(), 8 + extra, 0, W, SurfaceType.ICE));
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
