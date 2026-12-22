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
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * What the race layer keeps in the world ({@code raceline/race/}): top-10 records per track, each player's best-lap ghost,
 * and the free gates (rings) of a track.
 *
 * <pre>
 *   records/&lt;track&gt;.json          { "laps": [ {name, uuid, ms, laps, vehicle, date} ], "races": [ ... ] }  (10 each, one per player)
 *   ghosts/&lt;track&gt;/&lt;uuid&gt;.bin    int magic, int lapMs, int samples, then samples x 7 floats (x y z, quaternion w x y z)
 *   gates/&lt;track&gt;.json            [ {x,y,z,radius,nx,ny,nz,lapPos} ]
 * </pre>
 * The dimension is part of the file name of tracks that are not in the overworld ("track@dim").
 */
public final class RaceStore {
    public static final int TOP = 10;
    private static final int GHOST_MAGIC = 0x52474831; // "RGH1"
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public record Entry(String name, String uuid, int ms, int laps, String vehicle, String date) {}

    private final Path root;

    public RaceStore(Path root) { this.root = root; }

    public Path root() { return root; }

    private static String key(String dim, String track) {
        String d = dim.equals("minecraft:overworld") ? "" : "@" + dim.replace(':', '_').replaceAll("[^A-Za-z0-9_.\\-]", "_");
        return track + d;
    }

    // ---------------------------------------------------------------- records

    private Path recordFile(String dim, String track) { return root.resolve("records").resolve(key(dim, track) + ".json"); }

    public synchronized List<Entry> read(String dim, String track, String list) {
        List<Entry> out = new ArrayList<>();
        Path f = recordFile(dim, track);
        try {
            if (!Files.exists(f)) return out;
            JsonObject o = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), JsonObject.class);
            JsonArray a = o != null && o.has(list) ? o.getAsJsonArray(list) : new JsonArray();
            for (var e : a) {
                JsonObject j = e.getAsJsonObject();
                out.add(new Entry(j.get("name").getAsString(), j.get("uuid").getAsString(), j.get("ms").getAsInt(),
                        j.get("laps").getAsInt(), j.get("vehicle").getAsString(), j.get("date").getAsString()));
            }
        } catch (IOException | RuntimeException e) {
            RaceLineMod.LOGGER.warn("[RACE] could not read records {}: {}", f, e.toString());
        }
        return out;
    }

    /** Adds a result to the list ("laps" or "races"), keeps the best per player, top 10. Returns the 1-based place or 0 if it did not make it. */
    public synchronized int addRecord(String dim, String track, String list, Entry e) {
        List<Entry> all = new ArrayList<>(read(dim, track, list));
        // one entry per player (and per lap count for race times); keep the better one
        Entry same = null;
        for (Entry x : all) if (x.uuid().equals(e.uuid()) && (list.equals("laps") || x.laps() == e.laps())) same = x;
        if (same != null) {
            if (same.ms() <= e.ms()) return 0;
            all.remove(same);
        }
        all.add(e);
        all.sort(Comparator.comparingInt(Entry::ms));
        while (all.size() > TOP) all.remove(all.size() - 1);
        int place = all.indexOf(e) + 1;
        if (place == 0) return 0;
        JsonObject o = new JsonObject();
        for (String l : new String[]{"laps", "races"}) {
            List<Entry> src = l.equals(list) ? all : read(dim, track, l);
            JsonArray a = new JsonArray();
            for (Entry x : src) {
                JsonObject j = new JsonObject();
                j.addProperty("name", x.name());
                j.addProperty("uuid", x.uuid());
                j.addProperty("ms", x.ms());
                j.addProperty("laps", x.laps());
                j.addProperty("vehicle", x.vehicle());
                j.addProperty("date", x.date());
                a.add(j);
            }
            o.add(l, a);
        }
        writeAtomic(recordFile(dim, track), GSON.toJson(o).getBytes(StandardCharsets.UTF_8));
        return place;
    }

    // ---------------------------------------------------------------- ghosts

    public record Ghost(int lapMs, float[] data) {
        public int samples() { return data.length / 7; }
    }

    private Path ghostFile(String dim, String track, UUID id) { return root.resolve("ghosts").resolve(key(dim, track)).resolve(id + ".bin"); }

    public synchronized Ghost readGhost(String dim, String track, UUID id) {
        Path f = ghostFile(dim, track, id);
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

    public synchronized void writeGhost(String dim, String track, UUID id, Ghost g) {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream(g.data().length * 4 + 12);
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeInt(GHOST_MAGIC);
            out.writeInt(g.lapMs());
            out.writeInt(g.samples());
            for (float v : g.data()) out.writeFloat(v);
        } catch (IOException e) {
            return;
        }
        writeAtomic(ghostFile(dim, track, id), bos.toByteArray());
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
