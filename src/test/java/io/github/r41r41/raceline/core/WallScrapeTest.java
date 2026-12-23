package io.github.r41r41.raceline.core;

import io.github.r41r41.raceline.core.motion.Input;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.TrackMotion;
import io.github.r41r41.raceline.core.motion.Validator;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.piece.Pieces;
import io.github.r41r41.raceline.core.piece.TrackBuilder;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Whoever only holds the forward key leans on the wall in a shifted loop. The wall may turn the boat, not eat its speed. */
class WallScrapeTest {
    static final VehicleProfile BOAT = VehicleProfile.ICE_BOAT;

    static Track loop(SurfaceType sf, double run, double radius, double offset) {
        TrackBuilder b = new TrackBuilder(TestTracks.origin());
        b.add(Pieces.straight(b.pose(), run, 0, 6, sf));
        b.add(Pieces.loop(b.pose(), radius, offset, 6, sf));
        b.add(Pieces.straight(b.pose(), 16, 0, 6, sf));
        return b.build("p", false);
    }

    /** From a standstill with nothing but the forward key: the slowest speed inside the loop, or -1 if the end is not reached. */
    static double slowest(Track t, double run) {
        MotionState st = MotionState.onTrack(t, 0, 0, 0, 0, 0);
        double min = 99;
        for (int i = 0; i < 1200; i++) {
            TrackMotion.Event ev = TrackMotion.step(st, new Input(1, 0), BOAT);
            if (ev == TrackMotion.Event.EXITED_END) return min;
            if (ev != TrackMotion.Event.NONE) return -1;
            if (st.s > run) min = Math.min(min, st.speed());
        }
        return -1;
    }

    @Test
    void aShiftedLoopOnGrippingRoadsKeepsItsSpeedWithOnlyTheForwardKey() {
        for (SurfaceType sf : new SurfaceType[]{SurfaceType.MAGNET, SurfaceType.NORMAL, SurfaceType.BOOST}) {
            for (double r : new double[]{6, 9, 12}) {
                for (double off = 0; off <= 16; off += 2) {
                    double v = slowest(loop(sf, 40, r, off), 40);
                    assertTrue(v > 0.45, sf + " radius " + r + " shift " + off + ": slowest " + v); // it was 0.11 at 12 / 14
                }
            }
        }
    }

    @Test
    void theWallStillStopsWhoeverRunsStraightIntoIt() {
        TrackBuilder b = new TrackBuilder(TestTracks.origin());
        b.add(Pieces.straight(b.pose(), 200, 0, 8, SurfaceType.NORMAL));
        Track t = b.build("p", false);
        double[] v = new double[3];
        double[] deg = {20, 65, 90};
        for (int k = 0; k < 3; k++) {
            double a = Math.toRadians(deg[k]);
            MotionState st = MotionState.onTrack(t, 10, 0, 1.2 * Math.cos(a), 1.2 * Math.sin(a), a);
            for (int i = 0; i < 40; i++) TrackMotion.step(st, new Input(1, 0), BOAT);
            v[k] = st.speed();
            assertEquals(4 - BOAT.halfWidth(), st.u, 1e-6);
        }
        assertTrue(v[0] > 1.1, "a shallow touch slides along: " + v[0]);
        assertTrue(v[1] < v[0] * 0.7, "a steep one costs speed: " + v[1]);
        assertTrue(v[2] < 0.05, "head-on it stands: " + v[2]);
    }

    @Test
    void theCheckSaysWhetherItCanBeDoneAndWhereItEnds() {
        // the default loop: holding the speed is not enough, keeping the throttle open is
        Track t = loop(SurfaceType.ICE, 32, 9, 7);
        assertFalse(Validator.passes(Validator.run(t, BOAT, 1, 0, 1 / 3.0, 3.5, 4000)));
        assertTrue(Validator.passes(Validator.run(t, BOAT, 1, 0, 1, 3.5, 4000)));
        // whatever is not finished has a place where it ends
        for (double r : new double[]{16, 20, 24}) {
            for (double thr : new double[]{0, 0.3, 0.6, 1}) {
                Validator.Report x = Validator.run(loop(SurfaceType.ICE, 12, r, 7), BOAT, 0.6, 0, thr, 3.5, 4000);
                if (!x.completed()) assertTrue(x.issues().stream().anyMatch(i -> i.kind() == Validator.Kind.LOST || i.kind() == Validator.Kind.STALLED), r + " / " + thr + ": " + x);
            }
        }
        TrackBuilder b = new TrackBuilder(TestTracks.origin());
        b.add(Pieces.straight(b.pose(), 10, 0, 6, SurfaceType.ICE));
        b.add(Pieces.pitch(b.pose(), 14, 40, 6, SurfaceType.ICE));
        b.add(Pieces.straight(b.pose(), 60, 0, 6, SurfaceType.ICE));
        Validator.Report hill = Validator.run(b.build("p", false), BOAT, 1, 0, 0.2, 3.5, 4000);
        assertFalse(hill.completed());
        assertEquals(1, hill.issues().size(), hill.toString());
        assertEquals(Validator.Kind.STALLED, hill.issues().get(0).kind());
        assertTrue(hill.issues().get(0).s0() > 15 && hill.issues().get(0).s0() < 80, hill.toString());
    }
}
