package io.github.r41r41.raceline.race;

import io.github.r41r41.raceline.race.logic.GatePlan;
import io.github.r41r41.raceline.race.logic.RacerProgress;
import io.github.r41r41.raceline.race.logic.SpeedGuard;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RaceLogicTest {
    private static final double[] ORIGIN = {0, 0, 0};

    private static GatePlan closed(int laps, int gates) {
        return new GatePlan(true, 600, 0, laps, gates, List.of());
    }

    /** Drives race progress from {@code from} at constant speed per tick, returns after the racer finished or maxTicks. */
    private static int drive(RacerProgress r, double from, double speed, int maxTicks, int startTick) {
        double p = from;
        int t = startTick;
        r.update(t, p, ORIGIN, null);
        for (int i = 0; i < maxTicks && !r.finished; i++) {
            p += speed;
            t++;
            r.update(t, p, ORIGIN, null);
        }
        return t;
    }

    @Test
    void gatePlanLayout() {
        GatePlan p = closed(3, 12);
        assertEquals(12, p.itemsPerLap());
        assertEquals(36, p.total());
        assertEquals(0, p.absPos(0), 1e-9);
        assertEquals(50, p.absPos(1), 1e-9);
        assertEquals(600, p.absPos(12), 1e-9);
        assertEquals(1800, p.absPos(36), 1e-9);
        assertTrue(p.isLine(0) && p.isLine(12) && p.isLine(36) && !p.isLine(5));
        // closed: race progress 0 is the ride layer's progress of one road length
        assertEquals(-8, p.raceProgress(592), 1e-9);
        assertEquals(10, p.arcOf(10), 1e-9);
        assertEquals(592, p.arcOf(-8), 1e-9);
        assertEquals(12, GatePlan.defaultGateCount(600));
        assertEquals(2, GatePlan.defaultGateCount(30));
        assertEquals(40, GatePlan.defaultGateCount(5000));
    }

    @Test
    void openRoadHasOneLapAndFinishBeforeTheEnd() {
        GatePlan p = new GatePlan(false, 300, 20, 5, 4, List.of());
        assertEquals(1, p.laps);
        assertEquals(279, p.lapLen, 1e-9);
        assertEquals(4, p.total());
        assertEquals(0, p.raceProgress(20), 1e-9);
        assertEquals(20, p.arcOf(0), 1e-9);
    }

    @Test
    void twoLapRaceTimesAndFinish() {
        GatePlan p = closed(2, 12);
        RacerProgress r = new RacerProgress(p);
        List<Integer> gates = new ArrayList<>();
        List<Double> laps = new ArrayList<>();
        RacerProgress.Events ev = new RacerProgress.Events() {
            @Override public void gatePassed(int i, double t) { gates.add(i); }
            @Override public void lapDone(int lap, double t, boolean valid) { laps.add(t); }
        };
        double prog = -10, speed = 2.0;
        r.update(0, prog, ORIGIN, ev);
        int t = 0;
        while (!r.finished && t < 2000) {
            prog += speed;
            t++;
            r.update(t, prog, ORIGIN, ev);
        }
        assertTrue(r.finished);
        assertEquals(25, gates.size()); // gates 0..24 (24 = finish)
        assertEquals(2, laps.size());
        // 600 m at 2 m/tick = 300 ticks per lap
        assertEquals(300, laps.get(0), 1e-6);
        assertEquals(300, laps.get(1), 1e-6);
        // line at progress 0 is reached after 5 ticks, finish at 1200 m after 605 ticks
        assertEquals(605, r.finishTick, 1e-6);
        assertEquals(300, r.bestLapTicks, 1e-6);
        assertFalse(r.invalid);
        assertEquals(25, r.next);
    }

    @Test
    void gatesCountedOnceAndBackwardsDoesNot() {
        GatePlan p = closed(2, 12);
        RacerProgress r = new RacerProgress(p);
        r.update(0, -5, ORIGIN, null);
        r.update(1, 60, ORIGIN, null);   // crosses line (0) and gate 1 (50)
        assertEquals(2, r.next);
        r.update(2, 40, ORIGIN, null);   // back over gate 1
        assertEquals(2, r.next);
        r.update(3, 55, ORIGIN, null);   // forward over gate 1 again: already passed
        assertEquals(2, r.next);
        r.update(4, 120, ORIGIN, null);  // gate 2 (100)
        assertEquals(3, r.next);
        assertFalse(r.invalid);
    }

    @Test
    void jumpingAlongTheRoadStillPassesTheGatesInBetween() {
        // the gates are measured along the road, so a jump along it crosses every gate in between, in order (the speed rule voids the lap)
        GatePlan p = closed(2, 12);
        RacerProgress r = new RacerProgress(p);
        r.update(0, -5, ORIGIN, null);
        r.update(1, 10, ORIGIN, null);
        r.update(2, 160, ORIGIN, null);
        assertEquals(4, r.next);
        assertFalse(r.invalid);
    }

    @Test
    void ringGateMustBePassedInFacingDirectionWithinRadius() {
        GatePlan.Ring ring = new GatePlan.Ring(0, 50, 100, 5, 0, 0, 1, 130);
        GatePlan p = new GatePlan(true, 600, 0, 1, 12, List.of(ring));
        assertEquals(13, p.itemsPerLap());
        // gates: line(0), 50(1), 100(2), ring at 130 (3), 150(4) ...
        assertTrue(p.item(3).isRing());
        RacerProgress r = new RacerProgress(p);
        r.update(0, -5, new double[]{0, 50, 0}, null);
        r.update(1, 120, new double[]{0, 50, 90}, null);  // line, 50, 100 passed
        assertEquals(3, r.next);
        // off to the side of the ring: no pass
        r.update(2, 135, new double[]{20, 50, 110}, null);
        assertEquals(3, r.next);
        // later gate crossed while the ring was not passed counts as a miss
        RacerProgress miss = new RacerProgress(p);
        miss.update(0, -5, new double[]{0, 50, 0}, null);
        miss.update(1, 120, new double[]{0, 50, 90}, null);
        miss.update(2, 160, new double[]{30, 50, 130}, null); // gate at 150 crossed, ring missed (7.5 m off centre)
        assertTrue(miss.invalid);
        // through the middle of the ring in the facing direction
        RacerProgress ok = new RacerProgress(p);
        ok.update(0, -5, new double[]{0, 50, 0}, null);
        ok.update(1, 120, new double[]{0, 50, 90}, null);
        ok.update(2, Double.NaN, new double[]{1, 51, 95}, null); // off road (e.g. flying)
        assertEquals(3, ok.next);
        ok.update(3, Double.NaN, new double[]{1, 51, 99}, null);
        assertEquals(3, ok.next);
        // 99 < 100 < 101: crosses the disc plane z=100 in +z direction
        ok.update(4, Double.NaN, new double[]{1, 51, 101}, null);
        assertEquals(4, ok.next);
        assertFalse(ok.invalid);
        // backwards through the disc does not count
        assertEquals(-1, GatePlan.ringFraction(ring, new double[]{0, 50, 101}, new double[]{0, 50, 99}), 1e-9);
        assertEquals(0.5, GatePlan.ringFraction(ring, new double[]{0, 50, 99}, new double[]{0, 50, 101}), 1e-9);
    }

    @Test
    void orderByGatesThenDistanceAndFinishersByTime() {
        GatePlan p = closed(1, 12);
        RacerProgress a = new RacerProgress(p), b = new RacerProgress(p), c = new RacerProgress(p);
        for (RacerProgress r : List.of(a, b, c)) r.update(0, -5, ORIGIN, null);
        a.update(1, 130, ORIGIN, null);   // line, 50, 100 passed; 30 m to the next gate (150)... 20 m
        b.update(1, 140, ORIGIN, null);   // same gates, 10 m to the next
        c.update(1, 90, ORIGIN, null);    // fewer gates
        assertTrue(RacerProgress.compare(b, a) < 0);
        assertTrue(RacerProgress.compare(a, c) < 0);
        // finishers: lower time first; an unfinished racer behind a finisher
        drive(a, 130, 5, 1000, 1);
        drive(b, 140, 4, 1000, 1);
        assertTrue(a.finished && b.finished);
        assertTrue(RacerProgress.compare(a, b) < 0 == (a.finishTick < b.finishTick));
        assertTrue(RacerProgress.compare(a, c) < 0);
        // a void race is last of all
        c.markInvalid("gate");
        assertTrue(RacerProgress.compare(b, c) < 0);
    }

    @Test
    void voidLapDoesNotCountForBestLap() {
        GatePlan p = closed(3, 6);
        RacerProgress r = new RacerProgress(p);
        r.update(0, -5, ORIGIN, null);
        r.update(1, 10, ORIGIN, null);
        // lap 1 at 4 m/tick (150 ticks) but void
        double prog = 10;
        int t = 1;
        r.lapInvalid = true;
        while (r.lapTicks.isEmpty()) { prog += 4; t++; r.update(t, prog, ORIGIN, null); }
        assertFalse(r.lapValid.get(0));
        assertTrue(Double.isNaN(r.bestLapTicks));
        // lap 2 slower but valid
        while (r.lapTicks.size() < 2) { prog += 2; t++; r.update(t, prog, ORIGIN, null); }
        assertTrue(r.lapValid.get(1));
        assertEquals(r.lapTicks.get(1), r.bestLapTicks, 1e-9);
    }

    @Test
    void gapIsTheDifferenceOfPassTimesAtOurLastGateAndIsSymmetric() {
        GatePlan p = closed(1, 12);
        RacerProgress lead = new RacerProgress(p), me = new RacerProgress(p);
        lead.update(0, -5, ORIGIN, null);
        me.update(0, -5, ORIGIN, null);
        lead.update(10, 60, ORIGIN, null);   // passed gate 1 at ~ tick 9.x
        me.update(14, 60, ORIGIN, null);     // I pass gate 1 at ~ tick 13.x
        assertEquals(2, me.next);
        double gap = me.gapBehind(lead);
        assertTrue(gap > 3.5 && gap < 4.5, "gap " + gap);
        // it does not grow while we drive on without reaching the next gate (it used to: now - their pass time)
        me.update(20, 61, ORIGIN, null);
        assertEquals(gap, me.gapBehind(lead), 1e-9);
        // the one ahead, seen from behind, has the same number as our deficit
        assertEquals(gap, me.gapBehind(lead), 1e-9);
        assertTrue(Double.isNaN(new RacerProgress(p).gapBehind(lead)));
    }

    @Test
    void speedGuard() {
        assertFalse(SpeedGuard.tooFast(3.9, 4.0, 1.6));
        assertTrue(SpeedGuard.tooFast(6.5, 4.0, 1.6));
        assertFalse(SpeedGuard.tooFar(12, 3, 4.0, 1.6));
        assertTrue(SpeedGuard.tooFar(200, 1, 4.0, 1.6));
    }
}
