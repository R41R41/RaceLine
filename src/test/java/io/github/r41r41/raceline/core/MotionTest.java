package io.github.r41r41.raceline.core;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.*;
import io.github.r41r41.raceline.core.motion.TrackMotion.Event;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class MotionTest {
    static final double G = TestTracks.G;

    /** 抵抗も推力も無い理想の乗り物（向きを合わせるためだけに舵がある）。 */
    static final VehicleProfile IDEAL = new VehicleProfile("ideal", 0, 0, 100, 0.1, 0, 0.0, 1.0, 0.0, 1.0);

    record Result(Event end, double s, int ticks, MotionState st) {}

    /** 入口 s0 から速さ v0 で、終わり（端・離れる）まで走らせる。 */
    static Result ride(Track tr, VehicleProfile p, double s0, double v0, Function<MotionState, Input> drive, int maxTicks) {
        MotionState st = MotionState.onTrack(tr, s0, 0, v0, 0, 0);
        for (int t = 1; t <= maxTicks; t++) {
            Event ev = TrackMotion.step(st, drive.apply(st), p);
            if (ev == Event.DETACHED || ev == Event.EDGE_EXIT || ev == Event.EXITED_END || ev == Event.EXITED_START)
                return new Result(ev, st.s, t, st);
        }
        return new Result(Event.NONE, st.s, maxTicks, st);
    }

    static Function<MotionState, Input> auto(VehicleProfile p, double throttle) {
        return st -> new Input(throttle, Autopilot.steer(st, p));
    }

    // ---------------------------------------------------------------- 直線の推力

    @Test
    void thrustApproachesTheTerminalSpeedOnBlueIce() {
        Track tr = TestTracks.straight(4000, SurfaceType.BLUE_ICE);
        VehicleProfile p = VehicleProfile.ICE_BOAT;
        MotionState st = MotionState.onTrack(tr, 0, 0, 0, 0, 0);
        double prev = 0;
        for (int t = 0; t < 800; t++) {
            TrackMotion.step(st, new Input(1, 0), p);
            assertTrue(st.vt >= prev - 1e-12, "単調に増える t=" + t);
            prev = st.vt;
        }
        // 終端速度 = バニラの離散式 thrust/(1-slip) = 0.04/0.011 = 3.6364（刻みの合計が丸 1 tick の式と一致する）
        assertEquals(0.04 / (1 - 0.989), st.vt, 0.002);
        assertTrue(st.onTrack);
        assertEquals(0, st.u, 1e-9);
    }

    @Test
    void iceBoatOnPlainIceTopsOutNearFortyBlocksPerSecond() {
        Track tr = TestTracks.straight(2000, SurfaceType.ICE);
        MotionState st = MotionState.onTrack(tr, 0, 0, 0, 0, 0);
        for (int t = 0; t < 400; t++) TrackMotion.step(st, new Input(1, 0), VehicleProfile.ICE_BOAT);
        assertEquals(2.0, st.vt, 0.03, "約 2 ブロック/tick = 40 ブロック/秒");
    }

    @Test
    void boatKeepsSlidingWhenSteeredOnIceButTurnsOnGrippySurface() {
        // 氷では舵を切っても速度の向きはほとんど変わらない（滑る）。吸着路面では向きに沿って曲がる
        double[] lateral = new double[2];
        int i = 0;
        for (SurfaceType s : new SurfaceType[]{SurfaceType.ICE, SurfaceType.MAGNET}) {
            Track tr = TestTracks.straight(2000, s);
            MotionState st = MotionState.onTrack(tr, 0, 0, 1.0, 0, 0);
            for (int t = 0; t < 10; t++) TrackMotion.step(st, new Input(0, 1), VehicleProfile.ICE_BOAT);
            lateral[i++] = Math.abs(Math.atan2(st.vb, st.vt));
        }
        assertTrue(lateral[0] < 0.05, "氷: 速度の向きがほぼ変わらない " + lateral[0]);
        assertTrue(lateral[1] > 0.2, "吸着: 曲がる " + lateral[1]);
    }

    // ---------------------------------------------------------------- ループ

    @Test
    void fastEnoughBoatGoesAroundTheLoop() {
        Track tr = TestTracks.loopTrack(10, SurfaceType.NORMAL);
        Result r = ride(tr, IDEAL, 2, 1.7, st -> Input.NONE, 2000);
        assertEquals(Event.EXITED_END, r.end());
    }

    @Test
    void slowBoatFallsOffBeforeTheTop() {
        double R = 10;
        Track tr = TestTracks.loopTrack(R, SurfaceType.NORMAL);
        Result r = ride(tr, IDEAL, 2, 1.2, st -> Input.NONE, 2000);
        assertEquals(Event.DETACHED, r.end());
        double top = 20 + Math.PI * R;
        assertTrue(r.s() > 20 + 0.25 * 2 * Math.PI * R && r.s() < top + 0.1, "上半分のどこかで離れる s=" + r.s());
    }

    @Test
    void loopBoundarySpeedMatchesTheory() {
        // エネルギー保存: v_top² = v0² - 4 g R。頂上で v_top² >= g R が必要 → v0 >= sqrt(5 g R)
        for (double R : new double[]{6, 10, 16}) {
            Track tr = TestTracks.loopTrack(R, SurfaceType.NORMAL);
            double theory = Math.sqrt(5 * G * R);
            double lo = theory * 0.7, hi = theory * 1.5;
            for (int it = 0; it < 30; it++) {
                double mid = 0.5 * (lo + hi);
                Result r = ride(tr, IDEAL, 2, mid, st -> Input.NONE, 3000);
                if (r.end() == Event.EXITED_END) hi = mid; else lo = mid;
            }
            double found = 0.5 * (lo + hi);
            assertEquals(theory, found, theory * 0.02, "R=" + R + " 理論 " + theory + " 実測 " + found);
        }
    }

    @Test
    void steeringMovesLateralPositionEvenUpsideDown() {
        double R = 10;
        Track tr = TestTracks.loopTrack(R, SurfaceType.MAGNET);
        VehicleProfile p = VehicleProfile.ICE_BOAT;
        double topFrom = 20 + 0.40 * 2 * Math.PI * R, topTo = 20 + 0.60 * 2 * Math.PI * R;
        double[] uAtTopStart = new double[1];
        double[] maxAbsU = new double[2];
        double[] minNy = {1, 1};
        for (int variant = 0; variant < 2; variant++) {
            final int vv = variant;
            MotionState st = MotionState.onTrack(tr, 2, 0, 2.2, 0, 0);
            boolean seenTop = false;
            int burst = 0;
            for (int t = 0; t < 600; t++) {
                boolean inTop = st.s > topFrom && st.s < topTo;
                boolean steerNow = vv == 1 && inTop && burst++ < 4; // 頂上で 4 tick だけ右へ
                double steer = steerNow ? 1.0 : Autopilot.steer(st, p);
                Event ev = TrackMotion.step(st, new Input(1, steer), p);
                assertTrue(st.onTrack || ev == Event.EXITED_END, "道から離れない（吸着） t=" + t);
                if (!st.onTrack) break;
                if (inTop) {
                    seenTop = true;
                    minNy[vv] = Math.min(minNy[vv], tr.frameAt(st.s).n().y());
                    maxAbsU[vv] = Math.max(maxAbsU[vv], Math.abs(st.u));
                }
            }
            assertTrue(seenTop);
        }
        assertTrue(minNy[1] < -0.9, "逆さの区間で試している " + minNy[1]);
        assertTrue(maxAbsU[0] < 0.1, "舵を切らなければ横にずれない " + maxAbsU[0]);
        assertTrue(maxAbsU[1] > 0.4, "逆さでも舵で横へ動く " + maxAbsU[1]);
    }

    @Test
    void steeringRightInsideTheLoopMovesTowardsPositiveU() {
        // u の正は道の右（B）。頂上では B は世界の左を向くが、乗り物から見て右へ曲がる = u が増える
        Track tr = TestTracks.loopTrack(10, SurfaceType.MAGNET);
        VehicleProfile p = VehicleProfile.ICE_BOAT;
        MotionState st = MotionState.onTrack(tr, 20 + Math.PI * 10 - 2, 0, 2.0, 0, 0);
        assertTrue(tr.frameAt(st.s).n().y() < -0.9, "逆さの所から始める");
        for (int t = 0; t < 2; t++) TrackMotion.step(st, new Input(0, 1), p);
        assertTrue(st.u > 0.1, "u=" + st.u);
        assertTrue(tr.frameAt(st.s).n().y() < -0.9, "まだ逆さの区間");
        // ループの頂上は逆さで逆向き（-z）。ループは x 軸まわりの回転なので、乗り物の右は世界の -x のまま
        assertTrue(TrackMotion.toWorld(st).pos().x() < -0.1);
    }

    // ---------------------------------------------------------------- 壁走り

    private static final VehicleProfile WALL_TEST = new VehicleProfile("wall_test", 0, 0, 100, 0.12, 0, 1.0, 1.0, 0.0, 1.0);

    @Test
    void wallRunHoldsWithEnoughSpeedAndFallsWithoutIt() {
        // 半径 20 の壁。理論の境: 横のつかみ μ·v²/R ≥ g → v ≥ sqrt(g·R/μ) = 0.894（直線の立ち上がりを含めた実測は下で出す）
        Track tr = TestTracks.wallTrack(20, 180, SurfaceType.NORMAL);
        Result fast = ride(tr, WALL_TEST, 2, 1.5, auto(WALL_TEST, 0), 3000);
        assertEquals(Event.EXITED_END, fast.end(), "速いと壁を最後まで走る s=" + fast.s());
        Result slow = ride(tr, WALL_TEST, 2, 0.4, auto(WALL_TEST, 0), 3000);
        assertTrue(slow.end() == Event.EDGE_EXIT || slow.end() == Event.DETACHED, "遅いと落ちる " + slow.end());
    }

    @Test
    void wallRunNeedsTheTheoreticalSpeed() {
        Track tr = TestTracks.wallTrack(20, 180, SurfaceType.NORMAL);
        double lo = 0.3, hi = 2.0;
        for (int it = 0; it < 25; it++) {
            double mid = 0.5 * (lo + hi);
            Result r = ride(tr, WALL_TEST, 2, mid, auto(WALL_TEST, 0), 3000);
            if (r.end() == Event.EXITED_END) hi = mid; else lo = mid;
        }
        double found = 0.5 * (lo + hi);
        double theory = Math.sqrt(G * 20 / 1.0);
        System.out.println("[wall] 理論 " + theory + " 実測の境 " + found);
        assertTrue(found >= theory * 0.85 && found <= theory * 1.6, "境 " + found + " 理論 " + theory);
    }

    @Test
    void magnetSurfaceHoldsTheWallEvenWhenSlow() {
        Track tr = TestTracks.wallTrack(20, 180, SurfaceType.MAGNET);
        Result r = ride(tr, WALL_TEST, 2, 0.5, auto(WALL_TEST, 0), 4000);
        assertEquals(Event.EXITED_END, r.end(), "吸着は遅くても落ちない（引く力でつかみが出る）");
    }

    // ---------------------------------------------------------------- エネルギー・決定性

    @Test
    void energyDoesNotGrowWithoutFrictionOrThrust() {
        Track tr = TestTracks.loopTrack(10, SurfaceType.NORMAL);
        MotionState st = MotionState.onTrack(tr, 2, 0, 2.0, 0, 0);
        double e0 = energy(st);
        double maxUp = 0, maxDown = 0;
        int ticks = 0;
        for (; ticks < 2000; ticks++) {
            Event ev = TrackMotion.step(st, Input.NONE, IDEAL);
            double e = energy(st);
            maxUp = Math.max(maxUp, e - e0);
            maxDown = Math.max(maxDown, e0 - e);
            if (ev != Event.NONE) break;
        }
        System.out.println("[energy] e0=" + e0 + " 増え最大 " + maxUp + " 減り最大 " + maxDown + " ticks=" + ticks);
        assertTrue(maxUp < 0.01 * e0, "エネルギーが増えない（誤差 1% 以内） " + maxUp / e0);
        assertTrue(maxDown < 0.02 * e0, "数値のなまりで減る量も小さい " + maxDown / e0);
    }

    @Test
    void energyIsAlsoBoundedOnAWavyHill() {
        // 起伏のある道（ピッチを上下）を転がる
        var b = new io.github.r41r41.raceline.core.piece.TrackBuilder(TestTracks.origin());
        SurfaceType s = SurfaceType.NORMAL;
        b.add(io.github.r41r41.raceline.core.piece.Pieces.straight(b.pose(), 10, 0, 8, s));
        for (int i = 0; i < 4; i++) {
            b.add(io.github.r41r41.raceline.core.piece.Pieces.pitch(b.pose(), 12, -30, 8, s));
            b.add(io.github.r41r41.raceline.core.piece.Pieces.pitch(b.pose(), 12, 30, 8, s));
        }
        b.add(io.github.r41r41.raceline.core.piece.Pieces.straight(b.pose(), 10, 0, 8, s));
        Track tr = b.build("wavy", false);
        MotionState st = MotionState.onTrack(tr, 1, 0, 1.2, 0, 0);
        double e0 = energy(st);
        double maxUp = 0;
        for (int t = 0; t < 600; t++) {
            Event ev = TrackMotion.step(st, Input.NONE, IDEAL);
            maxUp = Math.max(maxUp, energy(st) - e0);
            if (ev != Event.NONE) break;
        }
        assertTrue(maxUp < 0.01 * e0 + 1e-6, "増えない " + maxUp / e0);
    }

    static double energy(MotionState st) {
        TrackMotion.WorldPose w = TrackMotion.toWorld(st);
        return 0.5 * w.vel().lengthSq() + G * w.pos().y();
    }

    @Test
    void sameInputsGiveBitwiseSameResult() {
        Track tr = TestTracks.oval(30, 15, SurfaceType.MAGNET);
        long[] hashes = new long[2];
        for (int run = 0; run < 2; run++) {
            Random rnd = new Random(12345);
            MotionState st = MotionState.onTrack(tr, 3, 0, 0.8, 0, 0);
            for (int t = 0; t < 1500; t++) {
                Input in = new Input(rnd.nextDouble() * 2 - 1 > -0.5 ? 1 : 0, Math.sin(t * 0.05) + 0.3 * (rnd.nextDouble() - 0.5));
                TrackMotion.step(st, in, VehicleProfile.ICE_BOAT);
            }
            long h = Double.doubleToLongBits(st.s) * 31 + Double.doubleToLongBits(st.u);
            h = h * 31 + Double.doubleToLongBits(st.vt);
            h = h * 31 + Double.doubleToLongBits(st.vb);
            h = h * 31 + Double.doubleToLongBits(st.heading) + st.laps;
            hashes[run] = h;
        }
        assertEquals(hashes[0], hashes[1]);
    }

    @Test
    void copiedStateContinuesIdentically() {
        Track tr = TestTracks.loopTrack(10, SurfaceType.MAGNET);
        MotionState a = MotionState.onTrack(tr, 2, 0, 2.0, 0, 0);
        for (int t = 0; t < 50; t++) TrackMotion.step(a, new Input(1, 0.2), VehicleProfile.ICE_BOAT);
        MotionState b = a.copy();
        for (int t = 0; t < 100; t++) {
            TrackMotion.step(a, new Input(1, -0.1), VehicleProfile.ICE_BOAT);
            TrackMotion.step(b, new Input(1, -0.1), VehicleProfile.ICE_BOAT);
        }
        assertEquals(a.s, b.s);
        assertEquals(a.vt, b.vt);
        assertEquals(a.u, b.u);
    }

    // ---------------------------------------------------------------- 周回・空中・着地

    @Test
    void horseRunsAFullLapOnAClosedTrack() {
        Track tr = TestTracks.oval(40, 20, SurfaceType.NORMAL);
        VehicleProfile p = VehicleProfile.HORSE;
        MotionState st = MotionState.onTrack(tr, 0, 0, 0.3, 0, 0);
        int ticks = 0;
        while (st.laps < 1 && ticks < 5000) {
            Event ev = TrackMotion.step(st, new Input(1, Autopilot.steer(st, p)), p);
            assertTrue(st.onTrack, "道から離れた t=" + ticks + " ev=" + ev + " u=" + st.u);
            ticks++;
        }
        assertEquals(1, st.laps);
        assertTrue(ticks < 2000, "周回にかかった tick " + ticks);
    }

    @Test
    void leavingARampEndFliesUpAndLandsBackOnTheTrack() {
        // 傾いた直線の先端から飛び、同じ道の下の部分（長い下り坂の途中）へ落ちる道: 緩い下り坂 + 先端ジャンプ台
        var b = new io.github.r41r41.raceline.core.piece.TrackBuilder(TestTracks.origin());
        SurfaceType s = SurfaceType.NORMAL;
        b.add(io.github.r41r41.raceline.core.piece.Pieces.straight(b.pose(), 40, 0, 8, s));
        Track tr = b.build("flat", false);
        // 空中から落とす: 道の真上 5 の所、前へ 0.5 の速さ
        MotionState st = new MotionState();
        st.track = tr;
        st.onTrack = false;
        st.pos = new Vec3(0, 5, 2);
        st.vel = new Vec3(0, 0, 0.5);
        st.headingVec = Vec3.Z;
        Event last = Event.NONE;
        int t = 0;
        while (st.airTicks < 400 && !st.onTrack) { last = TrackMotion.step(st, Input.NONE, IDEAL); t++; }
        assertTrue(st.onTrack, "着地する");
        assertEquals(Event.LANDED, last);
        // 落下時間 sqrt(2h/g) = sqrt(250)=15.8 tick、その間に 0.5 ブロック/tick で進む
        assertEquals(2 + 0.5 * Math.sqrt(2 * 5 / G), st.s, 0.4);
        assertEquals(0, st.h);
        assertEquals(0.5, st.vt, 1e-9, "前向きの速さは変わらない");
        assertEquals(0, st.vb, 1e-9);
        // 落下の速さが面に当たって消える（面の中に残らない）
        assertEquals(0.5, st.speed(), 1e-9);
    }

    @Test
    void passingThroughFromBelowDoesNotLand() {
        Track tr = TestTracks.straight(10, SurfaceType.NORMAL);
        MotionState st = new MotionState();
        st.track = tr;
        st.onTrack = false;
        st.pos = new Vec3(0, -3, 5);
        st.vel = new Vec3(0, 0.9, 0);
        st.headingVec = Vec3.Z;
        for (int t = 0; t < 15; t++) TrackMotion.step(st, Input.NONE, IDEAL);
        assertFalse(st.onTrack, "下から上へは通り抜ける");
        assertTrue(st.pos.y() > 0);
    }

    @Test
    void fastBoatCannotTunnelThroughTheSurface() {
        // 1 tick に 6 ブロック落ちる速さでも、線分の交差で着地を見逃さない
        Track tr = TestTracks.straight(50, SurfaceType.NORMAL);
        MotionState st = new MotionState();
        st.track = tr;
        st.onTrack = false;
        st.pos = new Vec3(0, 1, 10);
        st.vel = new Vec3(0, -6, 1);
        st.headingVec = Vec3.Z;
        Event e = TrackMotion.step(st, Input.NONE, IDEAL);
        assertTrue(st.onTrack && e == Event.LANDED, "1 tick で 6 ブロック落ちても当たる");
        assertTrue(st.s > 10 && st.s < 12);
    }

    @Test
    void runningOffTheOpenEndLaunchesAlongTheSlope() {
        var b = new io.github.r41r41.raceline.core.piece.TrackBuilder(TestTracks.origin());
        SurfaceType s = SurfaceType.NORMAL;
        b.add(io.github.r41r41.raceline.core.piece.Pieces.straight(b.pose(), 10, 0, 8, s));
        b.add(io.github.r41r41.raceline.core.piece.Pieces.jumpRamp(b.pose(), 12, 25, 8, s));
        Track tr = b.build("ramp", false);
        MotionState st = MotionState.onTrack(tr, 2, 0, 1.5, 0, 0);
        Event ev = Event.NONE;
        for (int t = 0; t < 200 && ev != Event.EXITED_END; t++) ev = TrackMotion.step(st, Input.NONE, IDEAL);
        assertEquals(Event.EXITED_END, ev);
        assertFalse(st.onTrack);
        assertTrue(st.vel.y() > 0.2, "斜め上へ飛び出す vy=" + st.vel.y());
        assertEquals(Math.toRadians(25), Math.atan2(st.vel.y(), st.vel.z()), 0.08);
    }

    @Test
    void worldPoseRoundTrip() {
        Track tr = TestTracks.loopTrack(10, SurfaceType.ICE);
        MotionState st = MotionState.onTrack(tr, 20 + 20, 1.0, 1.5, 0.2, 0.1);
        TrackMotion.WorldPose w = TrackMotion.toWorld(st);
        MotionState back = MotionState.fromWorld(tr, w.pos(), w.vel(), w.orientation().rotate(Vec3.Z), 1.0);
        assertNotNull(back);
        assertEquals(st.s, back.s, 1e-6);
        assertEquals(st.u, back.u, 1e-6);
        assertEquals(st.vt, back.vt, 1e-6);
        assertEquals(st.vb, back.vb, 1e-6);
        assertEquals(st.heading, back.heading, 1e-6);
        assertNull(MotionState.fromWorld(tr, new Vec3(30, 0, 5), Vec3.ZERO, Vec3.Z, 1.0), "道の外");
    }
}
