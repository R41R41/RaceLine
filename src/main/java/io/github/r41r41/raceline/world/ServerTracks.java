package io.github.r41r41.raceline.world;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.track.Track;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

/**
 * サーバー側の道の置き場。ディメンションごとに持ち、ワールドの `raceline/tracks/` へ JSON で保存する。
 *
 * <p>変更（{@link #put}・{@link #remove}）はサーバーのスレッドで呼ぶ。読む側（{@link TrackLookup}）はどのスレッドでもよい。
 * 変更すると、その場で保存し、listener に知らせ、そのディメンションにいるプレイヤーへ送る（{@link TrackSync}）。
 */
public final class ServerTracks implements TrackLookup {
    /** 道の名前に使える文字。ファイル名にもなる。 */
    public static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.\\-]{0,47}");

    private static volatile ServerTracks current;

    /** 今動いているサーバーの置き場。サーバーが無い間は null。 */
    public static ServerTracks current() { return current; }

    static void setCurrent(ServerTracks t) { current = t; }

    private final Path root;
    private final Map<String, Map<String, Track>> byDimension = new ConcurrentHashMap<>();
    private final List<TrackListener> listeners = new CopyOnWriteArrayList<>();
    private final TrackSync sync;

    ServerTracks(Path root, TrackSync sync) {
        this.root = root;
        this.sync = sync;
    }

    public Path root() { return root; }

    public Path exportDir() { return root.resolve("export"); }

    public static boolean validId(String id) { return id != null && ID.matcher(id).matches(); }

    void addListener(TrackListener l) { listeners.add(l); }

    @Override
    public Collection<Track> tracks(String dimension) {
        Map<String, Track> m = byDimension.get(dimension);
        if (m == null) return List.of();
        return Collections.unmodifiableCollection(new ArrayList<>(m.values()));
    }

    @Override
    public Track get(String dimension, String trackId) {
        Map<String, Track> m = byDimension.get(dimension);
        return m == null ? null : m.get(trackId);
    }

    /** すべてのディメンションの名前（道がある所）。 */
    public Collection<String> dimensions() { return List.copyOf(byDimension.keySet()); }

    /** 道を足す／置き換える。保存し、知らせ、送る。戻り値は置き換えなら true。 */
    public boolean put(String dimension, Track track) {
        if (!validId(track.id())) throw new IllegalArgumentException("道の名前に使えない文字: " + track.id());
        Map<String, Track> m = byDimension.computeIfAbsent(dimension, d -> Collections.synchronizedMap(new TreeMap<>()));
        Track old = m.put(track.id(), track);
        try {
            save(dimension, track);
        } catch (IOException e) {
            RaceLineMod.LOGGER.error("道 {} を保存できない", track.id(), e);
        }
        notifyListeners(dimension, track.id(), old == null ? TrackListener.Change.ADDED : TrackListener.Change.CHANGED, track);
        sync.broadcastTrack(this, dimension, track);
        return old != null;
    }

    /** 道を消す。無ければ false。 */
    public boolean remove(String dimension, String trackId) {
        Map<String, Track> m = byDimension.get(dimension);
        Track old = m == null ? null : m.remove(trackId);
        if (old == null) return false;
        try {
            Files.deleteIfExists(file(dimension, trackId));
        } catch (IOException e) {
            RaceLineMod.LOGGER.error("道 {} のファイルを消せない", trackId, e);
        }
        notifyListeners(dimension, trackId, TrackListener.Change.REMOVED, old);
        sync.broadcastRemove(this, dimension, trackId);
        return true;
    }

    private void notifyListeners(String dimension, String id, TrackListener.Change c, Track t) {
        for (TrackListener l : listeners) {
            try {
                l.onTrackChanged(dimension, id, c, t);
            } catch (RuntimeException e) {
                RaceLineMod.LOGGER.error("道の通知で例外", e);
            }
        }
    }

    // ---------------------------------------------------------------- 保存

    private Path dimDir(String dimension) {
        return root.resolve("tracks").resolve(dimension.replace(':', '_').replaceAll("[^A-Za-z0-9_.\\-]", "_"));
    }

    private Path file(String dimension, String id) { return dimDir(dimension).resolve(id + ".json"); }

    private void save(String dimension, Track track) throws IOException {
        Path f = file(dimension, track.id());
        Files.createDirectories(f.getParent());
        Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
        Files.writeString(tmp, TrackJson.write(track, dimension, true), StandardCharsets.UTF_8);
        try {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** 保存してある道をすべて読む（サーバーが始まる時に 1 回）。壊れたファイルは飛ばしてログに書く。 */
    void load() {
        Path tracks = root.resolve("tracks");
        if (!Files.isDirectory(tracks)) return;
        int ok = 0;
        try (DirectoryStream<Path> dims = Files.newDirectoryStream(tracks)) {
            for (Path dir : dims) {
                if (!Files.isDirectory(dir)) continue;
                try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.json")) {
                    for (Path f : files) {
                        try {
                            TrackJson.Loaded l = TrackJson.read(Files.readString(f, StandardCharsets.UTF_8));
                            if (l.dimension() == null || !validId(l.track().id())) {
                                RaceLineMod.LOGGER.warn("道のファイルを飛ばす（次元か名前が不正）: {}", f);
                                continue;
                            }
                            byDimension.computeIfAbsent(l.dimension(), d -> Collections.synchronizedMap(new TreeMap<>()))
                                    .put(l.track().id(), l.track());
                            ok++;
                        } catch (IOException | IllegalArgumentException e) {
                            RaceLineMod.LOGGER.warn("道のファイルを読めない: {} ({})", f, e.getMessage());
                        }
                    }
                }
            }
        } catch (IOException e) {
            RaceLineMod.LOGGER.error("道の保存先を読めない: {}", tracks, e);
        }
        RaceLineMod.LOGGER.info("道を {} 本読んだ ({})", ok, tracks);
    }
}
