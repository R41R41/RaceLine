package io.github.r41r41.raceline.core;

import io.github.r41r41.raceline.core.motion.*;
import io.github.r41r41.raceline.core.piece.Pieces;
import io.github.r41r41.raceline.core.piece.TrackBuilder;
import io.github.r41r41.raceline.core.track.Rails;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** バニラのボートの式（AbstractBoat の floatBoat → controlBoat）を丸ごと写した参照と、core の動きを突き合わせる。 */
class VanillaFeelTest {

    /** バニラの 1 tick（離散）。向きはラジアンで持つ（バニラは度）。 */
    static final class Ref {
        double x, z, vx, vz, yaw, d; // yaw はラジアン、d はラジアン/tick
        final double f;
        Ref(double friction) { f = friction; }

        void tick(double steer, double throttle) {
            vx *= f; vz *= f; d *= f;                       // floatBoat
            d += steer * Math.toRadians(1.0);               // controlBoat
            double a = 0;
            if (steer != 0 && throttle == 0) a += 0.005;
            yaw += d;
            if (throttle > 0) a += 0.04 * throttle;
            if (throttle < 0) a += 0.005 * throttle;
            vx += -Math.sin(yaw) * a;
            vz += Math.cos(yaw) * a;
            x += vx; z += vz;                               // move
        }
        double speed() { return Math.hypot(vx, vz); }
    }

    static Track wide(SurfaceType s) {
        return new TrackBuilder(TestTracks.origin()).add(Pieces.straight(TestTracks.origin(), 6000, 0, 4000, s)).build("wide", false);
    }

    /** 参照とそろえた入力で ours を進め、(速度・向きの差の最大, 位置の差の最大) を返す。 */
    static double[] compare(SurfaceType sf, int ticks, java.util.function.IntFunction<double[]> script) {
        Track tr = wide(sf);
        MotionState st = MotionState.onTrack(tr, 100, 0, 0, 0, 0);
        Ref r = new Ref(sf.slip);
        r.z = 100;
        double worstV = 0, worstPos = 0;
        for (int t = 0; t < ticks; t++) {
            double[] in = script.apply(t);
            r.tick(in[0], in[1]);
            TrackMotion.step(st, new Input(in[1], in[0]), VehicleProfile.ICE_BOAT);
            double ve = Math.hypot(r.vx - (-st.vb), r.vz - st.vt);
            double ye = Math.abs(Math.IEEEremainder(r.yaw - st.heading, 2 * Math.PI));
            worstV = Math.max(worstV, Math.max(ve, ye));
            worstPos = Math.max(worstPos, Math.hypot((-r.x) - st.u, r.z - st.s));
        }
        return new double[]{worstV, worstPos};
    }

    static double[] mixedScript(int t) {
        double steer = t < 150 ? 0 : (t < 190 ? 1 : (t < 230 ? -1 : (t < 300 ? ((t / 7) % 2 == 0 ? 1 : -1) : 0.0)));
        return new double[]{steer, t < 400 ? 1 : 0};
    }

    @Test
    void velocityAndHeadingMatchTheVanillaFormulaExactly() {
        for (SurfaceType sf : new SurfaceType[]{SurfaceType.ICE, SurfaceType.BLUE_ICE}) {
            double[] w = compare(sf, 600, VanillaFeelTest::mixedScript);
            System.out.printf("[vanilla-match %s] 速度・向きの差の最大 %.2e 位置の差の最大 %.3f（刻みの先頭で動かす分の約 0.6 tick の遅れ）%n", sf, w[0], w[1]);
            assertTrue(w[0] < 1e-9, sf + " 速度・向き " + w[0]);
            assertTrue(w[1] < 2.5, sf + " 位置 " + w[1]);
        }
    }

    @Test
    void terminalSpeedOnIceAndBlueIceMatchesVanilla() {
        for (SurfaceType sf : new SurfaceType[]{SurfaceType.ICE, SurfaceType.BLUE_ICE}) {
            Track tr = wide(sf);
            MotionState st = MotionState.onTrack(tr, 100, 0, 0, 0, 0);
            double sPrev = 0;
            for (int t = 0; t < 1500; t++) {
                if (t == 1499) sPrev = st.s;
                TrackMotion.step(st, new Input(1, 0), VehicleProfile.ICE_BOAT);
            }
            double vanilla = 0.04 / (1 - sf.slip);
            double perTick = st.s - sPrev;
            System.out.printf("[terminal %s] 終端速度 バニラ %.4f ours 速度 %.4f 1 tick の進み %.4f%n", sf, vanilla, st.vt, perTick);
            assertEquals(vanilla, st.vt, vanilla * 0.001);
            assertEquals(vanilla, perTick, vanilla * 0.006);
        }
    }

    /** ω（ラジアン/tick）で定常に回る円の、速さと半径（バニラの式の解析解: |V| = 0.04/|e^{iω}-f|、R = |V|/ω）。 */
    static double[] steadyCircle(double f, double omega) {
        double v = 0.04 / Math.sqrt(1 + f * f - 2 * f * Math.cos(omega));
        return new double[]{v, v / omega};
    }

    @Test
    void fullSteerCircleAndCorneringTable() {
        for (SurfaceType sf : new SurfaceType[]{SurfaceType.ICE, SurfaceType.BLUE_ICE}) {
            double f = sf.slip;
            // 舵を押しっぱなし（満舵・全開）: ω は 1°/(1-f) へ向かい、ほぼその場で回る
            Ref r = new Ref(f);
            Track tr = wide(sf);
            MotionState st = MotionState.onTrack(tr, 2000, 0, 0, 0, 0);
            r.z = 2000;
            double minX = 1e9, maxX = -1e9, minZ = 1e9, maxZ = -1e9;
            for (int t = 0; t < 1200; t++) {
                r.tick(1, 1);
                TrackMotion.step(st, new Input(1, 1), VehicleProfile.ICE_BOAT);
                if (t >= 1000) {
                    minX = Math.min(minX, st.u); maxX = Math.max(maxX, st.u);
                    minZ = Math.min(minZ, st.s); maxZ = Math.max(maxZ, st.s);
                }
            }
            double diam = Math.max(maxX - minX, maxZ - minZ);
            double omega = Math.toRadians(1) / (1 - f);
            double[] sc = steadyCircle(f, omega);
            System.out.printf("[full-steer %s] 定常の ω=%.1f°/tick 速さ 解析 %.4f ours %.4f（参照 %.4f）円の直径 ours %.3f 解析の半径 %.3f%n",
                    sf, Math.toDegrees(omega), sc[0], st.speed(), r.speed(), diam, sc[1]);
            assertEquals(sc[0], st.speed(), sc[0] * 0.02);
            assertEquals(r.speed(), st.speed(), 1e-6);
        }
        // 半径 R で保てる最大の速さ（舵をパルスして ω を作る定常円。推力は全開）
        System.out.println("[cornering] バニラの氷ボートが半径 R の円を定常に回れる速さ（ブロック/tick）と、その時の向き-速度のずれ");
        for (double f : new double[]{0.98, 0.989}) {
            StringBuilder sb = new StringBuilder("  slip " + f + ": ");
            for (double R : new double[]{5, 10, 20, 30, 50, 100}) {
                double lo = 1e-4, hi = 1.0; // ω の範囲
                // v(ω)/ω = R を二分法で解く（左辺は ω に対し単調減少）
                for (int it = 0; it < 80; it++) {
                    double mid = 0.5 * (lo + hi);
                    if (steadyCircle(f, mid)[1] > R) lo = mid; else hi = mid;
                }
                sb.append(String.format("R=%.0f→v=%.3f ", R, steadyCircle(f, 0.5 * (lo + hi))[0]));
            }
            System.out.println(sb);
        }
    }

    // ---------------------------------------------------------------- 舗装・氷の曲がり・馬と徒歩・加速床

    static final VehicleProfile BOAT = VehicleProfile.ICE_BOAT;

    /** 舗装（NORMAL）で入口の速さ v を保って周回できるか（速さが v を下回ったらアクセル）。 */
    static boolean paveLap(double radius, double v) {
        Track tr = TestTracks.oval(40, radius, SurfaceType.NORMAL);
        MotionState st = MotionState.onTrack(tr, 5, 0, v, 0, 0);
        for (int t = 0; t < 4000; t++) {
            TrackMotion.step(st, new Input(st.speed() < v ? 1 : 0, Autopilot.steer(st, BOAT)), BOAT);
            if (!st.onTrack) return false;
            if (st.laps >= 1) return true;
        }
        return false;
    }

    @Test
    void pavementTurnsTightAndNeverStops() {
        // 半径 10 は速さ 1.0（20 ブロック/秒）で曲がり切れる。半径 6 は 0.5 で、半径 15 は最高速 1.5 でも曲がれる
        assertTrue(paveLap(10, 1.0), "半径 10 / 速さ 1.0");
        assertTrue(paveLap(10, 1.1), "半径 10 / 速さ 1.1");
        assertTrue(paveLap(6, 0.5), "半径 6 / 速さ 0.5");
        assertTrue(paveLap(15, 1.5), "半径 15 / 最高速");
        assertFalse(paveLap(6, 1.2), "半径 6 を 1.2 では曲がれない（横のつかみの限り）");

        // 舗装は止まらない: 1 tick に 4% しか減らず、全開で 1.45 以上まで加速する
        Track tr = TestTracks.straight(4000, SurfaceType.NORMAL);
        MotionState st = MotionState.onTrack(tr, 0, 0, 0, 0, 0);
        int to90 = -1;
        for (int t = 1; t <= 300; t++) {
            TrackMotion.step(st, new Input(1, 0), BOAT);
            if (to90 < 0 && st.vt >= 0.9 * 1.5) to90 = t;
        }
        System.out.printf("[pavement] 全開の終端 %.3f ブロック/tick（%.1f ブロック/秒）、最高速の 9 割まで %d tick（%.1f 秒）%n", st.vt, st.vt * 20, to90, to90 / 20.0);
        assertEquals(1.5, st.vt, 0.005);
        assertTrue(to90 > 0 && to90 < 80);
        st = MotionState.onTrack(tr, 0, 0, 1.5, 0, 0);
        TrackMotion.step(st, Input.NONE, BOAT);
        assertEquals(0.96 * 1.5, st.vt, 0.002, "アクセルを離しても 1 tick に 4% しか減らない");
        for (int t = 0; t < 19; t++) TrackMotion.step(st, Input.NONE, BOAT);
        assertTrue(st.vt > 0.6, "20 tick 離しても止まらない " + st.vt);
    }

    /** 氷のバンク付きカーブ（直線 60 → 90° → 直線 40）を、入口の速さ v を保つアクセルで曲がり切れるか。 */
    static boolean iceBank(SurfaceType sf, double radius, double bankDeg, double v) {
        TrackBuilder b = new TrackBuilder(TestTracks.origin());
        b.add(Pieces.straight(b.pose(), 60, 0, 8, sf));
        b.add(Pieces.curve(b.pose(), radius, 90, bankDeg, 8, sf));
        b.add(Pieces.straight(b.pose(), 40, 0, 8, sf));
        Track tr = b.build("c", false).withRails(Rails.NONE);
        double hold = Math.min(1, v * (1 - sf.slip) / BOAT.slideThrust());
        Validator.Report r = Validator.run(tr, BOAT, v, 1, hold, 99, 3000);
        return r.completed() && r.issues().isEmpty();
    }

    @Test
    void iceBoatTakesBankedCurvesOnlyAsFastAsThrustAndBankAllow() {
        System.out.println("[ice-bank] 氷のボートが帯の幅 8 のカーブ（90°）を曲がり切れる最大の入口速さ（0.1 刻み、ブロック/tick）。アクセルは入口の速さを保つ分（曲がりで足りなければ全開）");
        double[] banks = {0, 15, 25, 35, 45};
        for (double R : new double[]{20, 30, 50, 80, 120}) {
            StringBuilder sb = new StringBuilder("  R=" + (int) R + ": ");
            for (double bank : banks) {
                double best = 0;
                for (double v = 0.3; v <= 3.4; v += 0.1) if (iceBank(SurfaceType.ICE, R, bank, v)) best = v;
                sb.append(String.format("バンク%.0f°=%.1f ", bank, best));
            }
            System.out.println(sb);
        }
        // 曲がれる
        assertTrue(iceBank(SurfaceType.ICE, 30, 25, 1.0), "R30 バンク25° 速さ1.0（見本の道 t1 の最初の S 字と同じ形）");
        assertTrue(iceBank(SurfaceType.ICE, 50, 0, 1.2), "R50 平ら 速さ1.2");
        assertTrue(iceBank(SurfaceType.ICE, 50, 35, 1.8), "R50 バンク35° 速さ1.8");
        assertTrue(iceBank(SurfaceType.ICE, 80, 25, 2.0), "R80 バンク25° 速さ2.0（氷の終端）");
        // 曲がれない（バニラの推力 0.04 とバンクの重力の分だけでは足りない）: v²/R が 0.04 + g·sin(バンク) を大きく越える
        assertFalse(iceBank(SurfaceType.ICE, 30, 0, 1.6), "R30 平らは速さ1.6 では曲がれない");
        assertFalse(iceBank(SurfaceType.ICE, 20, 25, 1.6), "R20 は速さ1.6 では曲がれない");
        assertFalse(iceBank(SurfaceType.BLUE_ICE, 30, 25, 2.0), "青氷 R30 は速さ2.0 では曲がれない");
    }

    @Test
    void horseAndWalkerMatchVanillaGroundSpeedAndSlideOnIce() {
        // 馬（速さ属性 0.225）・徒歩（走り 0.13）の舗装側の終端速度 = 属性 × 0.98 / (1 - 0.6×0.91)
        for (Object[] c : new Object[][]{{VehicleProfile.HORSE, 0.225}, {VehicleProfile.WALKING, 0.13}}) {
            VehicleProfile p = (VehicleProfile) c[0];
            double attr = (Double) c[1];
            Track tr = TestTracks.straight(4000, SurfaceType.NORMAL);
            MotionState st = MotionState.onTrack(tr, 0, 0, 0, 0, 0);
            for (int t = 0; t < 300; t++) TrackMotion.step(st, new Input(1, 0), p);
            double vanilla = attr * 0.98 / (1 - 0.6 * 0.91);
            System.out.printf("[living %s] 終端 バニラ %.4f ours %.4f（%.1f ブロック/秒）%n", p.name(), vanilla, st.vt, st.vt * 20);
            assertEquals(vanilla, st.vt, vanilla * 0.01);
            // 氷の上は同じ式を slip 0.98 で解く（加速 = 属性×0.98×0.216/slip³、残る割合 = slip×0.91）。加速はゆっくり
            Track ice = TestTracks.straight(4000, SurfaceType.ICE);
            MotionState si = MotionState.onTrack(ice, 0, 0, 0, 0, 0);
            TrackMotion.step(si, new Input(1, 0), p);
            double a = attr * 0.98 * 0.216 / Math.pow(0.98, 3);
            assertEquals(a, si.vt, a * 0.001, "氷の上の 1 tick 目の加速");
            for (int t = 0; t < 300; t++) TrackMotion.step(si, new Input(1, 0), p);
            double vIce = a / (1 - 0.98 * 0.91);
            assertEquals(vIce, si.vt, vIce * 0.01);
        }
    }

    @Test
    void boostPadAddsThrustOnPavementFeel() {
        // 加速床は舗装の手触り（最高速 1.5 を越えて加速できる）。氷から入る速さは舗装の抵抗で落ち着く
        Track tr = new TrackBuilder(TestTracks.origin()).add(Pieces.straight(TestTracks.origin(), 400, 0, 8, SurfaceType.BOOST)).build("b", false).withRails(Rails.NONE);
        MotionState st = MotionState.onTrack(tr, 0, 0, 1.0, 0, 0);
        for (int t = 0; t < 120; t++) TrackMotion.step(st, new Input(1, 0), BOAT);
        assertTrue(st.vt > 1.8, "加速床で 1.5 を越える " + st.vt);
        // 舗装側の曲がり方（グリップ）: 加速床でも速度は向きに沿って曲がる
        MotionState sc = MotionState.onTrack(tr, 0, 0, 1.0, 0, 0);
        for (int t = 0; t < 10; t++) TrackMotion.step(sc, new Input(1, 1), BOAT);
        assertTrue(Math.abs(Math.atan2(sc.vb, sc.vt)) > 0.3, "加速床でも曲がる");
    }

    @Test
    void iceFriendlyDemoCourseCompletesALapOnIceBoat() {
        Track tr = IceFriendlyDemo.build("friendly", io.github.r41r41.raceline.core.math.Vec3.ZERO, io.github.r41r41.raceline.core.math.Vec3.Z);
        for (double v : new double[]{0.5, 1.0, 1.5}) {
            Validator.Report r = Validator.run(tr, BOAT, v, 0, 1.0, 99, 6000);
            System.out.printf("[friendly-demo] 入口 %.1f 全開: 完走=%s %d tick（%.1f 秒）%n", v, r.completed(), r.ticks(), r.ticks() / 20.0);
            assertTrue(r.completed(), "入口 " + v + " " + r);
            assertTrue(r.issues().isEmpty(), r.issues().toString());
        }
    }
}
