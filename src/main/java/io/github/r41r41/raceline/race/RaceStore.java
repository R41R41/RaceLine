package io.github.r41r41.raceline.race;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.race.logic.GatePlan;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * What the race layer keeps in the world ({@code raceline/race/}): top-10 records per track, each player's best-lap ghost,
 * and the free gates (rings) of a track.
 *
 * <pre>
 *   records/&lt;track&gt;.json   { "shapes": [newest first], "laps": [ {name, uuid, ms, laps, vehicle, date, shape} ], "races": [ ... ] }
 *   ghosts/&lt;track&gt;/&lt;shape&gt;/&lt;uuid&gt;.bin    int magic, int lapMs, int samples, then samples x 7 floats (x y z, quaternion w x y z)
 *   gates/&lt;track&gt;.json            [ {x,y,z,radius,nx,ny,nz,lapPos} ]
 * </pre>
 * The dimension is part of the file name of tracks that are not in the overworld ("track@dim").
 *
 * <p>Records and ghosts carry the shape of the course they were made on ({@code CourseShape}); only those of the shape the course
 * has now count, the {@link #SHAPES} newest shapes are kept. Ten places per group, one per player: race times per lap count and
 * vehicle, lap times per vehicle. Files from before shapes (entries without one, ghosts directly in the track's folder) are given
 * the shape the course has when they are first read ({@link #adopt}).
 */
public final class RaceStore {
    public static final int TOP = 10;
    public static final int SHAPES = 5;
    private static final int GHOST_MAGIC = 0x52474831; // "RGH1"
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String[] LISTS = {"laps", "races"};
    /** The shape of leftovers of a removed road: no course has it. */
    private static final String GONE = "gone";

    public record Entry(String name, String uuid, int ms, int laps, String vehicle, String date, String shape) {
        /** Without a shape: as written by older versions. */
        public Entry(String name, String uuid, int ms, int laps, String vehicle, String date) {
            this(name, uuid, ms, laps, vehicle, date, "");
        }

        Entry withShape(String s) { return new Entry(name, uuid, ms, laps, vehicle, date, s); }
    }

    /** The places of one group; {@code laps} is 0 for lap times. */
    public record Group(String vehicle, int laps, List<Entry> entries) {}

    /** One record file. */
    private static final class Book {
        final List<String> shapes = new ArrayList<>();
        final Map<String, List<Entry>> lists = new LinkedHashMap<>();
        /** The file is there but is not what we write: set aside before it is written again. */
        boolean broken;
        /** The file could not be read at all: leave it alone. */
        boolean unreadable;

        Book() {
            for (String l : LISTS) lists.put(l, new ArrayList<>());
        }
    }

    private final Path root;

    public RaceStore(Path root) { this.root = root; }

    public Path root() { return root; }

    private static String key(String dim, String track) {
        String d = dim.equals("minecraft:overworld") ? "" : "@" + dim.replace(':', '_').replaceAll("[^A-Za-z0-9_.\\-]", "_");
        return track + d;
    }

    // ---------------------------------------------------------------- records

    private Path recordFile(String dim, String track) { return root.resolve("records").resolve(key(dim, track) + ".json"); }

    private Book load(Path f) {
        Book b = new Book();
        if (!Files.exists(f)) return b;
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(f);
        } catch (IOException e) {
            RaceLineMod.LOGGER.warn("[RACE] could not read records {}: {}", f, e.toString());
            b.unreadable = true;
            return b;
        }
        try {
            JsonObject o = GSON.fromJson(new String(bytes, StandardCharsets.UTF_8), JsonObject.class);
            if (o.has("shapes")) for (var e : o.getAsJsonArray("shapes")) b.shapes.add(e.getAsString());
            for (String l : LISTS) {
                if (!o.has(l)) continue;
                for (var e : o.getAsJsonArray(l)) {
                    JsonObject j = e.getAsJsonObject();
                    b.lists.get(l).add(new Entry(j.get("name").getAsString(), j.get("uuid").getAsString(), j.get("ms").getAsInt(),
                            j.get("laps").getAsInt(), j.get("vehicle").getAsString(), j.get("date").getAsString(),
                            j.has("shape") ? j.get("shape").getAsString() : ""));
                }
            }
        } catch (RuntimeException e) {
            RaceLineMod.LOGGER.warn("[RACE] broken records {}: {}", f, e.toString());
            Book empty = new Book();
            empty.broken = true;
            return empty;
        }
        return b;
    }

    private void save(Path f, Book b) {
        if (b.unreadable || b.broken && !setAside(f, ".broken")) return;
        b.broken = false;
        JsonObject o = new JsonObject();
        JsonArray shapes = new JsonArray();
        b.shapes.forEach(shapes::add);
        o.add("shapes", shapes);
        for (String l : LISTS) {
            JsonArray a = new JsonArray();
            for (Entry x : b.lists.get(l)) {
                JsonObject j = new JsonObject();
                j.addProperty("name", x.name());
                j.addProperty("uuid", x.uuid());
                j.addProperty("ms", x.ms());
                j.addProperty("laps", x.laps());
                j.addProperty("vehicle", x.vehicle());
                j.addProperty("date", x.date());
                if (!x.shape().isEmpty()) j.addProperty("shape", x.shape());
                a.add(j);
            }
            o.add(l, a);
        }
        writeAtomic(f, GSON.toJson(o).getBytes(StandardCharsets.UTF_8));
    }

    /** Every entry of a list ("laps" or "races"), whatever its group and shape. */
    public synchronized List<Entry> read(String dim, String track, String list) {
        return new ArrayList<>(load(recordFile(dim, track)).lists.get(list));
    }

    /** The groups of a list for the course as it is now ({@code shape}; null: there is no course, nothing counts). */
    public synchronized List<Group> groups(String dim, String track, String list, String shape) {
        List<Group> out = new ArrayList<>();
        if (shape == null) return out;
        adopt(dim, track, shape);
        List<Entry> es = read(dim, track, list);
        es.removeIf(e -> !e.shape().equals(shape));
        es.sort(Comparator.comparingInt((Entry e) -> list.equals("laps") ? 0 : e.laps()).thenComparing(Entry::vehicle).thenComparingInt(Entry::ms));
        for (Entry e : es) {
            int laps = list.equals("laps") ? 0 : e.laps();
            Group g = out.isEmpty() ? null : out.get(out.size() - 1);
            if (g == null || g.laps() != laps || !g.vehicle().equals(e.vehicle())) out.add(g = new Group(e.vehicle(), laps, new ArrayList<>()));
            g.entries().add(e);
        }
        return out;
    }

    private static boolean sameGroup(String list, Entry a, Entry b) {
        return a.shape().equals(b.shape()) && a.vehicle().equals(b.vehicle()) && (list.equals("laps") || a.laps() == b.laps());
    }

    /** Puts an entry into its group: the better one per player, top 10. Returns the 1-based place in the group or 0. */
    private static int insert(List<Entry> all, String list, Entry e) {
        List<Entry> group = new ArrayList<>();
        for (Entry x : all) if (sameGroup(list, x, e)) group.add(x);
        Entry same = null;
        for (Entry x : group) if (x.uuid().equals(e.uuid())) same = x;
        if (same != null) {
            if (same.ms() <= e.ms()) return 0;
            group.remove(same);
        }
        group.add(e);
        group.sort(Comparator.comparingInt(Entry::ms));
        while (group.size() > TOP) group.remove(group.size() - 1);
        int place = group.indexOf(e) + 1;
        if (place == 0) return 0;
        all.removeIf(x -> sameGroup(list, x, e));
        all.addAll(group);
        all.sort(Comparator.comparingInt(Entry::ms));
        return place;
    }

    /** Adds a result to the list ("laps" or "races"). Returns the 1-based place in its group or 0 if it did not make it. */
    public synchronized int addRecord(String dim, String track, String list, Entry e) {
        adopt(dim, track, e.shape());
        Path f = recordFile(dim, track);
        Book b = load(f);
        int place = insert(b.lists.get(list), list, e);
        if (place == 0) return 0;
        newest(b, dim, track, e.shape());
        save(f, b);
        return place;
    }

    /** This shape has just been used: it goes to the front, and what is beyond the {@link #SHAPES} newest is dropped. */
    private void newest(Book b, String dim, String track, String shape) {
        if (shape.isEmpty()) return;
        b.shapes.remove(shape);
        b.shapes.add(0, shape);
        trim(b, dim, track);
    }

    private void trim(Book b, String dim, String track) {
        while (b.shapes.size() > SHAPES) {
            String old = b.shapes.remove(b.shapes.size() - 1);
            for (List<Entry> l : b.lists.values()) l.removeIf(x -> x.shape().equals(old));
            deleteTree(ghostDir(dim, track).resolve(old));
        }
    }

    /** Records and ghosts without a shape (from an older version) are those of the course as it is now. */
    public synchronized void adopt(String dim, String track, String shape) {
        if (shape == null || shape.isEmpty()) return;
        Path f = recordFile(dim, track);
        Book b = load(f);
        boolean changed = false;
        for (List<Entry> l : b.lists.values()) {
            for (int i = 0; i < l.size(); i++) {
                if (!l.get(i).shape().isEmpty()) continue;
                l.set(i, l.get(i).withShape(shape));
                changed = true;
            }
        }
        changed |= stampGhosts(ghostDir(dim, track), shape);
        if (!changed || b.broken) return;
        if (!b.shapes.contains(shape)) b.shapes.add(shape);
        trim(b, dim, track);
        save(f, b);
    }

    // ---------------------------------------------------------------- rename

    /** A road got a new name: its records, ghosts and gates go with it. */
    public synchronized void rename(String dim, String from, String to) {
        if (from.equals(to)) return;
        // out of the way first: on a file system that ignores case, "Abc" and "abc" are the same files
        Path records = setAsideAs(recordFile(dim, from), ".moving");
        Path ghosts = setAsideAs(ghostDir(dim, from), ".moving");
        Path gates = setAsideAs(gateFile(dim, from), ".moving");
        // what a removed road of the new name has left behind must not pass for this one's
        stampGhosts(ghostDir(dim, to), GONE);
        Path target = recordFile(dim, to);
        Book there = load(target);
        boolean leftover = false;
        for (List<Entry> l : there.lists.values()) {
            for (int i = 0; i < l.size(); i++) {
                if (!l.get(i).shape().isEmpty()) continue;
                l.set(i, l.get(i).withShape(GONE));
                leftover = true;
            }
        }
        if (records != null) {
            Book mine = load(records);
            if (mine.broken || mine.unreadable) {
                setAsideTo(records, target, ".broken");
            } else {
                for (String s : there.shapes) if (!mine.shapes.contains(s)) mine.shapes.add(s);
                for (String l : LISTS) for (Entry e : there.lists.get(l)) insert(mine.lists.get(l), l, e);
                if (there.broken && !setAside(target, ".broken")) return;
                trim(mine, dim, to);
                save(target, mine);
                delete(records);
            }
        } else if (leftover) save(target, there);
        if (ghosts != null) moveGhosts(ghosts, ghostDir(dim, to));
        Path gateTarget = gateFile(dim, to);
        if (Files.exists(gateTarget)) setAside(gateTarget, ".old");
        if (gates != null) move(gates, gateTarget);
    }

    private void moveGhosts(Path from, Path to) {
        for (Path p : list(from)) {
            Path q = to.resolve(p.getFileName().toString());
            if (Files.isDirectory(p)) moveGhosts(p, q);
            else {
                Ghost a = parseGhost(p), b = parseGhost(q);
                if (a != null && (b == null || a.lapMs() < b.lapMs())) move(p, q);
                else delete(p);
            }
        }
        delete(from);
    }

    // ---------------------------------------------------------------- ghosts

    public record Ghost(int lapMs, float[] data) {
        public int samples() { return data.length / 7; }
    }

    private Path ghostDir(String dim, String track) { return root.resolve("ghosts").resolve(key(dim, track)); }

    /** Moves the ghosts lying directly in the track's folder (older versions) into the folder of a shape. */
    private boolean stampGhosts(Path dir, String shape) {
        boolean any = false;
        for (Path p : list(dir)) {
            String n = p.getFileName().toString();
            if (!n.endsWith(".bin") || !Files.isRegularFile(p)) continue;
            move(p, dir.resolve(shape).resolve(n));
            any = true;
        }
        return any;
    }

    private static Ghost parseGhost(Path f) {
        if (!Files.exists(f)) return null;
        try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(f)))) {
            if (in.readInt() != GHOST_MAGIC) return null;
            int ms = in.readInt();
            int n = in.readInt();
            if (n < 2 || n > 200_000) return null;
            float[] d = new float[n * 7];
            for (int i = 0; i < d.length; i++) d[i] = in.readFloat();
            return new Ghost(ms, d);
        } catch (IOException e) {
            RaceLineMod.LOGGER.warn("[RACE] could not read ghost {}: {}", f, e.toString());
            return null;
        }
    }

    public synchronized Ghost readGhost(String dim, String track, String shape, UUID id) {
        adopt(dim, track, shape);
        return parseGhost(ghostDir(dim, track).resolve(shape).resolve(id + ".bin"));
    }

    public synchronized void writeGhost(String dim, String track, String shape, UUID id, Ghost g) {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream(g.data().length * 4 + 12);
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeInt(GHOST_MAGIC);
            out.writeInt(g.lapMs());
            out.writeInt(g.samples());
            for (float v : g.data()) out.writeFloat(v);
        } catch (IOException e) {
            return;
        }
        adopt(dim, track, shape);
        Path f = recordFile(dim, track);
        Book b = load(f);
        if (b.shapes.isEmpty() || !b.shapes.get(0).equals(shape)) {
            newest(b, dim, track, shape);
            save(f, b);
        }
        writeAtomic(ghostDir(dim, track).resolve(shape).resolve(id + ".bin"), bos.toByteArray());
    }

    // ---------------------------------------------------------------- free gates

    private Path gateFile(String dim, String track) { return root.resolve("gates").resolve(key(dim, track) + ".json"); }

    public synchronized List<GatePlan.Ring> readRings(String dim, String track) {
        List<GatePlan.Ring> out = new ArrayList<>();
        Path f = gateFile(dim, track);
        try {
            if (!Files.exists(f)) return out;
            JsonArray a = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), JsonArray.class);
            for (var e : a) {
                JsonObject j = e.getAsJsonObject();
                out.add(new GatePlan.Ring(j.get("x").getAsDouble(), j.get("y").getAsDouble(), j.get("z").getAsDouble(),
                        j.get("radius").getAsDouble(), j.get("nx").getAsDouble(), j.get("ny").getAsDouble(), j.get("nz").getAsDouble(),
                        j.get("lapPos").getAsDouble()));
            }
        } catch (IOException | RuntimeException e) {
            RaceLineMod.LOGGER.warn("[RACE] could not read gates {}: {}", f, e.toString());
        }
        return out;
    }

    public synchronized void writeRings(String dim, String track, List<GatePlan.Ring> rings) {
        JsonArray a = new JsonArray();
        for (GatePlan.Ring r : rings) {
            JsonObject j = new JsonObject();
            j.addProperty("x", r.x());
            j.addProperty("y", r.y());
            j.addProperty("z", r.z());
            j.addProperty("radius", r.radius());
            j.addProperty("nx", r.nx());
            j.addProperty("ny", r.ny());
            j.addProperty("nz", r.nz());
            j.addProperty("lapPos", r.lapPos());
            a.add(j);
        }
        writeAtomic(gateFile(dim, track), GSON.toJson(a).getBytes(StandardCharsets.UTF_8));
    }

    // ---------------------------------------------------------------- io

    private static List<Path> list(Path dir) {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            return s.toList();
        } catch (IOException e) {
            RaceLineMod.LOGGER.warn("[RACE] could not list {}: {}", dir, e.toString());
            return List.of();
        }
    }

    private static void delete(Path f) {
        try {
            Files.deleteIfExists(f);
        } catch (IOException e) {
            RaceLineMod.LOGGER.warn("[RACE] could not delete {}: {}", f, e.toString());
        }
    }

    private static void deleteTree(Path dir) {
        for (Path p : list(dir)) deleteTree(p);
        delete(dir);
    }

    private static boolean move(Path from, Path to) {
        try {
            Files.createDirectories(to.getParent());
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            RaceLineMod.LOGGER.warn("[RACE] could not move {} to {}: {}", from, to, e.toString());
            return false;
        }
    }

    /** Moves {@code from} next to {@code name} under a name with the suffix that is still free. Returns the new path or null. */
    private static Path setAsideTo(Path from, Path name, String suffix) {
        Path to = name.resolveSibling(name.getFileName() + suffix);
        for (int i = 2; Files.exists(to); i++) to = name.resolveSibling(name.getFileName() + suffix + i);
        return move(from, to) ? to : null;
    }

    private static boolean setAside(Path f, String suffix) { return setAsideTo(f, f, suffix) != null; }

    private static Path setAsideAs(Path f, String suffix) { return Files.exists(f) ? setAsideTo(f, f, suffix) : null; }

    private static void writeAtomic(Path f, byte[] bytes) {
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.write(tmp, bytes);
            try {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            RaceLineMod.LOGGER.warn("[RACE] could not write {}: {}", f, e.toString());
        }
    }
}
