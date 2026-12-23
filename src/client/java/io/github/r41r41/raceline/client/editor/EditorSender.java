package io.github.r41r41.raceline.client.editor;

import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.editor.EditorNet;
import io.github.r41r41.raceline.world.TrackJson;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.GZIPOutputStream;

/** 道を丸ごとサーバーへ送る（JSON を gzip し、world 層の送信に倣って分ける）。 */
final class EditorSender {
    private EditorSender() {}

    static boolean canSend() {
        return ClientPlayNetworking.canSend(EditorNet.SaveC2S.TYPE);
    }

    /** 道を送る。oldId が空でなく t.id() と違えば、サーバーで古い名前の道を消して名前を変える。line は {@link EditorNet.SaveC2S}。 */
    static void sendTrack(Track t, String dimension, String oldId, long line) {
        if (!canSend()) return;
        byte[] gz = gzip(TrackJson.write(t, dimension, false).getBytes(StandardCharsets.UTF_8));
        int parts = Math.max(1, (gz.length + EditorNet.PART_BYTES - 1) / EditorNet.PART_BYTES);
        if (parts > EditorNet.MAX_PARTS) return;
        for (int i = 0; i < parts; i++) {
            byte[] chunk = Arrays.copyOfRange(gz, i * EditorNet.PART_BYTES, Math.min(gz.length, (i + 1) * EditorNet.PART_BYTES));
            ClientPlayNetworking.send(new EditorNet.SaveC2S(oldId == null ? "" : oldId, t.id(), line, i, parts, chunk));
        }
    }

    static void sendDelete(String id) {
        if (canSend()) ClientPlayNetworking.send(new EditorNet.DeleteC2S(id));
    }

    static void sendTrial(int op, String id) {
        if (canSend()) ClientPlayNetworking.send(new EditorNet.TrialC2S(op, id));
    }

    private static byte[] gzip(byte[] raw) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length / 4 + 64);
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(raw);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }
}
