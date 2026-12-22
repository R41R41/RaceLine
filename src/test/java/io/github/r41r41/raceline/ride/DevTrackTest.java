package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.Autopilot;
import io.github.r41r41.raceline.core.motion.Input;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.TrackMotion;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.track.Track;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DevTrackTest {
    @Test
    void autopilotLapsTheDevCircuit() {
        Track tr = DevTrackBuilder.build(new Vec3(0, 100, 0));
        System.out.println("[dev] length=" + tr.length() + " closed=" + tr.closed());
        VehicleProfile p = VehicleProfile.ICE_BOAT;
        MotionState st = MotionState.onTrack(tr, 3, 0, 0, 0, 0);
        double minFn = 1e9, maxAbsU = 0, topSpeed = 0;
        int laps2 = 0;
        for (int t = 0; t < 4000 && st.laps < 2; t++) {
            TrackMotion.Event ev = TrackMotion.step(st, new Input(1, Autopilot.steer(st, p)), p);
            assertTrue(st.onTrack, "detached at tick " + t + " s=" + st.s + " u=" + st.u + " ev=" + ev + " fn=" + st.lastNormalForce);
            if (t > 40) minFn = Math.min(minFn, st.lastNormalForce);
            maxAbsU = Math.max(maxAbsU, Math.abs(st.u));
            topSpeed = Math.max(topSpeed, st.speed());
            if (t % 100 == 0) System.out.println("[dev] t=" + t + " s=" + String.format("%.1f", st.s) + " u=" + String.format("%.2f", st.u)
                    + " v=" + String.format("%.2f", st.speed()) + " fn=" + String.format("%.3f", st.lastNormalForce));
        }
        System.out.println("[dev] laps=" + st.laps + " tick=" + st.tick + " minFn=" + minFn + " maxAbsU=" + maxAbsU + " top=" + topSpeed);
        assertTrue(st.laps >= 1, "did not finish a lap in 4000 ticks");
    }
}
