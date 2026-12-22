package io.github.r41r41.raceline.world;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.track.Track;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * サーバー側の「送る」係。プレイヤーが入った時に、全部のディメンションの道を送る。道が増えた・変わった・消えた時は、全員へ送る。
 * 今いるディメンションだけでは足りない: 門の向こうの別ディメンションの道は、行く前から見え、跨いだ最初のコマから走れないといけない。
 * 送り済みなので、ディメンションを移る時は何も送らない（跨ぐ瞬間に重い仕事をしない）。
 */
final class TrackSync {
    /** 1 つの包みに入れる道のバイト数（gzip 後）。包みの上限（1 MiB）よりずっと小さく。 */
    static final int PART_BYTES = 24 * 1024;

    private final MinecraftServer server;
    /** 全部の道を送り終えたプレイヤー。 */
    private final Set<UUID> sent = ConcurrentHashMap.newKeySet();

    TrackSync(MinecraftServer server) { this.server = server; }

    /** 毎 tick。まだ送っていないプレイヤーへ、全部のディメンションの道を送る。 */
    void tick(ServerTracks tracks) {
        var players = server.getPlayerList().getPlayers();
        for (ServerPlayer p : players) {
            if (sent.contains(p.getUUID()) || !canSend(p)) continue; // この MOD の無い手元には送らない
            sent.add(p.getUUID());
            for (String dim : tracks.dimensions()) sendDimension(tracks, p, dim);
        }
        if (sent.size() > players.size()) sent.removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    private static boolean canSend(ServerPlayer p) { return ServerPlayNetworking.canSend(p, TrackSyncPayload.TYPE); }

    private void sendDimension(ServerTracks tracks, ServerPlayer p, String dim) {
        var all = tracks.tracks(dim);
        StringBuilder ids = new StringBuilder();
        for (Track t : all) ids.append(t.id()).append('\n'); // 手元は、ここに無い道を捨てる（同じ道は作り直さない）
        ServerPlayNetworking.send(p, new TrackSyncPayload(dim, TrackSyncPayload.OP_RESET, "", 0, 1,
                ids.toString().getBytes(StandardCharsets.UTF_8)));
        for (Track t : all) sendTrack(p, dim, t);
    }

    void broadcastTrack(ServerTracks tracks, String dim, Track t) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (canSend(p)) sendTrack(p, dim, t);
        }
    }

    void broadcastRemove(ServerTracks tracks, String dim, String id) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (canSend(p)) {
                ServerPlayNetworking.send(p, new TrackSyncPayload(dim, TrackSyncPayload.OP_REMOVE, id, 0, 1, new byte[0]));
            }
        }
    }

    private static void sendTrack(ServerPlayer p, String dim, Track t) {
        byte[] gz = gzip(TrackJson.write(t, dim, false).getBytes(StandardCharsets.UTF_8));
        int parts = Math.max(1, (gz.length + PART_BYTES - 1) / PART_BYTES);
        for (int i = 0; i < parts; i++) {
            byte[] chunk = Arrays.copyOfRange(gz, i * PART_BYTES, Math.min(gz.length, (i + 1) * PART_BYTES));
            ServerPlayNetworking.send(p, new TrackSyncPayload(dim, TrackSyncPayload.OP_TRACK, t.id(), i, parts, chunk));
        }
    }

    static byte[] gzip(byte[] raw) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length / 4 + 64);
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(raw);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    static byte[] gunzip(byte[] gz) throws IOException {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(gz))) {
            return in.readNBytes(8 << 20); // 道 1 本の JSON の上限（8 MiB）
        }
    }

    void forget(UUID id) { sent.remove(id); }

    static void logOnce(String msg, Object... args) { RaceLineMod.LOGGER.warn(msg, args); }
}
