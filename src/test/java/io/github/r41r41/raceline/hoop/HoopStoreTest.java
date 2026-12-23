package io.github.r41r41.raceline.hoop;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.hoop.logic.Hoop;
import io.github.r41r41.raceline.hoop.logic.HoopCourse;
import io.github.r41r41.raceline.hoop.logic.HoopRecords;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HoopStoreTest {
    @TempDir
    Path dir;

    private static HoopCourse sample() {
        return new HoopCourse("sky", HoopCourse.Mode.SCORE, true, 45, List.of(
                new Hoop("minecraft:overworld", new Vec3(1.25, 100, -3.5), 3, new Vec3(1, 0.2, 0), 50),
                new Hoop("minecraft:the_nether", new Vec3(8, 60, 9), 1.5, Vec3.Y, 10)));
    }

    /** What is read back is the same challenge: otherwise the records would be gone after a restart. */
    @Test
    void coursesAndRecordsComeBack() {
        HoopStore s = new HoopStore(dir.resolve("hoops"));
        assertTrue(s.load().isEmpty());
        HoopCourse c = sample();
        s.save(c);
        s.saveRecords(c.id(), List.of(new HoopRecords.Entry(c.revision(), "ライ", "u", 120, 30_000, "elytra", "2026-12-23", List.of(0, 5))));
        List<HoopCourse> back = new HoopStore(dir.resolve("hoops")).load();
        assertEquals(1, back.size());
        assertEquals(c.revision(), back.get(0).revision());
        assertEquals("ライ", HoopRecords.table(s.records("sky"), back.get(0)).get(0).name());
        s.delete("sky");
        assertTrue(s.load().isEmpty());
        assertEquals(1, s.records("sky").size(), "the records wait for the course to come back");
    }

    @Test
    void aBrokenFileDoesNotHideTheOthers() throws IOException {
        HoopStore s = new HoopStore(dir);
        s.save(sample());
        Files.writeString(dir.resolve("broken.json"), "{ nonsense");
        Files.writeString(dir.resolve("half.json"), "{\"mode\":\"time\"}");
        assertEquals(List.of("sky"), s.load().stream().map(HoopCourse::id).toList());
    }

    /** The largest course fits into what a client may send in one packet (32767 bytes). */
    @Test
    void coursesTravelUnchanged() {
        List<Hoop> many = new ArrayList<>();
        for (int i = 0; i < HoopCourse.MAX_HOOPS; i++) many.add(new Hoop(i % 2 == 0 ? "minecraft:overworld" : "some_other_mod:a_rather_long_dimension_name", new Vec3(i, 1e6 + i, -i * 1.1), 2, new Vec3(1, i, 3), 1000));
        for (HoopCourse c : List.of(sample(), sample().withHoops(many), HoopCourse.empty("new"))) {
            FriendlyByteBuf b = new FriendlyByteBuf(Unpooled.buffer());
            HoopPayloads.SaveC2S.CODEC.encode(b, new HoopPayloads.SaveC2S("old", c));
            assertTrue(b.readableBytes() < 32_000, "bytes: " + b.readableBytes());
            HoopPayloads.SaveC2S m = HoopPayloads.SaveC2S.CODEC.decode(b);
            assertEquals("old", m.oldId());
            assertEquals(c.revision(), m.course().revision());
            assertEquals(c.size(), m.course().size());
            assertEquals(0, b.readableBytes());
        }
    }

    @Test
    void theStateOfARunTravels() {
        FriendlyByteBuf b = new FriendlyByteBuf(Unpooled.buffer());
        HoopPayloads.HudS2C.CODEC.encode(b, new HoopPayloads.HudS2C(true, "sky", -2500, 70, 1, 2, new boolean[]{true, false, true}, -1));
        HoopPayloads.HudS2C h = HoopPayloads.HudS2C.CODEC.decode(b);
        assertEquals(-2500, h.ms());
        assertEquals(2, h.count());
        assertEquals(2, h.next());
        assertEquals(-1, h.best());
        assertEquals(0, b.readableBytes());
    }
}
