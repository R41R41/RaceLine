package io.github.r41r41.raceline.editor;

import com.mojang.brigadier.CommandDispatcher;
import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.world.ServerTracks;
import io.github.r41r41.raceline.world.TrackJson;
import io.github.r41r41.raceline.world.TrackWorld;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.item.ItemStack;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPInputStream;

/**
 * エディタのサーバー側。手元から届いた道を確かめて {@code TrackWorld.server().put} し、試走（ボートを置いて乗せる）を受け持つ。
 * 編集できるのは権限レベル 2 以上のプレイヤーだけ（毎回ここで確かめる。手元の判断は信用しない）。
 */
final class EditorServer {
    private EditorServer() {}

    /** 道 1 本の最大の点の数。 */
    static final int MAX_NODES = 1000;

    private static final class Partial {
        final String id, oldId;
        final int parts;
        final byte[][] data;
        int received;

        Partial(String oldId, String id, int parts) {
            this.oldId = oldId;
            this.id = id;
            this.parts = parts;
            this.data = new byte[parts][];
        }
    }

    private record TrialState(String boatTag, double x, double y, double z, float yaw, float pitch, String dimension) {}

    private static final Map<UUID, Partial> PARTIALS = new HashMap<>();
    private static final Map<UUID, TrialState> TRIALS = new HashMap<>();

    static void init() {
        ServerPlayNetworking.registerGlobalReceiver(EditorNet.SaveC2S.TYPE, (payload, ctx) -> onSave(ctx.player(), payload));
        ServerPlayNetworking.registerGlobalReceiver(EditorNet.DeleteC2S.TYPE, (payload, ctx) -> onDelete(ctx.player(), payload));
        ServerPlayNetworking.registerGlobalReceiver(EditorNet.TrialC2S.TYPE, (payload, ctx) -> onTrial(ctx.player(), payload));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID id = handler.getPlayer().getUUID();
            synchronized (PARTIALS) { PARTIALS.remove(id); }
            endTrial(handler.getPlayer(), false);
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> registerCommands(dispatcher));
    }

    static boolean canEdit(ServerPlayer p) {
        return p.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private static void ack(ServerPlayer p, int kind, String key, String arg) {
        ServerPlayNetworking.send(p, new EditorNet.AckS2C(kind, key, arg));
    }

    private static boolean guard(ServerPlayer p) {
        if (canEdit(p)) return true;
        ack(p, EditorNet.AckS2C.DENIED, "raceline.editor.msg.no_permission", "");
        return false;
    }

    // ------------------------------------------------------------------ 保存・削除

    private static void onSave(ServerPlayer p, EditorNet.SaveC2S m) {
        if (!guard(p)) return;
        Partial pa;
        synchronized (PARTIALS) {
            if (m.parts() < 1 || m.parts() > EditorNet.MAX_PARTS || m.part() < 0 || m.part() >= m.parts()) return;
            pa = PARTIALS.get(p.getUUID());
            if (m.part() == 0 || pa == null || pa.parts != m.parts() || !pa.id.equals(m.id())) {
                if (m.part() != 0) return;
                pa = new Partial(m.oldId(), m.id(), m.parts());
                PARTIALS.put(p.getUUID(), pa);
            }
            if (pa.data[m.part()] == null) pa.received++;
            pa.data[m.part()] = m.data();
            if (pa.received < pa.parts) return;
            PARTIALS.remove(p.getUUID());
        }
        int total = 0;
        for (byte[] d : pa.data) total += d.length;
        byte[] gz = new byte[total];
        int off = 0;
        for (byte[] d : pa.data) {
            System.arraycopy(d, 0, gz, off, d.length);
            off += d.length;
        }
        Track t;
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(gz))) {
            t = TrackJson.read(new String(in.readNBytes(8 << 20), StandardCharsets.UTF_8)).track();
        } catch (IOException | IllegalArgumentException e) {
            RaceLineMod.LOGGER.warn("[EDITOR] bad track from {}: {}", p.getPlainTextName(), e.getMessage());
            ack(p, EditorNet.AckS2C.INFO, "raceline.editor.msg.bad_track", String.valueOf(e.getMessage()));
            return;
        }
        if (!t.id().equals(pa.id) || !ServerTracks.validId(t.id())) {
            ack(p, EditorNet.AckS2C.INFO, "raceline.editor.msg.bad_name", t.id());
            return;
        }
        if (t.nodes().size() > MAX_NODES) {
            ack(p, EditorNet.AckS2C.INFO, "raceline.editor.msg.too_many", String.valueOf(MAX_NODES));
            return;
        }
        for (Track.Node n : t.nodes()) {
            if (!(n.width() >= 0.5 && n.width() <= 64)) {
                ack(p, EditorNet.AckS2C.INFO, "raceline.editor.msg.bad_width", "");
                return;
            }
        }
        ServerTracks tracks = TrackWorld.server();
        if (tracks == null) return;
        String dim = p.level().dimension().identifier().toString();
        t = keepPortalJunctions(tracks.get(dim, pa.oldId.isEmpty() ? t.id() : pa.oldId), t);
        tracks.put(dim, t);
        if (!pa.oldId.isEmpty() && !pa.oldId.equals(t.id()) && ServerTracks.validId(pa.oldId)) tracks.remove(dim, pa.oldId);
        ack(p, EditorNet.AckS2C.SAVED, "raceline.editor.msg.saved", t.id());
    }

    /** The editor does not know about portal junctions, so a saved road would lose them: put the old ones back (one at the old end moves to the new end). */
    static Track keepPortalJunctions(Track old, Track t) {
        if (old == null || !t.junctions().isEmpty()) return t;
        java.util.List<Track.Junction> js = new java.util.ArrayList<>();
        for (Track.Junction j : old.junctions()) {
            if (!j.viaPortal()) continue;
            double s = Math.abs(j.s() - old.length()) < 1e-3 ? t.length() : Math.min(j.s(), t.length());
            js.add(new Track.Junction(s, j.targetTrack(), j.targetS(), true, j.portalId(), j.targetDimension()));
        }
        return js.isEmpty() ? t : t.withJunctions(js);
    }

    private static void onDelete(ServerPlayer p, EditorNet.DeleteC2S m) {
        if (!guard(p)) return;
        ServerTracks tracks = TrackWorld.server();
        if (tracks == null || !ServerTracks.validId(m.id())) return;
        String dim = p.level().dimension().identifier().toString();
        boolean ok = tracks.remove(dim, m.id());
        ack(p, EditorNet.AckS2C.INFO, ok ? "raceline.editor.msg.deleted" : "raceline.editor.msg.missing", m.id());
    }

    // ------------------------------------------------------------------ 試走

    private static void onTrial(ServerPlayer p, EditorNet.TrialC2S m) {
        if (!guard(p)) return;
        if (m.op() == EditorNet.TrialC2S.STOP) {
            endTrial(p, true);
            return;
        }
        if (m.op() == EditorNet.TrialC2S.PORTAL_CONNECT) {
            ServerTracks ts = TrackWorld.server();
            Track road = ts == null ? null : ts.get(p.level().dimension().identifier().toString(), m.id());
            if (road == null) {
                ack(p, EditorNet.AckS2C.INFO, "raceline.editor.msg.trial_missing", m.id());
                return;
            }
            io.github.r41r41.raceline.portal.PortalConnect.Result r = io.github.r41r41.raceline.portal.PortalConnect.connectEnd(p.level(), ts, road);
            p.sendSystemMessage(net.minecraft.network.chat.Component.translatable(r.key(), r.args()));
            return;
        }
        ServerTracks tracks = TrackWorld.server();
        if (tracks == null) return;
        String dim = p.level().dimension().identifier().toString();
        Track t = tracks.get(dim, m.id());
        if (t == null) {
            ack(p, EditorNet.AckS2C.INFO, "raceline.editor.msg.trial_missing", m.id());
            return;
        }
        endTrial(p, false);
        MinecraftServer server = p.level().getServer();
        Frame f = t.frameAt(0);
        Vec3 pos = f.at(0, 0.9);
        double yaw = Math.toDegrees(Math.atan2(-f.t().x(), f.t().z()));
        String tag = "raceline_trial_" + p.getUUID();
        TRIALS.put(p.getUUID(), new TrialState(tag, p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(), dim));
        p.getAbilities().flying = false;
        p.onUpdateAbilities();
        CommandSourceStack src = server.createCommandSourceStack().withEntity(p).withLevel(p.level());
        run(server, src, String.format(Locale.ROOT, "tp @s %f %f %f %f 0", pos.x(), pos.y() + 0.2, pos.z(), yaw));
        run(server, src, String.format(Locale.ROOT,
                "summon minecraft:oak_boat %f %f %f {Rotation:[%ff,0f],Tags:[\"%s\"]}", pos.x(), pos.y(), pos.z(), yaw, tag));
        run(server, src, String.format("ride @s mount @e[type=minecraft:oak_boat,tag=%s,limit=1,sort=nearest]", tag));
        ack(p, EditorNet.AckS2C.TRIAL_ON, "raceline.editor.msg.trial_on", t.id());
    }

    private static void endTrial(ServerPlayer p, boolean notify) {
        TrialState s = TRIALS.remove(p.getUUID());
        if (s == null) return;
        MinecraftServer server = p.level().getServer();
        CommandSourceStack src = server.createCommandSourceStack().withEntity(p).withLevel(p.level());
        run(server, src, "ride @s dismount");
        run(server, src, String.format("kill @e[type=minecraft:oak_boat,tag=%s]", s.boatTag()));
        run(server, src, String.format(Locale.ROOT, "tp @s %f %f %f %f %f", s.x(), s.y(), s.z(), s.yaw(), s.pitch()));
        if (notify) ack(p, EditorNet.AckS2C.TRIAL_OFF, "raceline.editor.msg.trial_off", "");
    }

    private static void run(MinecraftServer server, CommandSourceStack src, String cmd) {
        server.getCommands().performPrefixedCommand(src, cmd);
    }

    // ------------------------------------------------------------------ コマンド

    private static void registerCommands(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("raceline")
                .then(Commands.literal("editor")
                        .requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.literal("wand").executes(ctx -> {
                            ServerPlayer p = ctx.getSource().getPlayer();
                            if (p == null) {
                                ctx.getSource().sendFailure(Component.translatable("raceline.ride.command.player_only"));
                                return 0;
                            }
                            ItemStack stack = new ItemStack(EditorItems.WAND);
                            p.addItem(stack);
                            ctx.getSource().sendSuccess(() -> Component.translatable("raceline.editor.msg.wand_given"), false);
                            return 1;
                        }))));
    }
}
