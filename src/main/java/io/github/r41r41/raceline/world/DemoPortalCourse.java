package io.github.r41r41.raceline.world;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.Autopilot;
import io.github.r41r41.raceline.core.motion.Input;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.PortalCarry;
import io.github.r41r41.raceline.core.motion.TrackMotion;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.motion.Xform;
import io.github.r41r41.raceline.core.piece.Pieces;
import io.github.r41r41.raceline.core.piece.Pose;
import io.github.r41r41.raceline.core.piece.TrackBuilder;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;

import java.util.List;
import java.util.function.IntBinaryOperator;

/**
 * ポータルを 2 組使う見本のコース（Minecraft にもポータルMOD にも頼らない形の設計）。1 周は 2 本の道（A・B）を輪にしてつなぐ。
 *
 * <pre>
 *   A（スタートの直線）──[壁のポータル P1a]══P1b══▶ B（右カーブ → ジャンプ台）──飛ぶ──▼[床のポータル P2a]
 *   ▲                                                                                        ║
 *   └── 着地 ◀── A のスタートの上 ◀══════════════ [天井のポータル P2b] ◀═════════════════════╝
 * </pre>
 * <ul>
 *   <li>1 組目（壁）: A の終わり近くに立つ。道が板を貫いて走るので、道の上のまま抜ける（道の状態を写す）。B は出口の板の少し手前から始まる。</li>
 *   <li>2 組目（床 → 天井）: B のジャンプ台から飛んで、下の床の板に落ちる。出口の天井の板は A のスタート付近の上にあり、そこから A へ落ちて着地する（空中のまま抜ける）。</li>
 * </ul>
 * 板の位置は、1 組目だけ呼び出し側（ワールドに置いた板の実際の位置）から決まる。2 組目は、1 組目からの走りを同じ式で走らせて飛ぶ線を測り、そこへ置く。
 * 板の向き・大きさは次の通り: P1a は走る向きの反対（走ってくる側）が表、P1b は B の進む向きが表。P2a は床（上向き）、P2b は天井（下向き）で、
 * 板の「上」は飛ぶ向き（P2a）・A の進む向き（P2b）。
 */
public final class DemoPortalCourse {
    private DemoPortalCourse() {}

    /** 板 1 枚の設計。normal は表の向き（長さ 1）、up は板の上（長さ 1）、width / height は板のブロック数。 */
    public record PlateSpec(Vec3 center, Vec3 normal, Vec3 up, int width, int height) {
        public Xform.Plate plate() { return new Xform.Plate(center, normal, up); }
    }

    /** 設計の結果。a・b は接合（junction）の付く前の道。p2a・p2b は 2 組目の板の設計（置く場所）。 */
    public record Course(Track a, Track b, PlateSpec p2a, PlateSpec p2b, double aEntry) {}

    /** 道も、飛んで入る床の板も地面より上に出すのに、上げるブロックの数（ground が null なら 0）。 */
    public static int lift(Course c, IntBinaryOperator ground) {
        if (ground == null) return 0;
        double up = Math.max(DemoTracks.lift(c.a(), ground), DemoTracks.lift(c.b(), ground));
        PlateSpec p = c.p2a();
        Vec3 right = p.normal().cross(p.up());
        for (int i = -2; i <= 2; i++) {
            for (int j = -2; j <= 2; j++) {
                Vec3 q = p.center().add(right.scale(p.width() * i / 4.0)).add(p.up().scale(p.height() * j / 4.0));
                up = Math.max(up, ground.applyAsInt((int) Math.floor(q.x()), (int) Math.floor(q.z())) + 1 - q.y());
            }
        }
        return (int) Math.ceil(up);
    }

    public static final double ROAD_W = 10;
    /** A の始まりから 1 組目の板までの道のり。 */
    public static final double A_TO_PLATE = 96;
    /** 1 組目の板の先へ、道が続く長さ（板を抜ける間も道の上にいるため）。 */
    public static final double A_AFTER = 4;
    /** B が始まってから出口の板まで。 */
    public static final double B_BEFORE = 4;
    /** 床の板（飛んで落ちる所）をジャンプ台の終わりより下へ置く量。 */
    public static final double FALL = 8;
    /** 天井の板を A の道の上へ置く高さ。 */
    public static final double CEILING_HEIGHT = 8;
    /** 天井の板の真下に当たる A の s（ここからさらに少し前へ着地する）。 */
    public static final double CEILING_S = 3;
    /** A の加速床の始まり（スタートの並びとライン・着地を過ぎてから）。 */
    public static final double BOOST_FROM = 34;
    /** 設計に使う速さ（ブロック/tick）。 */
    public static final double DESIGN_SPEED = 1.0;
    /** 2 組目の板の大きさ（広めに。速さで飛ぶ距離が変わっても落ちるように）。 */
    public static final int P2_SIZE = 12;

    /**
     * @param p1a  A の終わり近くの壁の板（表は A を走ってくる側＝走る向きの反対）。板の下の縁 + 0.2 が道の高さ
     * @param p1b  B の始まり近くの壁の板（表は B の進む向き）
     */
    public static Course plan(String idA, String idB, PlateSpec p1a, PlateSpec p1b) {
        Vec3 f = new Vec3(-p1a.normal().x(), 0, -p1a.normal().z()).normalize();
        Vec3 nb = new Vec3(p1b.normal().x(), 0, p1b.normal().z()).normalize();
        double ya = p1a.center().y() - p1a.height() / 2.0 + 0.2;
        double yb = p1b.center().y() - p1b.height() / 2.0 + 0.2;

        // A: 氷（スタートの並びがある所は加速床にしない。止まっているボートが押されて動くため）→ 加速床 14 → 氷。板の位置が s = A_TO_PLATE
        Vec3 aStart = new Vec3(p1a.center().x(), ya, p1a.center().z()).sub(f.scale(A_TO_PLATE));
        TrackBuilder ba = new TrackBuilder(Pose.start(aStart, f, Vec3.Y));
        ba.add(Pieces.straight(ba.pose(), BOOST_FROM, 0, ROAD_W, SurfaceType.ICE));
        ba.add(Pieces.straight(ba.pose(), 14, 0, ROAD_W, SurfaceType.BOOST));
        ba.add(Pieces.straight(ba.pose(), A_TO_PLATE - BOOST_FROM - 14 + A_AFTER, 0, ROAD_W, SurfaceType.ICE));
        Track a = ba.build(idA, false);

        // B: 出口の板の手前から、まっすぐ → 右カーブ（B の進む向きの右 = 戻る向き）→ まっすぐ → ジャンプ台
        Vec3 bStart = new Vec3(p1b.center().x(), yb, p1b.center().z()).sub(nb.scale(B_BEFORE));
        TrackBuilder bb = new TrackBuilder(Pose.start(bStart, nb, Vec3.Y));
        bb.add(Pieces.straight(bb.pose(), B_BEFORE + 28, 0, ROAD_W, SurfaceType.ICE));
        bb.add(Pieces.curve(bb.pose(), 22, 90, 12, ROAD_W, SurfaceType.ICE));
        bb.add(Pieces.straight(bb.pose(), 24, 0, ROAD_W, SurfaceType.ICE));
        bb.add(Pieces.jumpRamp(bb.pose(), 14, 14, ROAD_W, SurfaceType.ICE));
        Track b = bb.build(idB, false);

        // 飛ぶ向き（B の終わりの向きを水平にしたもの）と、床の板を置く高さ
        Vec3 endT = b.frameAt(b.length()).t();
        Vec3 flight = new Vec3(endT.x(), 0, endT.z()).normalize();
        double plateY = b.positionAt(b.length()).y() - FALL;

        // 1 組目を通って B を走り、ジャンプ台から飛んで、板の高さへ来た所を測る
        Xform x1 = Xform.between(p1a.plate(), p1b.plate());
        VehicleProfile prof = VehicleProfile.ICE_BOAT;
        MotionState st = MotionState.onTrack(a, 6, 0, 0, 0, 0);
        st.progressBase = 0;
        Vec3 hit = null;
        for (int i = 0; i < 4000 && hit == null; i++) {
            TrackMotion.step(st, new Input(st.speed() < DESIGN_SPEED ? 1 : 0, Autopilot.steer(st, prof)), prof);
            if (st.track == a && st.onTrack && st.s >= A_TO_PLATE) st = PortalCarry.carry(st, x1, b, B_BEFORE);
            if (st.track == b && !st.onTrack && st.pos.y() <= plateY) hit = st.pos;
        }
        if (hit == null) throw new IllegalStateException("ジャンプ台から飛んだ先が見つからない");

        PlateSpec p2a = new PlateSpec(new Vec3(hit.x(), plateY, hit.z()), Vec3.Y, flight, P2_SIZE, P2_SIZE);
        Vec3 onA = a.positionAt(CEILING_S);
        PlateSpec p2b = new PlateSpec(new Vec3(onA.x(), onA.y() + CEILING_HEIGHT, onA.z()), Vec3.Y.neg(), f, P2_SIZE, P2_SIZE);
        return new Course(a, b, p2a, p2b, CEILING_S);
    }

    /** B の最初の直線の長さ（板の先）、カーブの半径、最後の直線（その先に 2 つ目の板）。ネザー側のコース用。 */
    public static final double N_STRAIGHT1 = 40, N_RADIUS = 36, N_STRAIGHT2 = 40;
    /** ネザーの道 B の終わりの板から、道の終わりまで。 */
    public static final double N_AFTER = 4;
    /** オーバーワールドの A の上で、ネザーから戻ってくる板の位置（スタートの並びより手前）。 */
    public static final double RETURN_S = 2;

    /**
     * オーバーワールド（A）とネザー（B）を行き来する輪。A の終わり近くの壁の板 P1a →（別ディメンション）→ B の始まりの壁の板 P1b。
     * B は右へ 90° 曲がって、終わり近くの壁の板 P2a → A のスタート近くの壁の板 P2b（A の s = RETURN_S）へ戻る。どれも道の上のまま抜ける。
     * p1a はオーバーワールドの板、p1b はネザーの板（表は B の進む向き。B の向きは p1b.normal() の水平）。
     * 返す Course の p2a はネザーの板、p2b はオーバーワールドの板の設計。
     */
    public static Course planNether(String idA, String idB, PlateSpec p1a, PlateSpec p1b) {
        Vec3 f = new Vec3(-p1a.normal().x(), 0, -p1a.normal().z()).normalize();
        Vec3 nb = new Vec3(p1b.normal().x(), 0, p1b.normal().z()).normalize();
        double ya = p1a.center().y() - p1a.height() / 2.0 + 0.2;
        double yb = p1b.center().y() - p1b.height() / 2.0 + 0.2;

        Vec3 aStart = new Vec3(p1a.center().x(), ya, p1a.center().z()).sub(f.scale(A_TO_PLATE));
        TrackBuilder ba = new TrackBuilder(Pose.start(aStart, f, Vec3.Y));
        ba.add(Pieces.straight(ba.pose(), BOOST_FROM, 0, ROAD_W, SurfaceType.ICE));
        ba.add(Pieces.straight(ba.pose(), 14, 0, ROAD_W, SurfaceType.BOOST));
        ba.add(Pieces.straight(ba.pose(), A_TO_PLATE - BOOST_FROM - 14 + A_AFTER, 0, ROAD_W, SurfaceType.ICE));
        Track a = ba.build(idA, false);

        Vec3 bStart = new Vec3(p1b.center().x(), yb, p1b.center().z()).sub(nb.scale(B_BEFORE));
        TrackBuilder bb = new TrackBuilder(Pose.start(bStart, nb, Vec3.Y));
        bb.add(Pieces.straight(bb.pose(), B_BEFORE + N_STRAIGHT1, 0, ROAD_W, SurfaceType.ICE));
        bb.add(Pieces.curve(bb.pose(), N_RADIUS, 90, 10, ROAD_W, SurfaceType.ICE));
        bb.add(Pieces.straight(bb.pose(), N_STRAIGHT2 + N_AFTER, 0, ROAD_W, SurfaceType.ICE));
        Track b = bb.build(idB, false);

        double plateS = b.length() - N_AFTER;
        Vec3 endT = b.frameAt(plateS).t();
        Vec3 dEnd = new Vec3(endT.x(), 0, endT.z()).normalize();
        Vec3 pb = b.positionAt(plateS);
        PlateSpec p2a = new PlateSpec(new Vec3(pb.x(), yb - 0.2 + p1b.height() / 2.0, pb.z()), dEnd.neg(), Vec3.Y, p1b.width(), p1b.height());
        Vec3 pa = a.positionAt(RETURN_S);
        PlateSpec p2b = new PlateSpec(new Vec3(pa.x(), ya - 0.2 + p1a.height() / 2.0, pa.z()), f, Vec3.Y, p1a.width(), p1a.height());
        return new Course(a, b, p2a, p2b, RETURN_S);
    }

    /** {@link #planNether} の道に、ディメンションをまたぐ接合を付ける。aDimension / bDimension は A / B のあるディメンション。 */
    public static List<Track> connectNether(Course c, String p1aId, String p2aId, String aDimension, String bDimension) {
        Track a = c.a(), b = c.b();
        double plateS = b.length() - N_AFTER;
        Track a2 = a.withJunctions(List.of(new Track.Junction(A_TO_PLATE, b.id(), B_BEFORE, true, p1aId, bDimension)));
        Track b2 = b.withJunctions(List.of(new Track.Junction(plateS, a.id(), RETURN_S, true, p2aId, aDimension)));
        return List.of(a2, b2);
    }

    /**
     * 板が置かれた後（板の実際の位置が決まった後）に、接合を付ける。
     * A の s = A_TO_PLATE の板（P1a）→ B の B_BEFORE、B の終わり（P2a）→ A の P2b の真下。
     * portalId は板の UUID の文字。
     */
    public static List<Track> connect(Course c, PlateSpec p2bActual, String p1aId, String p2aId, String aDimension, String bDimension) {
        Track a = c.a(), b = c.b();
        double s2 = a.project(p2bActual.center(), c.aEntry()).s();
        Track a2 = a.withJunctions(List.of(new Track.Junction(A_TO_PLATE, b.id(), B_BEFORE, true, p1aId, bDimension)));
        Track b2 = b.withJunctions(List.of(new Track.Junction(b.length(), a.id(), s2, true, p2aId, aDimension)));
        return List.of(a2, b2);
    }
}
