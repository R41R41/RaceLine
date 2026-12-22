package io.github.r41r41.raceline.core;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.*;
import io.github.r41r41.raceline.core.piece.Pieces;
import io.github.r41r41.raceline.core.piece.TrackBuilder;
import io.github.r41r41.raceline.core.track.Rails;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 帯の縁の壁（Rails）。 */
class WallTest {
    static final VehicleProfile BOAT = VehicleProfile.ICE_BOAT;

    static Track curve(SurfaceType sf, double radius, double angle, double bank, double width, Rails rails) {
        TrackBuilder b = new TrackBuilder(TestTracks.origin());
        b.add(Pieces.straight(b.pose(), 80, 0, width, sf));
        b.add(Pieces.curve(b.pose(), radius, angle, bank, width, sf));
        b.add(Pieces.straight(b.pose(), 60, 0, width, sf));
        return b.build("wc", false).withRails(rails);
    }

    record Run(boolean completed, double exitSpeed, double minSpeed, double wallTicks, TrackMotion.Event end) {}

    /** 全開・舵は操縦のまま。入口の速さ v0。 */
    static Run drive(Track tr, double v0, boolean steer) {
        MotionState st = MotionState.onTrack(tr, 1, 0, v0, 0, 0);
        double min = 1e9, wall = 0;
        for (int t = 0; t < 3000; t++) {
            double sv = steer ? Autopilot.steerAlongWall(st, BOAT) : 0;
            TrackMotion.Event ev = TrackMotion.step(st, new Input(1, sv), BOAT);
            if (!st.onTrack && ev != TrackMotion.Event.EXITED_END) return new Run(false, st.speed(), min, wall, ev);
            if (ev == TrackMotion.Event.EXITED_END) return new Run(true, Math.hypot(st.vel.x(), st.vel.z()), min, wall, ev);
            if (st.s > 90 && st.s < 130) min = Math.min(min, st.speed());
            double lim = tr.frameAt(st.s).width() / 2 - BOAT.halfWidth();
            if (Math.abs(st.u) > lim - 1e-6) wall++;
        }
        return new Run(false, st.speed(), min, wall, TrackMotion.Event.NONE);
    }

    @Test
    void iceBoatTakesR30At2_0AlongTheWallAndLosesSomeSpeed() {
        Track tr = curve(SurfaceType.ICE, 30, 90, 0, 10, Rails.BOTH);
        Run r = drive(tr, 2.0, true);
        System.out.printf("[wall] 氷 R30 90° 平ら 帯幅10 入口 2.0 全開・壁沿い: 完走=%s 曲がり中の最小 %.3f 抜けた後の速さ %.3f（壁に当たった tick %.0f）%n", r.completed, r.minSpeed, r.exitSpeed, r.wallTicks);
        assertTrue(r.completed);
        assertTrue(r.wallTicks > 5, "壁に当たっている");
        assertTrue(r.minSpeed < 1.95 && r.minSpeed > 1.3, "壁と曲がりで減る " + r.minSpeed);
        assertTrue(r.exitSpeed > 1.5, "抜けた後 " + r.exitSpeed);
        // 壁が無ければ縁から出る（今までどおり）
        Track open = curve(SurfaceType.ICE, 30, 90, 0, 10, Rails.NONE);
        Run o = drive(open, 2.0, true);
        assertFalse(o.completed);
        assertEquals(TrackMotion.Event.EDGE_EXIT, o.end);
        // 内側（左）だけの壁では、外（右）の縁から出る
        Track left = curve(SurfaceType.ICE, 30, -90, 0, 10, Rails.LEFT);
        assertFalse(drive(left, 2.0, true).completed);
    }

    @Test
    void wallRemovesOnlyTheOutwardSpeed() {
        TrackBuilder b = new TrackBuilder(TestTracks.origin());
        b.add(Pieces.straight(b.pose(), 400, 0, 10, SurfaceType.ICE));
        Track tr = b.build("s", false);
        MotionState st = MotionState.onTrack(tr, 10, 0, 1.5, 0.0, 0);
        st.heading = 0.4; // 右の外へ向く
        st.vb = 0.3;
        double lim = 5 - BOAT.halfWidth();
        double maxU = 0;
        for (int t = 0; t < 120; t++) {
            TrackMotion.step(st, new Input(1, 0), BOAT);
            assertTrue(st.onTrack);
            maxU = Math.max(maxU, st.u);
            assertTrue(st.u <= lim + 1e-9, "壁の内側 " + st.u);
        }
        assertEquals(lim, maxU, 1e-6, "壁まで届く");
        assertTrue(st.vb < 0.01, "外へ向かう横の速さは壁で 0（推力の 1 刻みぶんだけ残る） " + st.vb);
        assertTrue(st.vt > 1.0, "進む向きの速さは残る " + st.vt);
        // 壁の無い側は縁（半幅 5）を越えて離れる
        Track none = tr.withRails(Rails.NONE);
        MotionState s2 = MotionState.onTrack(none, 10, 0, 1.5, 0.3, 0);
        s2.heading = 0.4;
        TrackMotion.Event ev = TrackMotion.Event.NONE;
        for (int t = 0; t < 200 && ev == TrackMotion.Event.NONE; t++) ev = TrackMotion.step(s2, new Input(1, 0), BOAT);
        assertEquals(TrackMotion.Event.EDGE_EXIT, ev);
    }

    @Test
    void airborneBoatCrossesWallsAndWallsHoldInsideALoop() {
        // 空中は壁に当たらない
        TrackBuilder b = new TrackBuilder(TestTracks.origin());
        b.add(Pieces.straight(b.pose(), 100, 0, 10, SurfaceType.ICE));
        Track tr = b.build("s", false);
        MotionState st = new MotionState();
        st.track = tr;
        st.onTrack = false;
        st.pos = new Vec3(-4.0, 3, 10);
        st.vel = new Vec3(-0.5, 0, 0.5);
        st.headingVec = Vec3.Z;
        for (int t = 0; t < 4; t++) TrackMotion.step(st, Input.NONE, BOAT);
        assertFalse(st.onTrack);
        assertTrue(st.pos.x() < -5.5, "縁（半幅 5）を越えて飛ぶ " + st.pos.x());
        assertEquals(-0.5, st.vel.x(), 1e-9, "横の速さは変わらない");

        // 逆さの区間でも壁は効く（ループの頂上で右へ切り続けても u は壁まで）
        Track loop = TestTracks.loopTrack(10, SurfaceType.MAGNET).withRails(Rails.BOTH);
        MotionState l = MotionState.onTrack(loop, 2, 0, 2.2, 0, 0);
        double lim = loop.frameAt(30).width() / 2 - BOAT.halfWidth();
        double maxU = 0;
        for (int t = 0; t < 400; t++) {
            TrackMotion.Event ev = TrackMotion.step(l, new Input(1, 1), BOAT);
            if (l.onTrack) maxU = Math.max(maxU, Math.abs(l.u));
            assertTrue(l.onTrack || ev == TrackMotion.Event.EXITED_END, "壁があるので縁から離れない " + ev + " t=" + t);
            if (!l.onTrack) break;
        }
        assertTrue(maxU <= lim + 1e-9, "u " + maxU);
        assertTrue(maxU > lim - 0.01, "壁に当たっている " + maxU);
    }
}
