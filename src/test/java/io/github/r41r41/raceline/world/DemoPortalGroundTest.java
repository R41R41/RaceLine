package io.github.r41r41.raceline.world;

import io.github.r41r41.raceline.core.math.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The portal sample has a plate below its road: in a superflat world that was below the bottom of the world. */
class DemoPortalGroundTest {
    static DemoPortalCourse.Course at(double feet) {
        Vec3 c = new Vec3(20.5, feet + 2.5, 0.5);
        return DemoPortalCourse.plan("a", "b", new DemoPortalCourse.PlateSpec(c, Vec3.X.neg(), Vec3.Y, 11, 5), new DemoPortalCourse.PlateSpec(c.add(Vec3.Z.scale(64)), Vec3.Z, Vec3.Y, 11, 5));
    }

    @Test
    void theFloorPlateIsAboveTheGroundOfASuperflatWorld() {
        assertTrue(at(-60).p2a().center().y() < -64, "without the lift it is below the world: " + at(-60).p2a().center().y());
        int up = DemoPortalCourse.lift(at(-60), (x, z) -> -60);
        assertTrue(up >= 6 && up <= 8, "lift " + up);
        assertTrue(at(-60 + up).p2a().center().y() >= -59);
        assertEquals(0, DemoPortalCourse.lift(at(-60 + up), (x, z) -> -60));
        assertEquals(0, DemoPortalCourse.lift(at(-60), null));
    }
}
