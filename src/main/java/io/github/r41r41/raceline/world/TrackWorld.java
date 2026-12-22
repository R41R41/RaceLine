package io.github.r41r41.raceline.world;

import io.github.r41r41.raceline.RaceLineMod;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.world.level.storage.LevelResource;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 世界の層（道を置き、保存し、全員へ送る）の共通の入口。RaceLineMod から 1 回呼ばれる。
 *
 * <h3>他の層が使う入口</h3>
 * <ul>
 *   <li>道を読む: {@link TrackLookups#server()} / {@link TrackLookups#client()}（ディメンション id は "minecraft:overworld" の形）。</li>
 *   <li>道を足す・変える・消す（サーバーのスレッドで）: {@link #server()} の {@link ServerTracks#put} / {@link ServerTracks#remove}。
 *       保存・通知・送信は put / remove が全部やる。</li>
 *   <li>変わった通知: サーバー側は {@link #addServerListener}、手元側は {@code TrackWorldClient.addListener}。</li>
 * </ul>
 */
public final class TrackWorld {
    private TrackWorld() {}

    private static final List<TrackListener> SERVER_LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile TrackSync sync;

    /** 今動いているサーバーの道の置き場。サーバーが無い間（クライアントだけでタイトル画面にいる時など）は null。 */
    public static ServerTracks server() { return ServerTracks.current(); }

    /** サーバー側の道の変更の通知を受ける。サーバーが作り直されても登録は残る。サーバーのスレッドで呼ばれる。 */
    public static void addServerListener(TrackListener l) {
        SERVER_LISTENERS.add(l);
        ServerTracks t = ServerTracks.current();
        if (t != null) t.addListener(l);
    }

    public static void init() {
        //? if >=26.1 {
        PayloadTypeRegistry.clientboundPlay().register(TrackSyncPayload.TYPE, TrackSyncPayload.CODEC);
        //?} else {
        /*PayloadTypeRegistry.playS2C().register(TrackSyncPayload.TYPE, TrackSyncPayload.CODEC);
        *///?}

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            TrackSync s = new TrackSync(server);
            ServerTracks tracks = new ServerTracks(server.getWorldPath(LevelResource.ROOT).resolve("raceline"), s);
            tracks.load();
            for (TrackListener l : SERVER_LISTENERS) tracks.addListener(l);
            sync = s;
            ServerTracks.setCurrent(tracks);
            TrackLookups.setServer(tracks);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            ServerTracks.setCurrent(null);
            TrackLookups.setServer(null);
            sync = null;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ServerTracks t = ServerTracks.current();
            TrackSync s = sync;
            if (t != null && s != null) s.tick(t);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            TrackSync s = sync;
            if (s != null) s.forget(handler.getPlayer().getUUID());
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> TrackCommands.register(dispatcher));
        RaceLineMod.LOGGER.info("RaceLine world layer ready");
    }
}
