package io.github.r41r41.raceline.race;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Chain;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.race.logic.CourseShape;
import io.github.r41r41.raceline.race.logic.GatePlan;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Records by group and by course shape, the rename of a road, and files of older versions. */
class RecordShapeTest {
    private static final String DIM = "minecraft:overworld";

    private static RaceStore.Entry entry(String who, int ms, int laps, String vehicle, String shape) {
        return new RaceStore.Entry(who, "u-" + who, ms, laps, vehicle, "d", shape);
    }

    private static Track road(String id, double width, double x) {
        return new Track(id, false, List.of(Track.Node.auto(new Vec3(0, 0, 0), Vec3.Y, width, SurfaceType.ICE),
                Track.Node.auto(new Vec3(x, 0, 40), Vec3.Y, width, SurfaceType.ICE)), List.of());
    }

    private static String shape(Track t, List<GatePlan.Ring> rings) {
        return CourseShape.of(Chain.resolve(DIM, t, (d, id) -> null), rings);
    }

    @Test
    void shapeFollowsWhatIsRacedOnAndNothingElse() {
        String a = shape(road("a", 6, 5), List.of());
        assertEquals(a, shape(road("renamed", 6, 5), List.of()));
        assertEquals(a, shape(road("a", 6, 5.0000001), List.of()));
        assertNotEquals(a, shape(road("a", 7, 5), List.of()));
        assertNotEquals(a, shape(road("a", 6, 6), List.of()));
        assertNotEquals(a, shape(road("a", 6, 5), List.of(new GatePlan.Ring(1, 2, 3, 4, 0, 0, 1, 10))));
    }

    @Test
    void placesArePerLapCountAndVehicle(@TempDir Path dir) {
        RaceStore s = new RaceStore(dir);
        for (int i = 0; i < 10; i++) assertTrue(s.addRecord(DIM, "t", "races", entry("p" + i, 1000 + i, 1, "boat", "s1")) > 0);
        // other groups have their own ten places
        assertEquals(1, s.addRecord(DIM, "t", "races", entry("p0", 9000, 3, "boat", "s1")));
        assertEquals(1, s.addRecord(DIM, "t", "races", entry("p0", 8000, 1, "walk", "s1")));
        assertEquals(13 - 1, s.read(DIM, "t", "races").size());
        List<RaceStore.Group> g = s.groups(DIM, "t", "races", "s1");
        assertEquals(3, g.size());
        assertEquals(10, g.get(0).entries().size());
        // lap times: per vehicle, whatever the lap count of the race
        assertEquals(1, s.addRecord(DIM, "t", "laps", entry("p0", 500, 1, "boat", "s1")));
        assertEquals(0, s.addRecord(DIM, "t", "laps", entry("p0", 600, 3, "boat", "s1")));
        assertEquals(1, s.addRecord(DIM, "t", "laps", entry("p0", 900, 3, "walk", "s1")));
        assertEquals(2, s.groups(DIM, "t", "laps", "s1").size());
    }

    @Test
    void onlyTheShapeOfNowCountsAndFiveAreKept(@TempDir Path dir) {
        RaceStore s = new RaceStore(dir);
        UUID id = UUID.randomUUID();
        float[] d = new float[14];
        s.addRecord(DIM, "t", "laps", entry("a", 100, 1, "boat", "s1"));
        s.writeGhost(DIM, "t", "s1", id, new RaceStore.Ghost(100, d));
        assertTrue(s.groups(DIM, "t", "laps", "s2").isEmpty());
        assertNull(s.readGhost(DIM, "t", "s2", id));
        // the shape comes back: so do the records
        assertEquals(1, s.groups(DIM, "t", "laps", "s1").size());
        assertNotNull(s.readGhost(DIM, "t", "s1", id));
        for (int i = 2; i <= 6; i++) s.addRecord(DIM, "t", "laps", entry("a", 100, 1, "boat", "s" + i));
        assertTrue(s.groups(DIM, "t", "laps", "s1").isEmpty());
        assertNull(s.readGhost(DIM, "t", "s1", id));
        assertEquals(5, s.read(DIM, "t", "laps").size());
    }

    @Test
    void filesOfOlderVersionsAreOfTheShapeTheyAreFirstReadWith(@TempDir Path dir) throws IOException {
        Files.createDirectories(dir.resolve("records"));
        Files.writeString(dir.resolve("records/t.json"), "{\"laps\":[{\"name\":\"a\",\"uuid\":\"u\",\"ms\":5,\"laps\":2,\"vehicle\":\"boat\",\"date\":\"d\"}],\"races\":[]}");
        RaceStore s = new RaceStore(dir);
        UUID id = UUID.randomUUID();
        s.writeGhost(DIM, "other", "x", id, new RaceStore.Ghost(7, new float[14]));
        Files.createDirectories(dir.resolve("ghosts/t"));
        Files.copy(dir.resolve("ghosts/other/x/" + id + ".bin"), dir.resolve("ghosts/t/" + id + ".bin"));
        s.adopt(DIM, "t", "old");
        assertEquals("a", s.groups(DIM, "t", "laps", "old").get(0).entries().get(0).name());
        assertEquals(7, s.readGhost(DIM, "t", "old", id).lapMs());
        assertTrue(s.groups(DIM, "t", "laps", "new").isEmpty());
        assertEquals(1, s.read(DIM, "t", "laps").size());
    }

    @Test
    void renameTakesRecordsGhostsAndGatesAlong(@TempDir Path dir) {
        RaceStore s = new RaceStore(dir);
        UUID id = UUID.randomUUID();
        s.addRecord(DIM, "old", "laps", entry("a", 100, 1, "boat", "s1"));
        s.writeGhost(DIM, "old", "s1", id, new RaceStore.Ghost(100, new float[14]));
        s.writeRings(DIM, "old", List.of(new GatePlan.Ring(1, 2, 3, 6, 0, 0, 1, 250)));
        s.rename(DIM, "old", "new");
        assertTrue(s.read(DIM, "old", "laps").isEmpty());
        assertTrue(s.readRings(DIM, "old").isEmpty());
        assertNull(s.readGhost(DIM, "old", "s1", id));
        assertEquals(1, s.groups(DIM, "new", "laps", "s1").size());
        assertNotNull(s.readGhost(DIM, "new", "s1", id));
        assertEquals(1, s.readRings(DIM, "new").size());
        // only the case changes: nothing is lost
        s.rename(DIM, "new", "New");
        assertEquals(1, s.read(DIM, "New", "laps").size());
        assertNotNull(s.readGhost(DIM, "New", "s1", id));
        assertEquals(1, s.readRings(DIM, "New").size());
    }

    @Test
    void renameOntoLeftoversOfARemovedRoad(@TempDir Path dir) {
        RaceStore s = new RaceStore(dir);
        s.addRecord(DIM, "gone", "laps", entry("b", 50, 1, "boat", "s9"));
        s.writeRings(DIM, "gone", List.of(new GatePlan.Ring(1, 2, 3, 6, 0, 0, 1, 250)));
        s.addRecord(DIM, "mine", "laps", entry("a", 100, 1, "boat", "s1"));
        s.rename(DIM, "mine", "gone");
        List<RaceStore.Group> g = s.groups(DIM, "gone", "laps", "s1");
        assertEquals(1, g.get(0).entries().size());
        assertEquals("a", g.get(0).entries().get(0).name());
        assertTrue(s.readRings(DIM, "gone").isEmpty());
    }

    @Test
    void aBrokenFileIsSetAsideBeforeItIsWrittenAgain(@TempDir Path dir) throws IOException {
        Files.createDirectories(dir.resolve("records"));
        Path f = dir.resolve("records/t.json");
        Files.writeString(f, "{\"laps\":[{");
        RaceStore s = new RaceStore(dir);
        assertTrue(s.groups(DIM, "t", "laps", "s1").isEmpty());
        assertEquals("{\"laps\":[{", Files.readString(f));
        assertEquals(1, s.addRecord(DIM, "t", "laps", entry("a", 100, 1, "boat", "s1")));
        assertEquals("{\"laps\":[{", Files.readString(dir.resolve("records/t.json.broken")));
        assertEquals(1, s.read(DIM, "t", "laps").size());
    }
}
