package io.github.r41r41.raceline.core;

import io.github.r41r41.raceline.core.fit.PathFitter;
import io.github.r41r41.raceline.core.math.Quat;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.Validator;
import io.github.r41r41.raceline.core.motion.Validator.Kind;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ValidatorFitterTest {
    static final VehicleProfile IDEAL = new VehicleProfile("ideal", 0, 0, 100, 0.1, 0, 0.0, 1.0, 0.0, 1.0);

    @Test
    void validatorPassesAFastLoopAndFlagsASlowOne() {
        Track tr = TestTracks.loopTrack(10, SurfaceType.NORMAL);
        Validator.Report ok = Validator.run(tr, IDEAL, 1.8, 1, 0, 10, 3000);
        assertTrue(ok.completed());
        assertTrue(ok.issues().isEmpty(), ok.issues().toString());

        Validator.Report bad = Validator.run(tr, IDEAL, 1.0, 1, 0, 10, 3000);
        assertFalse(bad.completed());
        assertTrue(bad.issues().stream().skip(1).allMatch(i -> i.kind() == Kind.STALLED), bad.issues().toString()); // 着地し直した時は、そこから先へ進めない事も出る
        assertTrue(bad.issues().size() <= 2, bad.issues().toString());
        Validator.Issue is = bad.issues().get(0);
        assertTrue(is.kind() == Kind.LOST || is.kind() == Kind.AIRBORNE, "離れて落ちる（着地し直すこともある） " + is.kind());
        double top = 20 + Math.PI * 10;
        assertTrue(is.s0() > top - 25 && is.s0() <= top + 0.5, "離れる所は頂上の手前 " + is.s0());
    }

    @Test
    void validatorFlagsTooFastSections() {
        Track tr = TestTracks.straight(300, SurfaceType.BLUE_ICE);
        Validator.Report r = Validator.run(tr, VehicleProfile.ICE_BOAT, 3.0, 0, 1, 2.5, 500);
        assertTrue(r.completed());
        assertEquals(1, r.issues().size());
        assertEquals(Kind.TOO_FAST, r.issues().get(0).kind());
        assertEquals(0, r.issues().get(0).s0(), 4.0, "入口の速さが上限を超えている所から");
        assertTrue(r.issues().get(0).s1() > 250);
    }

    @Test
    void validatorCompletesAClosedLap() {
        Track tr = TestTracks.oval(40, 20, SurfaceType.NORMAL);
        Validator.Report r = Validator.run(tr, VehicleProfile.HORSE, 0.5, 0, 1, 5, 4000);
        assertTrue(r.completed(), r.toString());
        assertTrue(r.issues().isEmpty());
    }

    @Test
    void douglasPeuckerKeepsCornersAndDropsStraightPoints() {
        List<Vec3> pts = new ArrayList<>();
        for (int i = 0; i <= 50; i++) pts.add(new Vec3(0, 0, i));          // 直線 50
        for (int i = 1; i <= 50; i++) pts.add(new Vec3(i, 0, 50));         // 直角に曲がって 50
        List<Integer> kept = PathFitter.simplify(pts, 0.1);
        assertEquals(List.of(0, 50, 100), kept);
    }

    @Test
    void fittedTrackFollowsTheRecordedPath() {
        // 半径 30 の円弧（高さも少し変える）を 0.5 刻みで走った線
        List<Vec3> pts = new ArrayList<>();
        double R = 30;
        for (double a = 0; a <= Math.PI; a += 0.5 / R) pts.add(new Vec3(R * Math.sin(a), 3 * a, R * (1 - Math.cos(a))));
        Track tr = PathFitter.fromPath("fit", pts, null, 0.05, 20, 8, SurfaceType.ICE, false);
        assertTrue(tr.nodes().size() < pts.size() / 5, "点が大きく減る " + tr.nodes().size() + "/" + pts.size());
        double worst = 0;
        for (Vec3 p : pts) {
            Track.Projection pr = tr.nearest(p, 3);
            assertNotNull(pr);
            Frame f = tr.frameAt(pr.s());
            worst = Math.max(worst, f.pos().distance(p));
        }
        assertTrue(worst < 0.25, "元の線との差 " + worst);
        assertEquals(0, tr.frameAt(0).pos().distance(pts.get(0)), 1e-9);
        assertEquals(0, tr.frameAt(tr.length()).pos().distance(pts.get(pts.size() - 1)), 1e-9);
    }

    @Test
    void fittedClosedTrackCloses() {
        List<Vec3> pts = new ArrayList<>();
        for (int i = 0; i <= 200; i++) {
            double a = 2 * Math.PI * i / 200;
            pts.add(new Vec3(25 * Math.cos(a), 0, 15 * Math.sin(a)));
        }
        Track tr = PathFitter.fromPath("ring", pts, null, 0.05, 15, 8, SurfaceType.ICE, true);
        assertTrue(tr.closed());
        Frame a = tr.frameAt(tr.length() - 1e-7), b = tr.frameAt(1e-7);
        assertTrue(a.t().dot(b.t()) > 1 - 1e-6);
    }

    @Test
    void quaternionBasics() {
        Quat q = Quat.fromAxisAngle(Vec3.Y, Math.PI / 2);
        Vec3 r = q.rotate(Vec3.Z);
        assertEquals(1, r.x(), 1e-12);
        assertEquals(0, r.z(), 1e-12);
        Quat q2 = q.mul(q);
        assertEquals(0, q2.rotate(Vec3.Z).add(Vec3.Z).length(), 1e-12);
        Quat mid = Quat.IDENTITY.slerp(q, 0.5);
        assertEquals(Math.sqrt(0.5), mid.rotate(Vec3.Z).x(), 1e-12);
        Quat fb = Quat.fromBasis(Vec3.X.neg(), Vec3.Y, Vec3.Z.neg()); // 180° about Y
        assertEquals(0, fb.rotate(Vec3.Z).add(Vec3.Z).length(), 1e-12);
    }
}
