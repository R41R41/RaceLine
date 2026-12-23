package io.github.r41r41.raceline.hoop;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.hoop.logic.DemoHoops;
import io.github.r41r41.raceline.hoop.logic.Hoop;
import io.github.r41r41.raceline.hoop.logic.HoopCourse;
import io.github.r41r41.raceline.hoop.logic.HoopRecords;
import io.github.r41r41.raceline.hoop.logic.HoopRun;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HoopLogicTest {
    private static final String OW = "minecraft:overworld";

    private static Hoop hoop(double z, int points) { return new Hoop(OW, new Vec3(0, 10, z), 3, Vec3.Z, points); }

    private static HoopCourse course(HoopCourse.Mode mode, boolean ordered, int seconds, int... points) {
        List<Hoop> l = new ArrayList<>();
        for (int i = 0; i < points.length; i++) l.add(hoop(i * 10, points[i]));
        return new HoopCourse("c", mode, ordered, seconds, l);
    }

    // ---------------------------------------------------------------- going through

    @Test
    void passesFromBothSides() {
        Hoop h = hoop(0, 10);
        Hoop.Cross c = h.cross(new Vec3(1, 10, -1), new Vec3(1, 10, 3));
        assertNotNull(c);
        assertEquals(0.25, c.fraction(), 1e-9);
        assertEquals(1, c.fromCentre(), 1e-9);
        assertTrue(c.forward());
        Hoop.Cross b = h.cross(new Vec3(1, 10, 3), new Vec3(1, 10, -1));
        assertNotNull(b);
        assertFalse(b.forward());
        assertEquals(0.75, b.fraction(), 1e-9);
    }

    @Test
    void besideOrBeforeIsNotThrough() {
        Hoop h = hoop(0, 10);
        assertNull(h.cross(new Vec3(3.1, 10, -1), new Vec3(3.1, 10, 1)));
        assertNull(h.cross(new Vec3(0, 10, -2), new Vec3(0, 10, -0.1)));
        assertNull(h.cross(new Vec3(0, 10, -1), new Vec3(2, 11, -1)), "along the hoop");
    }

    /** Stopping exactly in the hoop counts once: arriving does, leaving does not. */
    @Test
    void stoppingInTheHoopCountsOnce() {
        Hoop h = hoop(0, 10);
        assertNotNull(h.cross(new Vec3(0, 10, -1), new Vec3(0, 10, 0)));
        assertNull(h.cross(new Vec3(0, 10, 0), new Vec3(0, 10, 0)));
        assertNull(h.cross(new Vec3(0, 10, 0), new Vec3(0, 10, 1)));
    }

    /** A rocket flight moves several hoops far in one tick. */
    @Test
    void fastMovementIsNotMissed() {
        Hoop h = new Hoop(OW, new Vec3(5, 5, 5), 1, new Vec3(1, 1, 1), 10);
        Hoop.Cross c = h.cross(new Vec3(0, 0, 0), new Vec3(20, 20, 20));
        assertNotNull(c);
        assertEquals(0.25, c.fraction(), 1e-9);
        assertTrue(h.bullseye(c));
    }

    @Test
    void lyingHoopIsPassedByFalling() {
        Hoop h = new Hoop(OW, new Vec3(0, 10, 0), 2, new Vec3(0, -1, 0), 10);
        assertTrue(h.cross(new Vec3(1, 12, 1), new Vec3(1, 9, 1)).forward());
    }

    @Test
    void snapAndTurn() {
        Vec3 n = Hoop.snap(new Vec3(0.05, -0.04, 1));
        assertEquals(0, n.distance(Vec3.Z), 1e-9);
        assertEquals(-1, Hoop.snap(new Vec3(0.02, -1, 0)).y(), 1e-9);
        Hoop h = hoop(0, 10);
        assertEquals(0, h.turned(90, 0).normal().distance(new Vec3(1, 0, 0)), 1e-9);
        assertEquals(1, h.turned(0, 200).normal().y(), 1e-9, "stops at straight up");
        Hoop t = h;
        for (int i = 0; i < 24; i++) t = t.turned(15, 0);
        assertEquals(0, t.normal().distance(h.normal()), 1e-9);
    }

    // ---------------------------------------------------------------- time

    @Test
    void anyOrderUntilAllArePassed() {
        HoopRun r = new HoopRun(course(HoopCourse.Mode.TIME, false, 0, 10, 10, 10), 5000, false);
        assertEquals(0, r.next());
        assertNotNull(r.pass(0, 5000, false));
        assertEquals(1, r.next());
        assertNotNull(r.pass(2, 7000, true), "skipping one is fine");
        assertEquals(1, r.next(), "and it is shown again after the last one");
        assertNull(r.pass(2, 7500, false), "the same hoop does not count twice");
        assertFalse(r.over());
        assertNotNull(r.pass(1, 9250, false));
        assertTrue(r.over() && r.complete());
        assertEquals(4250, r.elapsedMs());
        assertEquals(List.of(0, 2000, 4250), r.splits());
        assertEquals(0, r.score(), "no points in a time course");
        assertEquals(-1, r.next());
        assertNull(r.pass(0, 9999, false));
    }

    @Test
    void orderedTakesOnlyTheNextOne() {
        HoopRun r = new HoopRun(course(HoopCourse.Mode.TIME, true, 0, 10, 10, 10), 0, false);
        assertNotNull(r.pass(0, 0, false));
        assertNull(r.pass(2, 1000, false));
        assertNotNull(r.pass(1, 2000, false));
        assertNotNull(r.pass(2, 3000, false));
        assertTrue(r.complete());
    }

    /** After a countdown the time still runs from the first hoop to the last, like in a run without one. Only the order of a group counts from GO. */
    @Test
    void recordIsFromTheFirstHoopAlsoAfterGo() {
        HoopRun r = new HoopRun(course(HoopCourse.Mode.TIME, false, 0, 10, 10), 10_000, true);
        assertNull(r.pass(0, 9_000, false), "before GO");
        assertEquals(10_000, r.clockMs());
        r.pass(0, 13_000, false);
        assertEquals(13_000, r.clockMs(), "the clock starts at the first hoop");
        r.pass(1, 18_000, false);
        assertEquals(8000, r.elapsedMs());
        assertEquals(5000, r.recordMs());
    }

    /** In a score course the time limit counts from the start, and so does the clock. */
    @Test
    void scoreClockRunsFromTheStart() {
        HoopRun r = new HoopRun(course(HoopCourse.Mode.SCORE, false, 60, 10, 10), 10_000, true);
        r.pass(0, 13_000, false);
        assertEquals(10_000, r.clockMs());
    }

    // ---------------------------------------------------------------- score

    @Test
    void bullseyeCountsDouble() {
        HoopRun r = new HoopRun(course(HoopCourse.Mode.SCORE, false, 60, 10, 50), 0, false);
        assertEquals(10, r.pass(0, 0, false).points());
        assertEquals(100, r.pass(1, 2000, true).points());
        assertEquals(110, r.score());
        assertEquals(1, r.bullseyes());
    }

    @Test
    void hoopsComeBackUntilTheTimeIsUp() {
        HoopRun r = new HoopRun(course(HoopCourse.Mode.SCORE, false, 60, 10, 20), 0, false);
        r.pass(0, 0, false);
        r.pass(1, 2000, false);
        assertFalse(r.over());
        assertEquals(1, r.rounds());
        assertEquals(0, r.count());
        assertEquals(0, r.next());
        assertNull(r.pass(1, 2100, false), "still in the hoop just passed");
        assertNotNull(r.pass(1, 4000, false));
        assertFalse(r.endIfTimeUp(59_999));
        assertNull(r.pass(0, 60_000, false), "too late");
        assertTrue(r.endIfTimeUp(60_000));
        assertFalse(r.endIfTimeUp(60_050));
        assertEquals(50, r.score());
        assertTrue(r.complete());
    }

    @Test
    void withoutALimitItEndsWithTheLastHoop() {
        HoopRun r = new HoopRun(course(HoopCourse.Mode.SCORE, false, 0, 10, 20), 0, false);
        r.pass(0, 0, false);
        assertFalse(r.timeUp(1e9));
        r.pass(1, 400_000, true);
        assertTrue(r.complete());
        assertEquals(50, r.score());
    }

    // ---------------------------------------------------------------- records

    private static HoopRecords.Entry entry(HoopCourse c, String who, int value, int ms) {
        return new HoopRecords.Entry(c.revision(), who, who, value, ms, "elytra", "2026-12-23", List.of(0, ms));
    }

    @Test
    void oneEntryPerPlayerBestFirst() {
        HoopCourse c = course(HoopCourse.Mode.TIME, false, 0, 10, 10);
        HoopRecords.Added a = HoopRecords.add(List.of(), c, entry(c, "a", 5000, 5000));
        assertEquals(1, a.place());
        a = HoopRecords.add(a.entries(), c, entry(c, "b", 4000, 4000));
        assertEquals(1, a.place());
        assertEquals(0, HoopRecords.add(a.entries(), c, entry(c, "a", 6000, 6000)).place(), "slower than before");
        a = HoopRecords.add(a.entries(), c, entry(c, "a", 4500, 4500));
        assertEquals(2, a.place());
        assertEquals(2, HoopRecords.table(a.entries(), c).size());
        assertEquals(4500, HoopRecords.best(a.entries(), c, "a").value());
    }

    @Test
    void morePointsFirstThenFaster() {
        HoopCourse c = course(HoopCourse.Mode.SCORE, false, 60, 10, 10);
        List<HoopRecords.Entry> l = HoopRecords.add(List.of(), c, entry(c, "a", 100, 50_000)).entries();
        l = HoopRecords.add(l, c, entry(c, "b", 120, 59_000)).entries();
        HoopRecords.Added x = HoopRecords.add(l, c, entry(c, "c", 100, 40_000));
        assertEquals(2, x.place());
        assertEquals(List.of("b", "c", "a"), HoopRecords.table(x.entries(), c).stream().map(HoopRecords.Entry::name).toList());
    }

    /** Moving a hoop makes it another challenge; undoing the change brings the table back. */
    @Test
    void changingTheCourseStartsANewTable() {
        HoopCourse c = course(HoopCourse.Mode.TIME, false, 0, 10, 10);
        List<HoopRecords.Entry> l = HoopRecords.add(List.of(), c, entry(c, "a", 5000, 5000)).entries();
        HoopCourse moved = c.set(1, c.hoops().get(1).withPos(new Vec3(0, 10, 12)));
        assertNotEquals(c.revision(), moved.revision());
        assertTrue(HoopRecords.table(l, moved).isEmpty());
        HoopRecords.Added n = HoopRecords.add(l, moved, entry(moved, "a", 9000, 9000));
        assertEquals(1, n.place());
        assertEquals(5000, HoopRecords.best(n.entries(), c, "a").value());
        assertEquals(c.revision(), c.withId("other").revision(), "the name does not matter");
        assertEquals(c.revision(), c.set(0, c.hoops().get(0).withPoints(99)).revision(), "nor do points in a time course");
        assertNotEquals(c.revision(), c.withOrdered(true).revision());
    }

    /** Renamed away and back: nothing is lost and nobody is listed twice. */
    @Test
    void mergedTablesListEverybodyOnce() {
        HoopCourse c = course(HoopCourse.Mode.TIME, false, 0, 10, 10);
        List<HoopRecords.Entry> one = HoopRecords.add(List.of(), c, entry(c, "a", 5000, 5000)).entries();
        List<HoopRecords.Entry> two = HoopRecords.add(HoopRecords.add(one, c, entry(c, "b", 7000, 7000)).entries(), c, entry(c, "a", 4000, 4000)).entries();
        List<HoopRecords.Entry> t = HoopRecords.table(HoopRecords.merge(HoopRecords.merge(one, two), one), c);
        assertEquals(List.of("a", "b"), t.stream().map(HoopRecords.Entry::name).toList());
        assertEquals(4000, t.get(0).value());
    }

    @Test
    void onlyTenAreKept() {
        HoopCourse c = course(HoopCourse.Mode.TIME, false, 0, 10, 10);
        List<HoopRecords.Entry> l = List.of();
        for (int i = 0; i < 14; i++) l = HoopRecords.add(l, c, entry(c, "p" + i, 5000 - i, 1)).entries();
        assertEquals(HoopRecords.TOP, l.size());
        assertEquals("p13", HoopRecords.table(l, c).get(0).name());
        assertEquals(0, HoopRecords.add(l, c, entry(c, "late", 9000, 1)).place());
    }

    // ---------------------------------------------------------------- course

    @Test
    void namesAndPlayable() {
        assertTrue(HoopCourse.validId("sky-1"));
        assertFalse(HoopCourse.validId("../x"));
        assertFalse(HoopCourse.validId(""));
        assertFalse(course(HoopCourse.Mode.TIME, false, 0, 10).playable());
        assertTrue(course(HoopCourse.Mode.SCORE, false, 0, 10).playable());
    }

    /** The sample can be flown: every hoop is ahead of the one before, reached at a glide, and clear of the ground. */
    @Test
    void demoIsFlyable() {
        List<Hoop> l = DemoHoops.build(OW, new Vec3(0, 100, 0), new Vec3(1, -0.4, 0), (x, z) -> 60 + 10 * Math.sin(x / 20));
        for (int i = 0; i < l.size(); i++) {
            Hoop h = l.get(i);
            assertTrue(h.pos().y() - h.radius() >= 61.9 + 10 * Math.sin(h.pos().x() / 20) - 1e-6);
            if (i == 0) continue;
            Vec3 p = l.get(i - 1).pos();
            Vec3 way = h.pos().sub(p);
            assertTrue(way.normalize().dot(h.normal()) > 0.7, "hoop " + (i + 1) + " faces the way");
            assertNotNull(h.cross(p, h.pos().add(way)));
        }
    }
}
