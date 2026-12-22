package io.github.r41r41.raceline.world;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.world.mesh.TrackMesh;
import io.github.r41r41.raceline.world.mesh.TrackMesher;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WorldLayerTest {

    private static Track demo() {
        return DemoTracks.build("demo", new Vec3(100.5, 64.4, -20.5), new Vec3(0.3, 0.5, 1.0));
    }

    @Test
    void demoIsClosedAndSane() {
        Track t = demo();
        assertTrue(t.closed());
        assertTrue(t.length() > 300 && t.length() < 1500, "length " + t.length());
        assertTrue(t.nodes().size() > 50);
        // 閉じている: 終わり際の位置が始まりへ連続する
        Vec3 a = t.frameAt(0).pos(), b = t.frameAt(t.length() - 1e-6).pos();
        assertTrue(a.distance(b) < 0.01, "gap " + a.distance(b));
        // 接線も連続
        Vec3 ta = t.frameAt(0).t(), tb = t.frameAt(t.length() - 1e-6).t();
        assertTrue(ta.dot(tb) > 0.999, "tangent " + ta.dot(tb));
        // 始点は指定位置
        assertEquals(0, t.frameAt(0).pos().distance(new Vec3(100.5, 64.4, -20.5)), 1e-9);
    }

    @Test
    void demoHasAllFeatures() {
        Track t = demo();
        boolean upsideDown = false, wall = false;
        double maxY = -1e9, minY = 1e9;
        java.util.Set<io.github.r41r41.raceline.core.track.SurfaceType> surfaces = new java.util.HashSet<>();
        for (double s = 0; s < t.length(); s += 0.5) {
            Frame f = t.frameAt(s);
            if (f.n().y() < -0.7) upsideDown = true;
            if (Math.abs(f.n().y()) < 0.3) wall = true;
            maxY = Math.max(maxY, f.pos().y());
            minY = Math.min(minY, f.pos().y());
            surfaces.add(f.surface());
        }
        assertTrue(upsideDown, "loop needs an upside-down part");
        assertTrue(wall, "wall run needs a vertical part");
        assertTrue(maxY - minY > 20, "height range " + (maxY - minY));
        assertTrue(surfaces.size() >= 4, "surfaces " + surfaces);
    }

    @Test
    void jsonRoundTripIsExact() {
        Track t = demo();
        String json = TrackJson.write(t, "minecraft:overworld", true);
        TrackJson.Loaded l = TrackJson.read(json);
        assertEquals("minecraft:overworld", l.dimension());
        Track u = l.track();
        assertEquals(t.id(), u.id());
        assertEquals(t.closed(), u.closed());
        assertEquals(t.nodes().size(), u.nodes().size());
        for (int i = 0; i < t.nodes().size(); i++) assertEquals(t.nodes().get(i), u.nodes().get(i));
        assertEquals(t.length(), u.length(), 0.0);
        // compact も同じ
        assertEquals(t.length(), TrackJson.read(TrackJson.write(t, null, false)).track().length(), 0.0);
    }

    @Test
    void jsonRejectsGarbage() {
        assertThrows(IllegalArgumentException.class, () -> TrackJson.read("not json"));
        assertThrows(IllegalArgumentException.class, () -> TrackJson.read("{}"));
        assertThrows(IllegalArgumentException.class, () -> TrackJson.read("{\"id\":\"a\",\"nodes\":[]}"));
    }

    @Test
    void meshCoversTrackBothSides() {
        Track t = demo();
        TrackMesh m = TrackMesher.build(t);
        assertTrue(m.stationCount > 300);
        assertTrue(m.quadCount > 2000, "quads " + m.quadCount);
        // 全ての面の頂点の断面番号が範囲内、法線が単位長
        for (TrackMesh.Section s : m.sections) {
            assertTrue(s.radius > 0);
            for (TrackMesh.Batch b : s.batches) {
                for (int q = 0; q < b.quads; q++) {
                    double nl = Math.sqrt(sq(b.nrm[q * 3]) + sq(b.nrm[q * 3 + 1]) + sq(b.nrm[q * 3 + 2]));
                    assertEquals(1.0, nl, 1e-3);
                    for (int v = 0; v < 4; v++) {
                        int st = b.st[q * 4 + v];
                        assertTrue(st >= 0 && st < m.stationCount);
                        // 頂点は区間の球の中
                        double x = s.ox + b.pos[(q * 4 + v) * 3], y = s.oy + b.pos[(q * 4 + v) * 3 + 1], z = s.oz + b.pos[(q * 4 + v) * 3 + 2];
                        assertTrue(Math.sqrt(sq(x - s.cx) + sq(y - s.cy) + sq(z - s.cz)) <= s.radius + 1e-3);
                    }
                }
            }
        }
        // 上向きの面と下向きの面が両方ある（板の両面）。直線部（path の始め）の面で確かめる
        int up = 0, down = 0;
        TrackMesh.Section first = m.sections[0];
        for (TrackMesh.Batch b : first.batches) {
            for (int q = 0; q < b.quads; q++) {
                if (b.nrm[q * 3 + 1] > 0.9) up++;
                if (b.nrm[q * 3 + 1] < -0.9) down++;
            }
        }
        assertTrue(up > 0 && down > 0, "up " + up + " down " + down);
    }

    @Test
    void meshFrontFacesPointAwayFromSlabCenter() {
        // 板の外側を向いている: 表の面の法線は道の上向き、裏は下向き（頂点の並びと法線が合っている）
        Track t = demo();
        TrackMesh m = TrackMesher.build(t);
        int wrong = 0, total = 0;
        for (TrackMesh.Section s : m.sections) for (TrackMesh.Batch b : s.batches) for (int q = 0; q < b.quads; q++) {
            // 頂点の並びから巻き方向の法線を計算し、保存した法線と同じ向きか
            double[][] p = new double[4][3];
            for (int v = 0; v < 4; v++) for (int k = 0; k < 3; k++) p[v][k] = b.pos[(q * 4 + v) * 3 + k];
            double[] d1 = {p[2][0] - p[0][0], p[2][1] - p[0][1], p[2][2] - p[0][2]};
            double[] d2 = {p[3][0] - p[1][0], p[3][1] - p[1][1], p[3][2] - p[1][2]};
            double cx = d1[1] * d2[2] - d1[2] * d2[1], cy = d1[2] * d2[0] - d1[0] * d2[2], cz = d1[0] * d2[1] - d1[1] * d2[0];
            double dot = cx * b.nrm[q * 3] + cy * b.nrm[q * 3 + 1] + cz * b.nrm[q * 3 + 2];
            total++;
            if (dot <= 0) wrong++;
        }
        assertEquals(0, wrong, "wrongly wound " + wrong + " / " + total);
    }

    private static double sq(double x) { return x * x; }

    @Test
    void langKeysMatchBetweenLanguages() throws Exception {
        var gson = new com.google.gson.Gson();
        java.util.Map<String, String> en = lang(gson, "en_us"), ja = lang(gson, "ja_jp");
        for (var e : en.entrySet()) {
            if (!e.getKey().startsWith("raceline.world.")) continue;
            assertTrue(ja.containsKey(e.getKey()), "ja_jp is missing " + e.getKey());
            assertEquals(placeholders(e.getValue()), placeholders(ja.get(e.getKey())), "placeholders differ in " + e.getKey());
        }
        for (String k : ja.keySet()) {
            if (k.startsWith("raceline.world.")) assertTrue(en.containsKey(k), "en_us is missing " + k);
        }
        assertTrue(en.keySet().stream().filter(k -> k.startsWith("raceline.world.cmd.")).count() >= 15);
    }

    @SuppressWarnings("unchecked")
    private static java.util.Map<String, String> lang(com.google.gson.Gson gson, String name) throws Exception {
        try (var in = WorldLayerTest.class.getResourceAsStream("/assets/raceline/lang/" + name + ".json")) {
            assertNotNull(in, name);
            return gson.fromJson(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8), java.util.Map.class);
        }
    }

    private static long placeholders(String s) {
        return java.util.regex.Pattern.compile("%s").matcher(s).results().count();
    }
}
