package io.github.r41r41.raceline.race;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.TrackMotion;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.piece.Pieces;
import io.github.r41r41.raceline.core.piece.Pose;
import io.github.r41r41.raceline.core.piece.TrackBuilder;
import io.github.r41r41.raceline.core.track.Chain;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.race.logic.BackOnRoad;
import io.github.r41r41.raceline.race.logic.GatePlan;
import io.github.r41r41.raceline.race.logic.Pilot;
import io.github.r41r41.raceline.race.logic.RacerProgress;
import io.github.r41r41.raceline.world.DemoTracks;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Falling off the demo course (it has a loop) and being put back. */
class BackOnRoadTest {
    private static final VehicleProfile BOAT = VehicleProfile.ICE_BOAT;
    private final Track track = DemoTracks.build("t1", new Vec3(100.5, 64.4, -20.5), Vec3.Z);
    private final Chain chain = Chain.resolve("d", track, (d, id) -> null);
    private final GatePlan plan = new GatePlan(true, track.length(), 0, 3, GatePlan.defaultGateCount(track.length()), List.of());
    private final BackOnRoad back = new BackOnRoad(chain, plan);

    @Test
    void fromEveryGateTheyStartOnLevelRoadAndGetOn() {
        for (VehicleProfile prof : new VehicleProfile[]{BOAT, VehicleProfile.HORSE, VehicleProfile.WALKING}) {
            for (int next = 1; next <= plan.total(); next++) {
                BackOnRoad.Spot sp = back.find(next, 0, prof);
                assertTrue(sp.raceProgress() <= plan.absPos(next - 1) + 1e-9 && sp.raceProgress() >= 0, "gate " + next + " at " + sp.raceProgress());
                assertTrue(track.frameAt(sp.s()).n().y() >= 0.9, "tilted at " + sp.s());
                assertEquals(sp.s(), plan.arcOf(sp.raceProgress()), 1e-6);
            }
        }
    }

    @Test
    void beforeTheLineTheyGoBackToTheGrid() {
        assertEquals(-3, back.find(0, 0, BOAT).raceProgress(), 1e-9);
    }

    @Test
    void whoFallsAgainStartsFurtherBack() {
        double one = back.find(6, 0, BOAT).raceProgress(), two = back.find(6, 1, BOAT).raceProgress();
        assertTrue(two < one, two + " < " + one);
        assertTrue(back.find(2, 9, BOAT).raceProgress() >= 0);
    }

    @Test
    void findingAPlaceIsQuick() {
        back.find(3, 0, BOAT);
        long t = System.nanoTime();
        for (int next = 1; next <= plan.itemsPerLap(); next++) back.find(next, 0, BOAT);
        double ms = (System.nanoTime() - t) / 1e6 / plan.itemsPerLap();
        assertTrue(ms < 25, "ms per search: " + ms);
    }

    @Test
    void aFallIsToldFromAJump() {
        // pushed over the edge: there is nothing below
        MotionState fall = MotionState.onTrack(track, 20, 0, 0.5, 0, 0);
        fall.onTrack = false;
        fall.pos = track.frameAt(20).at(track.frameAt(20).width() / 2 + 2, -1);
        fall.vel = new Vec3(0, -0.2, 0);
        assertFalse(BackOnRoad.lands(fall, BOAT, (a, b) -> false));
        double floor = fall.pos.y() - 9;
        assertTrue(BackOnRoad.lands(fall, BOAT, (a, b) -> a.y() > floor && b.y() <= floor), "there is a portal in the floor below");
        // hopping on the level road
        MotionState hop = fall.copy();
        hop.pos = track.frameAt(20).at(0, 2);
        hop.vel = track.frameAt(20).t().scale(0.5);
        assertTrue(BackOnRoad.lands(hop, BOAT, (a, b) -> false));
        assertFalse(hop.onTrack, "the racer's own state is not touched");
    }

    @Test
    void onTheRoadOrBesideIt() {
        var f = track.frameAt(30);
        assertTrue(back.onRoad("d", f.at(0, 0.1)));
        assertFalse(back.onRoad("d", f.at(f.width() / 2 + 2, 0)));
        assertFalse(back.onRoad("d", f.at(0, -2.5)));
        assertFalse(back.onRoad("other", f.at(0, 0.1)));
    }

    /** A full three-lap race with a fall in every lap: laps, gates and the finish are counted as if nothing had happened to the counting. */
    @Test
    void theRaceGoesOnAfterFallsInLaterLaps() {
        RacerProgress rp = new RacerProgress(plan);
        List<Integer> gates = new ArrayList<>(), laps = new ArrayList<>();
        RacerProgress.Events ev = new RacerProgress.Events() {
            @Override public void gatePassed(int i, double t) { gates.add(i); }
            @Override public void lapDone(int lap, double t, boolean valid) { laps.add(lap); assertTrue(valid); }
            @Override public void finished(double t) { }
        };
        MotionState st = MotionState.onTrack(track, plan.arcOf(-3), 0, 0, 0, 0);
        double offset = 0;
        List<Double> falls = new ArrayList<>(List.of(0.4 * plan.lapLen, 1.55 * plan.lapLen, 2.9 * plan.lapLen));
        for (int t = 1; t < 20000 && !rp.finished; t++) {
            TrackMotion.step(st, Pilot.drive(st, BOAT, Pilot.DEFAULT_SPEED), BOAT);
            rp.update(t, plan.raceProgress(st.progress()) + offset, new double[]{0, 0, 0}, ev);
            if (!falls.isEmpty() && rp.lastRaceProgress() > falls.get(0)) {
                falls.remove(0);
                BackOnRoad.Spot sp = back.find(rp.next, 0, BOAT);
                rp.movedTo(sp.raceProgress());
                st = MotionState.onTrack(track, sp.s(), 0, 0, 0, 0); // the ride layer starts to count anew
                offset = back.offset(plan.raceProgress(st.progress()), track.id(), st.s, rp.lastRaceProgress());
                assertEquals(sp.raceProgress(), plan.raceProgress(st.progress()) + offset, 0.01);
            }
        }
        assertTrue(rp.finished && !rp.invalid && falls.isEmpty());
        assertEquals(List.of(1, 2, 3), laps);
        for (int i = 0; i <= plan.total(); i++) assertEquals(i, gates.get(i));
        assertEquals(plan.total() + 1, gates.size());
    }

    @Test
    void aRideThatWasNotBrokenKeepsItsCount() {
        assertEquals(0, back.offset(812.5, "t1", 12.5, Double.NaN));
        double p = 1.3 * plan.lapLen;
        assertEquals(0, back.offset(p, "t1", plan.arcOf(p), p - 2));
        // taken up again in the third lap: the ride layer says lap 0
        double s = 40, raw = plan.raceProgress(s);
        assertEquals(2 * plan.lapLen + s, raw + back.offset(raw, "t1", s, 2 * plan.lapLen + 45), 1e-6);
    }

    /** Two roads joined through portals: the place is on the right road, and the count goes on from there in a later lap too. */
    @Test
    void onAChainOfRoadsTheCountGoesOnFromTheRoadTheyArePutOn() {
        Track a0 = road("a", new Vec3(-100, 5, 0), new Vec3(1, 0, 0), 150), b0 = road("b", new Vec3(0, 5, 196), Vec3.Z, 100);
        Track a = a0.withJunctions(List.of(new Track.Junction(150, "b", 4, true, "p1", null)));
        Track b = b0.withJunctions(List.of(new Track.Junction(100, "a", 10, true, "p2", null)));
        Chain ring = Chain.resolve("d", a, (d, id) -> id.equals("a") ? a : b);
        GatePlan p = GatePlan.chainRing(ring.length(), 14, 3, 6, List.of());
        BackOnRoad bk = new BackOnRoad(ring, p);
        for (int next = 1; next <= p.total(); next++) {
            BackOnRoad.Spot sp = bk.find(next, 0, BOAT);
            Chain.Link l = ring.links().get(sp.link());
            assertTrue(sp.raceProgress() <= p.absPos(next - 1) + 1e-9, "never ahead of the last gate");
            assertTrue(sp.s() >= 2 && sp.s() <= l.exitS() - 2, "not in a portal: " + sp);
            // the ride layer starts at 0 on the road it finds them on
            double raw = p.raceProgress(sp.s());
            assertEquals(sp.raceProgress(), raw + bk.offset(raw, sp.track().id(), sp.s(), sp.raceProgress()), 1e-6, "gate " + next);
        }
    }

    private static Track road(String id, Vec3 start, Vec3 forward, double len) {
        TrackBuilder tb = new TrackBuilder(Pose.start(start, forward, Vec3.Y));
        tb.add(Pieces.straight(tb.pose(), len, 0, 8, SurfaceType.ICE));
        return tb.build(id, false);
    }
}
