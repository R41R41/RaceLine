package io.github.r41r41.raceline.client.world;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.world.TrackListener;
import io.github.r41r41.raceline.world.TrackLookups;
import io.github.r41r41.raceline.world.TrackSyncPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * 世界の層の手元（クライアント）側の入口。RaceLineClient から 1 回呼ばれる。
 * サーバーから届いた道の写しを持ち（{@link TrackLookups#client()}）、帯として描く。
 *
 * <p>他の層は、変わった通知を {@link #addListener} で受けられる（ゲームのスレッドで呼ばれる。
 * 入った時・ディメンションを移った時の「全部送り直し」も、変わった物だけが通知される）。
 */
public final class TrackWorldClient {
    private TrackWorldClient() {}

    private static final ClientTracks TRACKS = new ClientTracks();

    /** 手元の道の変更の通知を受ける。 */
    public static void addListener(TrackListener l) { TRACKS.listeners.add(l); }

    /**
     * 試し描き（エディタが下書きを見せるのに使う）。key ごとに 1 つ。track が null ならそのキーの描きを消す。
     * translucent なら半透明、tintArgb は色に掛ける（0xFFFFFFFF で素のまま）。メッシュは別のスレッドで作る。
     * どのディメンションでも描く（呼ぶ側が今いるディメンションの物だけ渡す）。ゲームのスレッドで呼ぶ。
     */
    public static void setPreview(String key, io.github.r41r41.raceline.core.track.Track track, boolean translucent, int tintArgb) {
        TrackRenderer.setPreview(key, track, translucent, tintArgb);
    }

    /** 保存済みの道を描かないようにする（下書きで置き換えている間）。 */
    public static void setHidden(String dimension, String id, boolean hidden) {
        TrackRenderer.setHidden(dimension, id, hidden);
    }

    public static void init() {
        TrackLookups.setClient(TRACKS);
        TRACKS.listeners.add(TrackRenderer::onChange);

        ClientPlayNetworking.registerGlobalReceiver(TrackSyncPayload.TYPE, (payload, context) -> {
            try {
                TRACKS.handle(payload);
            } catch (RuntimeException e) {
                RaceLineMod.LOGGER.error("道の包みを処理できない", e);
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            TRACKS.clear();
            TrackRenderer.clear();
        }));
        ClientTickEvents.END_CLIENT_TICK.register(TrackRenderer::tick);
        TrackRenderHook.register();
    }
}
