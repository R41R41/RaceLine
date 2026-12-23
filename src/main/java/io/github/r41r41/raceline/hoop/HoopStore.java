package io.github.r41r41.raceline.hoop;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.hoop.logic.Hoop;
import io.github.r41r41.raceline.hoop.logic.HoopCourse;
import io.github.r41r41.raceline.hoop.logic.HoopRecords;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * The hoop courses and their records in the world ({@code raceline/hoops/}).
 *
 * <pre>
 *   &lt;course&gt;.json           { mode, ordered, seconds, hoops: [ {dimension, x, y, z, radius, nx, ny, nz, points} ] }
 *   records/&lt;course&gt;.json   [ {revision, name, uuid, value, ms, how, date, splits} ]
 * </pre>
 */
public final class HoopStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path root;

    public HoopStore(Path root) { this.root = root; }

    private Path file(String id) { return root.resolve(id + ".json"); }

    private Path recordFile(String id) { return root.resolve("records").resolve(id + ".json"); }

    // ---------------------------------------------------------------- courses

    public List<HoopCourse> load() {
        List<HoopCourse> out = new ArrayList<>();
        if (!Files.isDirectory(root)) return out;
        List<Path> files;
        try (Stream<Path> s = Files.list(root)) {
            files = s.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList();
        } catch (IOException e) {
            RaceLineMod.LOGGER.warn("[HOOP] could not list {}: {}", root, e.toString());
            return out;
        }
        for (Path f : files) {
            String name = f.getFileName().toString();
            String id = name.substring(0, name.length() - 5);
            try {
                if (!HoopCourse.validId(id)) throw new IllegalArgumentException("not a name for a course");
                out.add(read(id, GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), JsonObject.class)));
            } catch (IOException | RuntimeException e) {
                RaceLineMod.LOGGER.warn("[HOOP] could not read {}: {}", f, e.toString());
            }
        }
        return out;
    }

    private static HoopCourse read(String id, JsonObject o) {
        List<Hoop> hoops = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("hoops")) {
            JsonObject h = e.getAsJsonObject();
            hoops.add(new Hoop(h.get("dimension").getAsString(), vec(h, "x", "y", "z"), h.get("radius").getAsDouble(), vec(h, "nx", "ny", "nz"), h.get("points").getAsInt()));
        }
        return new HoopCourse(id, HoopCourse.Mode.valueOf(o.get("mode").getAsString().toUpperCase(Locale.ROOT)), o.get("ordered").getAsBoolean(), o.get("seconds").getAsInt(), hoops);
    }

    private static Vec3 vec(JsonObject o, String x, String y, String z) { return new Vec3(o.get(x).getAsDouble(), o.get(y).getAsDouble(), o.get(z).getAsDouble()); }

    public void save(HoopCourse c) {
        JsonObject o = new JsonObject();
        o.addProperty("mode", c.mode().name().toLowerCase(Locale.ROOT));
        o.addProperty("ordered", c.ordered());
        o.addProperty("seconds", c.seconds());
        JsonArray a = new JsonArray();
        for (Hoop h : c.hoops()) {
            JsonObject j = new JsonObject();
            j.addProperty("dimension", h.dimension());
            j.addProperty("x", h.pos().x());
            j.addProperty("y", h.pos().y());
            j.addProperty("z", h.pos().z());
            j.addProperty("radius", h.radius());
            j.addProperty("nx", h.normal().x());
            j.addProperty("ny", h.normal().y());
            j.addProperty("nz", h.normal().z());
            j.addProperty("points", h.points());
            a.add(j);
        }
        o.add("hoops", a);
        write(file(c.id()), GSON.toJson(o));
    }

    /** Removes the course. Its records stay: they belong to the exact set of hoops, and count again if it comes back. */
    public void delete(String id) {
        try {
            Files.deleteIfExists(file(id));
        } catch (IOException e) {
            RaceLineMod.LOGGER.warn("[HOOP] could not delete {}: {}", file(id), e.toString());
        }
    }

    // ---------------------------------------------------------------- records

    public List<HoopRecords.Entry> records(String id) {
        List<HoopRecords.Entry> out = new ArrayList<>();
        Path f = recordFile(id);
        if (!Files.exists(f)) return out;
        try {
            for (JsonElement e : GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), JsonArray.class)) {
                JsonObject j = e.getAsJsonObject();
                List<Integer> splits = new ArrayList<>();
                for (JsonElement s : j.getAsJsonArray("splits")) splits.add(s.getAsInt());
                out.add(new HoopRecords.Entry(j.get("revision").getAsString(), j.get("name").getAsString(), j.get("uuid").getAsString(), j.get("value").getAsInt(),
                        j.get("ms").getAsInt(), j.get("how").getAsString(), j.get("date").getAsString(), splits));
            }
        } catch (IOException | RuntimeException e) {
            RaceLineMod.LOGGER.warn("[HOOP] could not read {}: {}", f, e.toString());
        }
        return out;
    }

    public void saveRecords(String id, List<HoopRecords.Entry> entries) {
        JsonArray a = new JsonArray();
        for (HoopRecords.Entry e : entries) {
            JsonObject j = new JsonObject();
            j.addProperty("revision", e.revision());
            j.addProperty("name", e.name());
            j.addProperty("uuid", e.uuid());
            j.addProperty("value", e.value());
            j.addProperty("ms", e.ms());
            j.addProperty("how", e.how());
            j.addProperty("date", e.date());
            JsonArray s = new JsonArray();
            for (int v : e.splits()) s.add(v);
            j.add("splits", s);
            a.add(j);
        }
        write(recordFile(id), GSON.toJson(a));
    }

    private static void write(Path f, String text) {
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            RaceLineMod.LOGGER.warn("[HOOP] could not write {}: {}", f, e.toString());
        }
    }
}
