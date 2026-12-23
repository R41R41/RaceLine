package io.github.r41r41.raceline.race;

import io.github.r41r41.raceline.race.logic.GatePlan;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RaceStoreTest {
    private static final String DIM = "minecraft:overworld";

    @Test
    void recordsKeepTopTenBestPerPlayerSorted(@TempDir Path dir) {
        RaceStore s = new RaceStore(dir);
        for (int i = 0; i < 12; i++) {
            int place = s.addRecord(DIM, "t1", "laps", new RaceStore.Entry("P" + i, "u" + i, 60_000 - i * 1000, 2, "boat", "2026-12-21"));
            assertTrue(place >= 1);
        }
        List<RaceStore.Entry> top = s.read(DIM, "t1", "laps");
        assertEquals(10, top.size());
        assertEquals("P11", top.get(0).name());
        for (int i = 1; i < top.size(); i++) assertTrue(top.get(i - 1).ms() <= top.get(i).ms());
        // slower than the 10th: does not make it
        assertEquals(0, s.addRecord(DIM, "t1", "laps", new RaceStore.Entry("Slow", "uslow", 99_000, 2, "boat", "d")));
        // the same player improving replaces their own entry
        assertEquals(1, s.addRecord(DIM, "t1", "laps", new RaceStore.Entry("P0", "u0", 10_000, 2, "boat", "d")));
        top = s.read(DIM, "t1", "laps");
        assertEquals(10, top.size());
        assertEquals(1, top.stream().filter(e -> e.uuid().equals("u0")).count());
        assertEquals(10_000, top.get(0).ms());
        // a worse time by the same player changes nothing
        assertEquals(0, s.addRecord(DIM, "t1", "laps", new RaceStore.Entry("P0", "u0", 20_000, 2, "boat", "d")));
        // the race list is separate; each lap count has its own places
        assertEquals(1, s.addRecord(DIM, "t1", "races", new RaceStore.Entry("A", "ua", 120_000, 2, "boat", "d")));
        assertEquals(1, s.addRecord(DIM, "t1", "races", new RaceStore.Entry("A", "ua", 200_000, 3, "boat", "d")));
        assertEquals(2, s.read(DIM, "t1", "races").size());
        assertEquals(10, s.read(DIM, "t1", "laps").size());
        assertTrue(s.read(DIM, "other", "laps").isEmpty());
    }

    @Test
    void ghostRoundTrip(@TempDir Path dir) {
        RaceStore s = new RaceStore(dir);
        UUID id = UUID.randomUUID();
        assertNull(s.readGhost(DIM, "t1", "s1", id));
        float[] d = new float[7 * 10];
        for (int i = 0; i < d.length; i++) d[i] = i * 0.5f;
        s.writeGhost(DIM, "t1", "s1", id, new RaceStore.Ghost(12345, d));
        RaceStore.Ghost g = s.readGhost(DIM, "t1", "s1", id);
        assertNotNull(g);
        assertEquals(12345, g.lapMs());
        assertEquals(10, g.samples());
        assertArrayEquals(d, g.data());
        // another dimension is a different file
        assertNull(s.readGhost("minecraft:the_nether", "t1", "s1", id));
    }

    @Test
    void ringsRoundTrip(@TempDir Path dir) {
        RaceStore s = new RaceStore(dir);
        assertTrue(s.readRings(DIM, "t1").isEmpty());
        s.writeRings(DIM, "t1", List.of(new GatePlan.Ring(1, 2, 3, 6, 0, 0, 1, 250), new GatePlan.Ring(4, 5, 6, 8, 1, 0, 0, 300)));
        List<GatePlan.Ring> r = s.readRings(DIM, "t1");
        assertEquals(2, r.size());
        assertEquals(6, r.get(0).radius(), 1e-12);
        assertEquals(300, r.get(1).lapPos(), 1e-12);
    }
}
