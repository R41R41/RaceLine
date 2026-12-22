package io.github.r41r41.raceline.client.world;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.world.TrackJson;
import io.github.r41r41.raceline.world.TrackListener;
import io.github.r41r41.raceline.world.TrackLookup;
import io.github.r41r41.raceline.world.TrackSyncPayload;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 手元（クライアント）が持つ道の写し。サーバーから届いた {@link TrackSyncPayload} を組み立てる。
 * 読む側は {@link TrackLookup}（どのスレッドでもよい）。変更はゲームのスレッドだけで行う。
 */
final class ClientTracks implements TrackLookup {
    /** 1 本の道の最大の部分数（24 KiB × 512 = 12 MiB）。 */
    private static final int MAX_PARTS = 512;

    private final Map<String, Map<String, Track>> byDimension = new ConcurrentHashMap<>();
    /** 最後に確定した道の gzip（同じ物がもう一度届いた時に作り直さないため）。 */
    private final Map<String, byte[]> lastGz = new HashMap<>();
    private final Map<String, Partial> partials = new HashMap<>();
    final List<TrackListener> listeners = new CopyOnWriteArrayList<>();

    private static final class Partial {
        final int parts;
        final byte[][] data;
        int received;

        Partial(int parts) { this.parts = parts; this.data = new byte[parts][]; }
    }

    @Override
    public Collection<Track> tracks(String dimension) {
        Map<String, Track> m = byDimension.get(dimension);
        return m == null ? List.of() : Collections.unmodifiableCollection(new ArrayList<>(m.values()));
    }

    @Override
    public Track get(String dimension, String trackId) {
        Map<String, Track> m = byDimension.get(dimension);
        return m == null ? null : m.get(trackId);
    }

    void clear() {
        for (var e : new ArrayList<>(byDimension.entrySet())) {
            for (Track t : new ArrayList<>(e.getValue().values())) notify(e.getKey(), t.id(), TrackListener.Change.REMOVED, t);
        }
        byDimension.clear();
        lastGz.clear();
        partials.clear();
    }

    void handle(TrackSyncPayload p) {
        switch (p.op()) {
            case TrackSyncPayload.OP_RESET -> reset(p.dimension(), new String(p.data(), StandardCharsets.UTF_8));
            case TrackSyncPayload.OP_REMOVE -> remove(p.dimension(), p.trackId());
            case TrackSyncPayload.OP_TRACK -> part(p);
            default -> RaceLineMod.LOGGER.warn("知らない op: {}", p.op());
        }
    }

    /** そのディメンションの道のうち、これから送られてくる名前に無い物を消す（同じ物は残して、作り直しを避ける）。 */
    private void reset(String dim, String idsText) {
        Set<String> keep = new HashSet<>();
        for (String s : idsText.split("\n")) if (!s.isEmpty()) keep.add(s);
        Map<String, Track> m = byDimension.get(dim);
        if (m == null) return;
        for (Track t : new ArrayList<>(m.values())) {
            if (!keep.contains(t.id())) remove(dim, t.id());
        }
    }

    private void remove(String dim, String id) {
        Map<String, Track> m = byDimension.get(dim);
        Track old = m == null ? null : m.remove(id);
        lastGz.remove(dim + "|" + id);
        if (old != null) notify(dim, id, TrackListener.Change.REMOVED, old);
    }

    private void part(TrackSyncPayload p) {
        String key = p.dimension() + "|" + p.trackId();
        if (p.parts() < 1 || p.parts() > MAX_PARTS || p.part() < 0 || p.part() >= p.parts()) {
            RaceLineMod.LOGGER.warn("道の包みの番号が不正: {} {}/{}", key, p.part(), p.parts());
            return;
        }
        Partial pa = partials.get(key);
        if (p.part() == 0 || pa == null || pa.parts != p.parts()) {
            if (p.part() != 0) return; // 先頭を受け取っていない
            pa = new Partial(p.parts());
            partials.put(key, pa);
        }
        if (pa.data[p.part()] == null) pa.received++;
        pa.data[p.part()] = p.data();
        if (pa.received < pa.parts) return;
        partials.remove(key);
        int total = 0;
        for (byte[] d : pa.data) total += d.length;
        byte[] gz = new byte[total];
        int off = 0;
        for (byte[] d : pa.data) {
            System.arraycopy(d, 0, gz, off, d.length);
            off += d.length;
        }
        byte[] prev = lastGz.get(key);
        if (prev != null && Arrays.equals(prev, gz) && get(p.dimension(), p.trackId()) != null) return; // 変わっていない
        Track t;
        try {
            t = TrackJson.read(new String(gunzip(gz), StandardCharsets.UTF_8)).track();
        } catch (IOException | IllegalArgumentException e) {
            RaceLineMod.LOGGER.warn("届いた道を読めない: {} ({})", key, e.getMessage());
            return;
        }
        if (!t.id().equals(p.trackId())) {
            RaceLineMod.LOGGER.warn("届いた道の名前が違う: {} != {}", t.id(), p.trackId());
            return;
        }
        Map<String, Track> m = byDimension.computeIfAbsent(p.dimension(), d -> new ConcurrentHashMap<>());
        Track old = m.put(t.id(), t);
        lastGz.put(key, gz);
        notify(p.dimension(), t.id(), old == null ? TrackListener.Change.ADDED : TrackListener.Change.CHANGED, t);
    }

    private static byte[] gunzip(byte[] gz) throws IOException {
        try (var in = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(gz))) {
            return in.readNBytes(8 << 20);
        }
    }

    private void notify(String dim, String id, TrackListener.Change c, Track t) {
        for (TrackListener l : listeners) {
            try {
                l.onTrackChanged(dim, id, c, t);
            } catch (RuntimeException e) {
                RaceLineMod.LOGGER.error("道の通知で例外", e);
            }
        }
    }
}
