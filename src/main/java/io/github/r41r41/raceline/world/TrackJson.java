package io.github.r41r41.raceline.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Rails;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;

import java.util.ArrayList;
import java.util.List;

/**
 * 道と JSON の相互変換（Minecraft に頼らない）。ワールドへの保存・export・import・サーバーからの送信で同じ形式を使う。
 *
 * <pre>
 * { "format": 1, "id": "test1", "dimension": "minecraft:overworld", "closed": true,
 *   "nodes": [ { "pos":[x,y,z], "hIn":[..]|無し, "hOut":[..]|無し, "up":[..], "width":8.0, "surface":"ICE", "rails":"BOTH"|無し(= BOTH) } ],
 *   "junctions": [ { "s":12.5, "targetTrack":"b", "targetS":0.0, "viaPortal":false, "portalId":無し, "targetDimension":無し(= 同じ) } ] }
 * </pre>
 * 数は double をそのまま書く（読み戻すと同じ値になる）。
 */
public final class TrackJson {
    public static final int FORMAT = 1;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Gson COMPACT = new GsonBuilder().create();

    private TrackJson() {}

    /** 読んだ結果。dimension は書かれていなければ null。 */
    public record Loaded(Track track, String dimension) {}

    public static String write(Track track, String dimension, boolean pretty) {
        return (pretty ? GSON : COMPACT).toJson(toJson(track, dimension));
    }

    public static JsonObject toJson(Track track, String dimension) {
        JsonObject o = new JsonObject();
        o.addProperty("format", FORMAT);
        o.addProperty("id", track.id());
        if (dimension != null) o.addProperty("dimension", dimension);
        o.addProperty("closed", track.closed());
        JsonArray nodes = new JsonArray();
        for (Track.Node n : track.nodes()) {
            JsonObject j = new JsonObject();
            j.add("pos", vec(n.pos()));
            if (n.hIn() != null) j.add("hIn", vec(n.hIn()));
            if (n.hOut() != null) j.add("hOut", vec(n.hOut()));
            j.add("up", vec(n.up()));
            j.addProperty("width", n.width());
            j.addProperty("surface", n.surface().name());
            if (n.rails() != Rails.BOTH) j.addProperty("rails", n.rails().name()); // 旧の JSON は rails 無し = BOTH
            nodes.add(j);
        }
        o.add("nodes", nodes);
        JsonArray junctions = new JsonArray();
        for (Track.Junction jn : track.junctions()) {
            JsonObject j = new JsonObject();
            j.addProperty("s", jn.s());
            j.addProperty("targetTrack", jn.targetTrack());
            j.addProperty("targetS", jn.targetS());
            j.addProperty("viaPortal", jn.viaPortal());
            if (jn.portalId() != null) j.addProperty("portalId", jn.portalId());
            if (jn.targetDimension() != null) j.addProperty("targetDimension", jn.targetDimension()); // 旧の JSON は無し = 同じディメンション
            junctions.add(j);
        }
        o.add("junctions", junctions);
        return o;
    }

    /** 壊れた入力は {@link IllegalArgumentException}（道の条件を満たさない時も含む）。 */
    public static Loaded read(String json) {
        try {
            JsonElement root = com.google.gson.JsonParser.parseString(json);
            if (!root.isJsonObject()) throw new IllegalArgumentException("JSON の最上位がオブジェクトではない");
            return fromJson(root.getAsJsonObject());
        } catch (JsonParseException | IllegalStateException | ClassCastException | NullPointerException | IndexOutOfBoundsException e) {
            throw new IllegalArgumentException("道の JSON を読めない: " + e.getMessage(), e);
        }
    }

    public static Loaded fromJson(JsonObject o) {
        int format = o.has("format") ? o.get("format").getAsInt() : 1;
        if (format > FORMAT) throw new IllegalArgumentException("新しすぎる形式: " + format);
        String id = o.get("id").getAsString();
        boolean closed = o.has("closed") && o.get("closed").getAsBoolean();
        List<Track.Node> nodes = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("nodes")) {
            JsonObject j = e.getAsJsonObject();
            nodes.add(new Track.Node(
                    vec(j.getAsJsonArray("pos")),
                    j.has("hIn") && !j.get("hIn").isJsonNull() ? vec(j.getAsJsonArray("hIn")) : null,
                    j.has("hOut") && !j.get("hOut").isJsonNull() ? vec(j.getAsJsonArray("hOut")) : null,
                    vec(j.getAsJsonArray("up")),
                    j.get("width").getAsDouble(),
                    SurfaceType.valueOf(j.get("surface").getAsString()),
                    j.has("rails") && !j.get("rails").isJsonNull() ? Rails.valueOf(j.get("rails").getAsString()) : Rails.BOTH));
        }
        List<Track.Junction> junctions = new ArrayList<>();
        if (o.has("junctions")) {
            for (JsonElement e : o.getAsJsonArray("junctions")) {
                JsonObject j = e.getAsJsonObject();
                junctions.add(new Track.Junction(
                        j.get("s").getAsDouble(),
                        j.get("targetTrack").getAsString(),
                        j.get("targetS").getAsDouble(),
                        j.has("viaPortal") && j.get("viaPortal").getAsBoolean(),
                        j.has("portalId") && !j.get("portalId").isJsonNull() ? j.get("portalId").getAsString() : null,
                        j.has("targetDimension") && !j.get("targetDimension").isJsonNull() ? j.get("targetDimension").getAsString() : null));
            }
        }
        String dim = o.has("dimension") && !o.get("dimension").isJsonNull() ? o.get("dimension").getAsString() : null;
        return new Loaded(new Track(id, closed, nodes, junctions), dim);
    }

    private static JsonArray vec(Vec3 v) {
        JsonArray a = new JsonArray();
        a.add(v.x());
        a.add(v.y());
        a.add(v.z());
        return a;
    }

    private static Vec3 vec(JsonArray a) {
        if (a.size() != 3) throw new IllegalArgumentException("ベクトルは 3 要素");
        Vec3 v = new Vec3(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble());
        if (!v.isFinite()) throw new IllegalArgumentException("有限でない数");
        return v;
    }
}
