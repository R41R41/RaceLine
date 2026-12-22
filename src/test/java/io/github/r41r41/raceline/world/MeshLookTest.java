package io.github.r41r41.raceline.world;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.piece.Pieces;
import io.github.r41r41.raceline.core.piece.Pose;
import io.github.r41r41.raceline.core.piece.TrackBuilder;
import io.github.r41r41.raceline.core.track.Rails;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.world.mesh.Supports;
import io.github.r41r41.raceline.world.mesh.TrackMesh;
import io.github.r41r41.raceline.world.mesh.TrackMesher;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The look of the road: continuous texture coordinates, walls that read as walls, supports under the road. */
class MeshLookTest {
    private static Track straight(double y, Rails rails) {
        TrackBuilder b = new TrackBuilder(Pose.start(new Vec3(0, y, 0), Vec3.Z, Vec3.Y));
        b.add(Pieces.straight(b.pose(), 60, 0, 8, SurfaceType.ICE));
        return b.build("s", false).withRails(rails);
    }

    @Test
    void roadTextureFollowsTheRoadLengthAndWidthWithoutRestartingPerFace() {
        TrackMesh m = TrackMesher.build(straight(5, Rails.NONE));
        int checked = 0;
        for (TrackMesh.Section s : m.sections) for (TrackMesh.Batch b : s.batches) {
            if (b.part != TrackMesh.Part.ROAD) continue;
            for (int q = 0; q < b.quads; q++) {
                if (b.nrm[q * 3 + 1] < 0.9) continue; // the top faces
                for (int v = 0; v < 4; v++) {
                    int i = q * 4 + v;
                    double z = s.oz + b.pos[i * 3 + 2], x = s.ox + b.pos[i * 3];
                    assertEquals(z, b.uv[i * 2 + 1], 1e-3, "v follows the arc length (the road runs along +Z from 0)");
                    assertEquals(x, -b.uv[i * 2], 1e-3 + 1e-9, "u follows the lateral position (right is -X here)");
                }
                checked++;
            }
        }
        assertTrue(checked > 100, "checked " + checked);
    }

    @Test
    void wallsAreTallBrickAndOnlyWhereTheRailsAre() {
        for (Rails r : Rails.values()) {
            TrackMesh m = TrackMesher.build(straight(5, r));
            double top = 0;
            boolean anyWall = false;
            for (TrackMesh.Section s : m.sections) for (TrackMesh.Batch b : s.batches) {
                if (b.part != TrackMesh.Part.WALL) continue;
                anyWall = true;
                for (int i = 0; i < b.quads * 4; i++) top = Math.max(top, s.oy + b.pos[i * 3 + 1] - 5);
            }
            assertEquals(r != Rails.NONE, anyWall, "walls for " + r);
            if (anyWall) assertEquals(TrackMesher.WALL_H, top, 1e-3);
        }
    }

    @Test
    void elevatedRoadGetsCenterPillarsDownToTheGround() {
        TrackMesh m = TrackMesher.build(straight(10, Rails.BOTH));
        assertTrue(m.supports.length >= 4, "supports " + m.supports.length);
        double[] ground = new double[m.supports.length];
        for (int i = 0; i < ground.length; i++) {
            TrackMesh.Support s = m.supports[i];
            assertFalse(s.side(), "an upright road is held from below");
            assertTrue(s.cy() < 10, "the pillar top is under the road " + s.cy());
            assertEquals(0.0, s.cx(), 0.35);
            ground[i] = 0;
        }
        TrackMesh.Section sec = Supports.build(m, ground);
        assertNotNull(sec);
        double minY = 1e9;
        for (TrackMesh.Batch b : sec.batches) {
            assertEquals(TrackMesh.Part.SUPPORT, b.part);
            for (int i = 0; i < b.quads * 4; i++) minY = Math.min(minY, sec.oy + b.pos[i * 3 + 1]);
        }
        assertEquals(0.0, minY, 1e-3, "the pillars reach the ground");
        assertNull(Supports.build(m, nan(ground.length)), "no ground known yet: nothing is drawn");
        // when the ground is right under the road, no pillar
        double[] near = new double[ground.length];
        java.util.Arrays.fill(near, 9.6);
        assertNull(Supports.build(m, near));
    }

    private static double[] nan(int n) {
        double[] g = new double[n];
        java.util.Arrays.fill(g, Double.NaN);
        return g;
    }

    @Test
    void loopIsHeldFromTheOutsideAndASpiralDoesNotGetPiercedByItsUpperTurns() {
        TrackBuilder b = new TrackBuilder(Pose.start(new Vec3(0, 20, 0), Vec3.Z, Vec3.Y));
        b.add(Pieces.straight(b.pose(), 20, 0, 8, SurfaceType.ICE));
        b.add(Pieces.loop(b.pose(), 12, 10, 8, SurfaceType.MAGNET));
        b.add(Pieces.straight(b.pose(), 20, 0, 8, SurfaceType.ICE));
        TrackMesh loop = TrackMesher.build(b.build("l", false));
        // no pillar stands inside the ring: nothing is placed under the upside-down upper part (y above 20 + 1.5 R)
        for (TrackMesh.Support s : loop.supports) assertTrue(s.cy() < 20 + 1.5 * 12, "pillar top inside the ring: " + s.cy());
        assertTrue(loop.supports.length >= 4);

        TrackBuilder h = new TrackBuilder(Pose.start(new Vec3(0, 10, 0), Vec3.Z, Vec3.Y));
        h.add(Pieces.helix(h.pose(), 14, 2, 16, 20, 8, SurfaceType.ICE));
        TrackMesh helix = TrackMesher.build(h.build("h", false));
        assertTrue(helix.supports.length > 3);
        Track t = helix.track;
        for (TrackMesh.Support s : helix.supports) {
            // no pillar goes through the middle of a lower turn of the spiral
            for (double a = 0; a < t.length(); a += 0.25) {
                Vec3 p = t.frameAt(a).pos();
                if (p.y() < s.cy() - 1.2) assertTrue(Math.hypot(p.x() - s.cx(), p.z() - s.cz()) > 0.45,
                        "pillar at " + s.cx() + "," + s.cz() + " pierces the road at y=" + p.y());
            }
        }
    }
}
