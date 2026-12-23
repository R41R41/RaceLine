package io.github.r41r41.raceline.world;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.Track;
import org.junit.jupiter.api.Test;

import java.util.function.IntBinaryOperator;

import static org.junit.jupiter.api.Assertions.*;

/** The sample course stays clear of the ground. */
class DemoGroundTest {
    static final Vec3 AT = new Vec3(100.5, 64.4, -20.5);

    @Test
    void onFlatGroundOnlyTheLowEdgeOfTheWallLiftsIt() {
        Track t = DemoTracks.build("d", AT, Vec3.X, (x, z) -> 64);
        double up = t.nodes().get(0).pos().y() - AT.y();
        assertTrue(up > 3 && up < 6, "lifted by " + up); // half the width of the road, that stands on its edge there
        assertEquals(AT.y(), DemoTracks.build("d", AT, Vec3.X, null).nodes().get(0).pos().y(), 1e-9);
        assertEquals(AT.y(), DemoTracks.build("d", AT, Vec3.X, (x, z) -> 40).nodes().get(0).pos().y(), 1e-9);
    }

    @Test
    void hillsLiftTheWholeCourse() {
        IntBinaryOperator hills = (x, z) -> 64 + (int) Math.round(14 + 14 * Math.sin(x / 17.0) * Math.cos(z / 23.0));
        Track t = DemoTracks.build("d", AT, Vec3.Z, hills);
        double low = 99;
        for (double s = 0; s < t.length(); s += 0.7) {
            Frame f = t.frameAt(s);
            for (double u = -f.width() / 2; u <= f.width() / 2; u += 1) {
                Vec3 p = f.at(u, 0);
                low = Math.min(low, p.y() - hills.applyAsInt((int) Math.floor(p.x()), (int) Math.floor(p.z())));
            }
        }
        assertTrue(low > -1, "goes into the ground by " + -low);
        assertTrue(low < 3, "no higher than needed: " + low);
        assertEquals(DemoTracks.build("d", AT, Vec3.Z).length(), t.length(), 1e-6);
    }
}
