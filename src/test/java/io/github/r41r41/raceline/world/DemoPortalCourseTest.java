package io.github.r41r41.raceline.world;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.*;
import io.github.r41r41.raceline.core.track.Chain;
import io.github.r41r41.raceline.core.track.Track;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** ポータル見本コースの設計（計算だけ）と、接合の保存。 */
class DemoPortalCourseTest {
    static final VehicleProfile BOAT = VehicleProfile.ICE_BOAT;

    static DemoPortalCourse.Course plan() {
        DemoPortalCourse.PlateSpec p1a = new DemoPortalCourse.PlateSpec(new Vec3(100.5, 66.5, 0.5), new Vec3(-1, 0, 0), Vec3.Y, 11, 5);
        DemoPortalCourse.PlateSpec p1b = new DemoPortalCourse.PlateSpec(new Vec3(100.5, 66.5, 60.5), Vec3.Z, Vec3.Y, 11, 5);
        return DemoPortalCourse.plan("pa", "pb", p1a, p1b);
    }

    @Test
    void autopilotLapsThroughBothPortalPairs() {
        DemoPortalCourse.Course c = plan();
        List<Track> t = DemoPortalCourse.connect(c, c.p2b(), "p1", "p2", null, null);
        Track a = t.get(0), b = t.get(1);
        Chain chain = Chain.resolve("d", a, (d, id) -> id.equals("pa") ? a : id.equals("pb") ? b : null);
        assertTrue(chain.ring());

        Xform x1 = Xform.between(new Xform.Plate(new Vec3(100.5, 66.5, 0.5), new Vec3(-1, 0, 0), Vec3.Y),
                new Xform.Plate(new Vec3(100.5, 66.5, 60.5), Vec3.Z, Vec3.Y));
        Xform x2 = Xform.between(c.p2a().plate(), c.p2b().plate());
        MotionState st = MotionState.onTrack(a, 6, 0, 0, 0, 0);
        int portals = 0;
        double progress = 0;
        for (int i = 0; i < 6000 && portals < 2; i++) {
            TrackMotion.step(st, new Input(st.speed() < 1.0 ? 1 : 0, Autopilot.steer(st, BOAT)), BOAT);
            if (st.track == a && st.onTrack && st.s >= DemoPortalCourse.A_TO_PLATE && st.portals == 0) {
                double before = st.progress();
                st = PortalCarry.carry(st, x1, b, DemoPortalCourse.B_BEFORE);
                assertEquals(before + (st.s - DemoPortalCourse.B_BEFORE), st.progress(), 1e-6);
                portals++;
            } else if (st.track == b && !st.onTrack && st.pos.y() <= c.p2a().center().y() && st.portals == 1) {
                assertTrue(Math.abs(st.pos.x() - c.p2a().center().x()) < c.p2a().width() / 2.0, "床の板の上に落ちる x");
                assertTrue(Math.abs(st.pos.z() - c.p2a().center().z()) < c.p2a().height() / 2.0, "床の板の上に落ちる z");
                st = PortalCarry.carry(st, x2, a, c.aEntry());
                portals++;
            }
            progress = st.progress();
        }
        assertEquals(2, portals, "2 組とも抜ける");
        assertSame(a, st.track, "天井の板から A へ戻る");
        // A へ戻った後、空中から着地して道に乗る
        for (int i = 0; i < 400 && !st.onTrack; i++) {
            TrackMotion.step(st, new Input(1, 0), BOAT);
        }
        assertTrue(st.onTrack, "A へ着地する");
        assertTrue(st.s > DemoPortalCourse.CEILING_S - 2, "着地は天井の板の真下付近か先");
        assertTrue(st.s < DemoPortalCourse.A_TO_PLATE, "1 組目の板より手前に着地する");
    }

    @Test
    void netherCourseIsARingAcrossTwoDimensionsAndCarriesBothWays() {
        DemoPortalCourse.PlateSpec p1a = new DemoPortalCourse.PlateSpec(new Vec3(100.5, 66.5, 0.5), new Vec3(-1, 0, 0), Vec3.Y, 11, 5);
        DemoPortalCourse.PlateSpec p1b = new DemoPortalCourse.PlateSpec(new Vec3(0.5, 72.5, 4.5), new Vec3(1, 0, 0), Vec3.Y, 11, 5);
        DemoPortalCourse.Course c = DemoPortalCourse.planNether("na", "nb", p1a, p1b);
        List<Track> t = DemoPortalCourse.connectNether(c, "p1", "p2", "ow", "nether");
        Track a = t.get(0), b = t.get(1);
        Chain chain = Chain.resolve("ow", a, (d, id) -> d.equals("ow") && id.equals("na") ? a : d.equals("nether") && id.equals("nb") ? b : null);
        assertTrue(chain.ring());
        assertEquals("nether", chain.links().get(1).dimension());
        Xform x1 = Xform.between(p1a.plate(), p1b.plate());
        Xform x2 = Xform.between(c.p2a().plate(), c.p2b().plate());
        MotionState st = MotionState.onTrack(a, 6, 0, 0, 0, 0);
        int portals = 0;
        for (int i = 0; i < 6000 && portals < 2; i++) {
            TrackMotion.step(st, new Input(st.speed() < 1.0 ? 1 : 0, Autopilot.steer(st, BOAT)), BOAT);
            if (st.track == a && st.onTrack && st.s >= DemoPortalCourse.A_TO_PLATE && portals == 0) {
                st = PortalCarry.carry(st, x1, b, DemoPortalCourse.B_BEFORE);
                portals++;
            } else if (st.track == b && st.onTrack && st.s >= b.length() - DemoPortalCourse.N_AFTER && portals == 1) {
                st = PortalCarry.carry(st, x2, a, DemoPortalCourse.RETURN_S);
                portals++;
            }
        }
        assertEquals(2, portals);
        assertSame(a, st.track);
        assertTrue(st.onTrack, "道の上のまま戻る");
        assertEquals(2, st.portals);
    }

    @Test
    void junctionJsonRoundTripAndOldJson() {
        DemoPortalCourse.Course c = plan();
        List<Track> t = DemoPortalCourse.connect(c, c.p2b(), "p1", "p2", "minecraft:the_nether", "minecraft:overworld");
        Track back = TrackJson.read(TrackJson.write(t.get(0), "minecraft:overworld", false)).track();
        assertEquals(1, back.junctions().size());
        Track.Junction j = back.junctions().get(0);
        assertTrue(j.viaPortal());
        assertEquals("p1", j.portalId());
        assertEquals("pb", j.targetTrack());
        assertEquals("minecraft:overworld", j.targetDimension());
        assertEquals(DemoPortalCourse.A_TO_PLATE, j.s(), 1e-9);
        assertNotNull(back.portalJunction("p1"));
        assertNull(back.portalJunction("zzz"));
        // 同じ次元への接合は targetDimension を持たない
        Track same = TrackJson.read(TrackJson.write(t.get(0).withJunctions(
                List.of(new Track.Junction(50, "pb", 4, true, "q", null))), null, false)).track();
        assertNull(same.junctions().get(0).targetDimension());
        // 古い JSON（targetDimension 無し、junction 無し）はそのまま読める
        String json = TrackJson.write(t.get(0).withJunctions(List.of()), null, false);
        assertEquals(0, TrackJson.read(json).track().junctions().size());
        String legacy = TrackJson.write(t.get(0).withJunctions(List.of(new Track.Junction(50, "pb", 4, true, "q", null))), null, false)
                .replaceAll(",?\\s*\"targetDimension\"\\s*:\\s*\"[^\"]*\"", "");
        assertEquals("pb", TrackJson.read(legacy).track().junctions().get(0).targetTrack());
    }
}
