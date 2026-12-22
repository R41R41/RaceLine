package io.github.r41r41.raceline.core;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.Validator;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.world.DemoTracks;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The demo course: mostly ice, walls do the turning, magnet only where it is needed, and a full-throttle lap always completes. */
class DemoCompletionTest {
    static final VehicleProfile BOAT = VehicleProfile.ICE_BOAT;

    @Test
    void demoCourseIsMostlyIceAndUsesMagnetOnlyForTheLoop() {
        Track tr = DemoTracks.build("d", Vec3.ZERO, Vec3.Z);
        Map<SurfaceType, Double> len = new EnumMap<>(SurfaceType.class);
        for (double s = 0; s < tr.length(); s += 1) len.merge(tr.frameAt(s).surface(), 1.0, Double::sum);
        double total = tr.length();
        System.out.println("[demo-surfaces] " + len);
        assertTrue(len.getOrDefault(SurfaceType.ICE, 0.0) > 0.75 * total, "ice is the main surface " + len);
        assertTrue(len.getOrDefault(SurfaceType.MAGNET, 0.0) < 0.10 * total, "magnet only where needed " + len);
        assertEquals(0.0, len.getOrDefault(SurfaceType.NORMAL, 0.0));
    }

    @Test
    void fullThrottleLapCompletesFromEveryEntrySpeed() {
        Track tr = DemoTracks.build("d", Vec3.ZERO, Vec3.Z);
        for (double v : new double[]{0.5, 1.0, 1.5, 2.0}) {
            Validator.Report r = Validator.run(tr, BOAT, v, 0, 1.0, 99, 8000);
            System.out.printf("[demo-lap] entry %.1f full throttle: completed=%s %d ticks (%.1f s) issues=%s%n", v, r.completed(), r.ticks(), r.ticks() / 20.0, r.issues());
            assertTrue(r.completed(), "entry " + v + " " + r);
            // the only place the boat may leave the road is the jump (the last third of the course)
            for (Validator.Issue is : r.issues()) {
                assertEquals(Validator.Kind.AIRBORNE, is.kind(), r.toString());
                assertTrue(is.s0() > 0.6 * tr.length() && is.s0() < 0.75 * tr.length(), "airborne outside the jump: " + is);
            }
        }
    }
}
