package io.github.r41r41.raceline.core;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.*;
import io.github.r41r41.raceline.core.piece.Pieces;
import io.github.r41r41.raceline.core.piece.Pose;
import io.github.r41r41.raceline.core.piece.TrackBuilder;
import io.github.r41r41.raceline.core.track.Chain;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** ポータルを抜けた時の状態の写し（Xform / PortalCarry / Chain）。 */
class PortalCarryTest {
    static final VehicleProfile BOAT = VehicleProfile.ICE_BOAT;

    static Track road(String id, Vec3 start, Vec3 forward, double len) {
        TrackBuilder b = new TrackBuilder(Pose.start(start, forward, Vec3.Y));
        b.add(Pieces.straight(b.pose(), len, 0, 8, SurfaceType.ICE));
        return b.build(id, false);
    }

    @Test
    void xformBetweenWallsRotatesTravelDirectionAndKeepsUp() {
        // 入口: x=50 の壁（走ってくる側が表。表の向き = -x）。出口: z=200 の壁（表は +z）。
        Xform.Plate in = new Xform.Plate(new Vec3(50, 5, 0), new Vec3(-1, 0, 0), Vec3.Y);
        Xform.Plate out = new Xform.Plate(new Vec3(0, 5, 200), Vec3.Z, Vec3.Y);
        Xform x = Xform.between(in, out);
        assertEquals(0, x.point(in.center()).distance(out.center()), 1e-9);
        Vec3 v = x.vector(new Vec3(1, 0, 0)); // +x に走ってきた → 出口の表の向き（+z）へ出る
        assertEquals(0, v.distance(Vec3.Z), 1e-9);
        assertEquals(0, x.vector(Vec3.Y).distance(Vec3.Y), 1e-9);
        // 逆変換で戻る
        Vec3 p = new Vec3(12, -3, 7);
        assertEquals(0, x.inverse().point(x.point(p)).distance(p), 1e-9);
    }

    @Test
    void carryKeepsSpeedHeadingAndDistance() {
        Track a = road("a", Vec3.ZERO.add(new Vec3(-100, 5, 0)), new Vec3(1, 0, 0), 150);
        Track b = road("b", new Vec3(0, 5, 196), Vec3.Z, 100);
        Xform.Plate in = new Xform.Plate(new Vec3(50, 5, 0), new Vec3(-1, 0, 0), Vec3.Y);
        Xform.Plate out = new Xform.Plate(new Vec3(0, 5, 200), Vec3.Z, Vec3.Y);
        MotionState st = MotionState.onTrack(a, 148.9, 1.3, 1.4, 0.1, 0.05);
        st.yawRate = 0.02;
        st.progressBase = 10; // 以前に跳んだ分（progress = 10 + s）
        double progress = st.progress();
        MotionState ns = PortalCarry.carry(st, Xform.between(in, out), b, 4);
        assertSame(b, ns.track);
        assertTrue(ns.onTrack);
        assertEquals(4 - 1.1, ns.s, 1e-6, "板の手前 1.1 の所は、出口の道の板の手前 1.1");
        assertEquals(st.speed(), ns.speed(), 1e-9);
        assertEquals(st.yawRate, ns.yawRate, 1e-12);
        assertEquals(st.heading, ns.heading, 1e-6);
        assertEquals(Math.abs(st.u), Math.abs(ns.u), 1e-6);
        assertEquals(progress + (ns.s - 4), ns.progress(), 1e-9, "進んだ距離は、つなぎ先の s（4）を基準に続く");
        assertEquals(1, ns.portals);
    }

    @Test
    void ringChainResolvesAndLengthAddsUp() {
        Track a = road("a", new Vec3(-100, 5, 0), new Vec3(1, 0, 0), 150)
                .withJunctions(List.of(new Track.Junction(150, "b", 4, true, "p1", null)));
        Track b = road("b", new Vec3(0, 5, 196), Vec3.Z, 100)
                .withJunctions(List.of(new Track.Junction(100, "a", 10, true, "p2", null)));
        Chain c = Chain.resolve("d", a, (dim, id) -> id.equals("a") ? a : id.equals("b") ? b : null);
        assertTrue(c.ring());
        assertEquals(2, c.links().size());
        assertEquals((150 - 10) + (100 - 4), c.length(), 1e-9);
        assertTrue(c.contains("b"));
    }

    @Test
    void noJunctionMeansPlainRoad() {
        Track a = road("a", Vec3.ZERO, Vec3.Z, 50);
        Chain c = Chain.resolve("d", a, (dim, id) -> null);
        assertFalse(c.multi());
        assertEquals(1, c.links().size());
    }
}
