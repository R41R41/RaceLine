package io.github.r41r41.raceline.race;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
//? if >=26.1 {
import net.minecraft.commands.arguments.DoubleArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
//?} else {
/*import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
*///?}
import io.github.r41r41.raceline.Cheats;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.race.logic.GatePlan;
import io.github.r41r41.raceline.world.ServerTracks;
import io.github.r41r41.raceline.world.TrackLookups;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code /raceline race ...}. Everybody can join, leave, get ready, list and read the records; creating a room, adding bots and
 * placing gates need the permission level in {@link RaceConfig#createLevel} (default 2), the room's owner can always start
 * and cancel their own room.
 */
final class RaceCommands {
    private RaceCommands() {}

    private static final SuggestionProvider<CommandSourceStack> TRACKS = trackSuggestions();

    private static SuggestionProvider<CommandSourceStack> trackSuggestions() {
        //? if >=26.1 {
        ServerOnlyCustomSuggestion s = (server, ctx, builder) -> {
            ServerTracks t = ServerTracks.current();
            if (t != null) {
                String dim = ctx.getSource().level().dimension().identifier().toString();
                for (Track tr : t.tracks(dim)) builder.suggest(tr.id());
            }
            return builder.buildFuture();
        };
        return s.toBrigadier();
        //?} else {
        /*return (ctx, builder) -> {
            ServerTracks t = ServerTracks.current();
            if (t != null) {
                String dim = ctx.getSource().getLevel().dimension().identifier().toString();
                for (Track tr : t.tracks(dim)) builder.suggest(tr.id());
            }
            return builder.buildFuture();
        };
        *///?}
    }

    // 26.x does not take Brigadier's own argument types; it has Mojang's wrappers.
    private static ArgumentType<String> word() {
        //? if >=26.1 {
        return StringArgument.word();
        //?} else {
        /*return StringArgumentType.word();
        *///?}
    }

    private static ArgumentType<Integer> integer(int min, int max) {
        //? if >=26.1 {
        return IntegerArgument.integer(min, max);
        //?} else {
        /*return IntegerArgumentType.integer(min, max);
        *///?}
    }

    private static ArgumentType<Double> dbl(double min, double max) {
        //? if >=26.1 {
        return DoubleArgument.doubleArg(min, max);
        //?} else {
        /*return DoubleArgumentType.doubleArg(min, max);
        *///?}
    }

    private static String string(CommandContext<CommandSourceStack> ctx, String name) {
        //? if >=26.1 {
        return StringArgument.getString(ctx, name);
        //?} else {
        /*return StringArgumentType.getString(ctx, name);
        *///?}
    }

    private static int integer(CommandContext<CommandSourceStack> ctx, String name) {
        //? if >=26.1 {
        return IntegerArgument.getInteger(ctx, name);
        //?} else {
        /*return IntegerArgumentType.getInteger(ctx, name);
        *///?}
    }

    private static double dbl(CommandContext<CommandSourceStack> ctx, String name) {
        //? if >=26.1 {
        return DoubleArgument.getDouble(ctx, name);
        //?} else {
        /*return DoubleArgumentType.getDouble(ctx, name);
        *///?}
    }

    static void register(CommandDispatcher<CommandSourceStack> d) {
        LiteralArgumentBuilder<CommandSourceStack> race = Commands.literal("race");
        race.then(Commands.literal("create")
                .then(Commands.argument("track", word()).suggests(TRACKS)
                        .executes(ctx -> create(ctx, 2))
                        .then(Commands.argument("laps", integer(1, 50)).executes(ctx -> create(ctx, integer(ctx, "laps"))))));
        race.then(Commands.literal("join")
                .executes(ctx -> join(ctx, -1))
                .then(Commands.argument("room", integer(1, 9999)).executes(ctx -> join(ctx, integer(ctx, "room")))));
        race.then(Commands.literal("leave").executes(RaceCommands::leave));
        race.then(Commands.literal("back").executes(RaceCommands::back));
        race.then(Commands.literal("ready").executes(RaceCommands::ready));
        race.then(Commands.literal("start").executes(RaceCommands::start));
        race.then(Commands.literal("cancel").executes(RaceCommands::cancel));
        race.then(Commands.literal("list").executes(RaceCommands::list));
        race.then(Commands.literal("info").executes(RaceCommands::info));
        LiteralArgumentBuilder<CommandSourceStack> veh = Commands.literal("vehicle");
        for (RaceVehicle v : RaceVehicle.values()) veh.then(Commands.literal(v.key()).executes(ctx -> vehicle(ctx, v)));
        race.then(veh);
        race.then(Commands.literal("addbot")
                .executes(ctx -> addBot(ctx, 1))
                .then(Commands.argument("count", integer(1, 16)).executes(ctx -> addBot(ctx, integer(ctx, "count")))));
        race.then(Commands.literal("top")
                .then(Commands.argument("track", word()).suggests(TRACKS).executes(RaceCommands::top)));
        race.then(Commands.literal("gate")
                .then(Commands.literal("ring")
                        .then(Commands.argument("track", word()).suggests(TRACKS)
                                .then(Commands.argument("radius", dbl(1.0, 64.0)).executes(ctx -> ring(ctx, Double.NaN))
                                        .then(Commands.argument("at", dbl(0.0, 1.0e6)).executes(ctx -> ring(ctx, dbl(ctx, "at")))))))
                .then(Commands.literal("list")
                        .then(Commands.argument("track", word()).suggests(TRACKS).executes(RaceCommands::gateList)))
                .then(Commands.literal("remove")
                        .then(Commands.argument("track", word()).suggests(TRACKS)
                                .then(Commands.argument("index", integer(1, 256)).executes(RaceCommands::gateRemove))))
                .then(Commands.literal("clear")
                        .then(Commands.argument("track", word()).suggests(TRACKS).executes(RaceCommands::gateClear))));
        d.register(Commands.literal("raceline").then(race));
    }

    // ---------------------------------------------------------------- helpers

    private static boolean canCreate(CommandSourceStack src) {
        int level = RaceConfig.get().createLevel;
        return src.permissions().hasPermission(new Permission.HasCommandLevel(PermissionLevel.byId(Math.max(0, Math.min(4, level)))));
    }

    /** With the usual level, commands have only to be allowed: say how. Another level is the server's own choice. */
    private static int denied(CommandSourceStack src) {
        int level = RaceConfig.get().createLevel;
        return level == 2 ? Cheats.deny(src) : fail(src, "raceline.race.cmd.no_permission", level);
    }

    private static int fail(CommandSourceStack src, String key, Object... args) {
        src.sendFailure(Component.translatable(key, args));
        return 0;
    }

    private static int ok(CommandSourceStack src, String key, Object... args) {
        src.sendSuccess(() -> Component.translatable(key, args), false);
        return 1;
    }

    private static ServerPlayer player(CommandSourceStack src) {
        ServerPlayer p = src.getPlayer();
        if (p == null) src.sendFailure(Component.translatable("raceline.race.cmd.player_only"));
        return p;
    }

    private static boolean ready(CommandSourceStack src) {
        if (RaceManager.store() == null) {
            fail(src, "raceline.race.cmd.not_ready");
            return false;
        }
        return true;
    }

    private static boolean mayManage(CommandSourceStack src, RaceRoom room) {
        ServerPlayer p = src.getPlayer();
        return canCreate(src) || (p != null && p.getUUID().equals(room.owner));
    }

    private static RaceRoom myRoom(CommandSourceStack src) {
        ServerPlayer p = src.getPlayer();
        return p == null ? null : RaceManager.roomOf(p.getUUID());
    }

    private static String dim(CommandSourceStack src) { return src.getLevel().dimension().identifier().toString(); }

    // ---------------------------------------------------------------- room commands

    private static int create(CommandContext<CommandSourceStack> ctx, int laps) {
        CommandSourceStack src = ctx.getSource();
        if (!ready(src)) return 0;
        ServerPlayer p = player(src);
        if (p == null) return 0;
        if (!canCreate(src)) return denied(src);
        String track = string(ctx, "track");
        if (TrackLookups.server().get(dim(src), track) == null) return fail(src, "raceline.race.cmd.unknown_track", track);
        if (RaceManager.roomOf(p.getUUID()) != null) return fail(src, "raceline.race.cmd.already_in_room");
        RaceRoom room = RaceManager.create(src.getLevel(), track, laps, p);
        RaceManager.join(room, p);
        src.sendSuccess(() -> Component.translatable("raceline.race.cmd.created", room.id, track, laps, room.id), false);
        return 1;
    }

    private static int join(CommandContext<CommandSourceStack> ctx, int id) {
        CommandSourceStack src = ctx.getSource();
        if (!ready(src)) return 0;
        ServerPlayer p = player(src);
        if (p == null) return 0;
        if (RaceManager.roomOf(p.getUUID()) != null) return fail(src, "raceline.race.cmd.already_in_room");
        RaceRoom room = null;
        if (id < 0) {
            List<RaceRoom> open = new ArrayList<>();
            for (RaceRoom r : RaceManager.rooms()) if (r.state == RaceRoom.State.LOBBY && r.dim.equals(dim(src))) open.add(r);
            if (open.size() == 1) room = open.get(0);
            else return fail(src, open.isEmpty() ? "raceline.race.cmd.no_open_room" : "raceline.race.cmd.which_room");
        } else {
            room = RaceManager.room(id);
            if (room == null) return fail(src, "raceline.race.cmd.no_such_room", id);
        }
        if (room.state != RaceRoom.State.LOBBY) return fail(src, "raceline.race.cmd.already_started");
        if (!room.dim.equals(dim(src))) return fail(src, "raceline.race.cmd.other_dimension");
        RaceManager.join(room, p);
        RaceRoom fr = room;
        src.sendSuccess(() -> Component.translatable("raceline.race.cmd.joined", fr.id, fr.trackId), false);
        return 1;
    }

    private static int leave(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        RaceRoom room = myRoom(src);
        if (room == null) return fail(src, "raceline.race.cmd.not_in_room");
        Racer r = room.find(src.getPlayer().getUUID());
        if (r != null) room.leave(r);
        return ok(src, "raceline.race.cmd.left");
    }

    /** Stuck: put me back at the last gate now. */
    private static int back(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        RaceRoom room = myRoom(src);
        if (room == null) return fail(src, "raceline.race.cmd.not_in_room");
        Racer r = room.find(src.getPlayer().getUUID());
        if (room.state != RaceRoom.State.RUNNING || r == null || r.prog.finished) return fail(src, "raceline.race.cmd.not_racing");
        room.putBack(r, room.level.getGameTime());
        return 1;
    }

    private static int ready(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        RaceRoom room = myRoom(src);
        if (room == null) return fail(src, "raceline.race.cmd.not_in_room");
        if (room.state != RaceRoom.State.LOBBY) return fail(src, "raceline.race.cmd.already_started");
        Racer r = room.find(src.getPlayer().getUUID());
        r.ready = !r.ready;
        room.broadcast(Component.translatable(r.ready ? "raceline.race.msg.ready" : "raceline.race.msg.not_ready", r.name));
        return 1;
    }

    private static int start(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        RaceRoom room = myRoom(src);
        if (room == null) return fail(src, "raceline.race.cmd.not_in_room");
        if (!mayManage(src, room)) return fail(src, "raceline.race.cmd.not_owner");
        if (room.state != RaceRoom.State.LOBBY) return fail(src, "raceline.race.cmd.already_started");
        String err = room.begin();
        if (err != null) return fail(src, err);
        for (Racer r : room.racers) if (!r.bot) r.ready = false;
        return ok(src, "raceline.race.cmd.starting", room.racers.size());
    }

    private static int cancel(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        RaceRoom room = myRoom(src);
        if (room == null) return fail(src, "raceline.race.cmd.not_in_room");
        if (!mayManage(src, room)) return fail(src, "raceline.race.cmd.not_owner");
        room.broadcast(Component.translatable("raceline.race.msg.cancelled"));
        room.close();
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        List<RaceRoom> rooms = RaceManager.rooms();
        if (rooms.isEmpty()) return ok(src, "raceline.race.cmd.list.empty");
        ok(src, "raceline.race.cmd.list.header", rooms.size());
        for (RaceRoom r : rooms) {
            src.sendSuccess(() -> Component.translatable("raceline.race.cmd.list.entry", r.id, r.trackId, r.laps, r.humans().size(), r.botCount(),
                    Component.translatable("raceline.race.vehicle." + r.vehicle.key()), Component.translatable("raceline.race.state." + r.stateKey()), r.ownerName), false);
        }
        return rooms.size();
    }

    private static int info(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        RaceRoom r = myRoom(src);
        if (r == null) return fail(src, "raceline.race.cmd.not_in_room");
        src.sendSuccess(() -> Component.translatable("raceline.race.cmd.info", r.id, r.trackId, r.laps,
                Component.translatable("raceline.race.vehicle." + r.vehicle.key()), Component.translatable("raceline.race.state." + r.stateKey())), false);
        for (Racer x : r.racers) {
            src.sendSuccess(() -> Component.translatable("raceline.race.cmd.info.racer", x.name, x.bot ? "bot" : x.ready ? "ready" : "-"), false);
        }
        return 1;
    }

    private static int vehicle(CommandContext<CommandSourceStack> ctx, RaceVehicle v) {
        CommandSourceStack src = ctx.getSource();
        RaceRoom room = myRoom(src);
        if (room == null) return fail(src, "raceline.race.cmd.not_in_room");
        if (!mayManage(src, room)) return fail(src, "raceline.race.cmd.not_owner");
        if (room.state != RaceRoom.State.LOBBY) return fail(src, "raceline.race.cmd.already_started");
        room.vehicle = v;
        room.broadcast(Component.translatable("raceline.race.msg.vehicle", Component.translatable("raceline.race.vehicle." + v.key())));
        return 1;
    }

    private static int addBot(CommandContext<CommandSourceStack> ctx, int count) {
        CommandSourceStack src = ctx.getSource();
        RaceRoom room = myRoom(src);
        if (room == null) return fail(src, "raceline.race.cmd.not_in_room");
        if (!canCreate(src)) return denied(src);
        if (room.state != RaceRoom.State.LOBBY) return fail(src, "raceline.race.cmd.already_started");
        for (int i = 0; i < count && room.racers.size() < 24; i++) room.addBot();
        return 1;
    }

    // ---------------------------------------------------------------- records

    private static int top(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        if (!ready(src)) return 0;
        String track = string(ctx, "track");
        String shape = RaceManager.shapeOf(dim(src), track);
        for (String list : new String[]{"laps", "races"}) {
            List<RaceStore.Group> groups = RaceManager.store().groups(dim(src), track, list, shape);
            ok(src, "raceline.race.cmd.top.header." + list, track);
            if (groups.isEmpty()) ok(src, "raceline.race.cmd.top.none");
            for (RaceStore.Group g : groups) {
                Component vehicle = Component.translatable("raceline.race.vehicle." + g.vehicle());
                if (list.equals("laps")) ok(src, "raceline.race.cmd.top.group.laps", vehicle);
                else ok(src, "raceline.race.cmd.top.group.races", vehicle, g.laps());
                int i = 1;
                for (RaceStore.Entry e : g.entries()) {
                    int rank = i++;
                    src.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "%2d. %-14s %s  (%s)", rank, e.name(), RaceRoom.fmt(e.ms()), e.date())), false);
                }
            }
        }
        return 1;
    }

    // ---------------------------------------------------------------- free gates

    private static int ring(CommandContext<CommandSourceStack> ctx, double at) {
        CommandSourceStack src = ctx.getSource();
        if (!ready(src)) return 0;
        if (!canCreate(src)) return denied(src);
        String trackId = string(ctx, "track");
        Track tr = TrackLookups.server().get(dim(src), trackId);
        if (tr == null) return fail(src, "raceline.race.cmd.unknown_track", trackId);
        Vec3 p = src.getPosition();
        Vec3 look = src.getEntity() != null ? src.getEntity().getLookAngle() : new Vec3(0, 0, 1);
        double radius = dbl(ctx, "radius");
        double s = at;
        if (Double.isNaN(s)) {
            Track.Projection pr = tr.nearest(new io.github.r41r41.raceline.core.math.Vec3(p.x, p.y, p.z), 400);
            if (pr == null) return fail(src, "raceline.race.cmd.ring.far");
            s = pr.s();
        }
        List<GatePlan.Ring> rings = new ArrayList<>(RaceManager.store().readRings(dim(src), trackId));
        rings.add(new GatePlan.Ring(p.x, p.y, p.z, radius, look.x, look.y, look.z, s));
        RaceManager.store().writeRings(dim(src), trackId, rings);
        double fs = s;
        src.sendSuccess(() -> Component.translatable("raceline.race.cmd.ring.added", rings.size(), String.format(Locale.ROOT, "%.1f", fs)), false);
        return 1;
    }

    private static int gateList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        if (!ready(src)) return 0;
        String trackId = string(ctx, "track");
        List<GatePlan.Ring> rings = RaceManager.store().readRings(dim(src), trackId);
        if (rings.isEmpty()) return ok(src, "raceline.race.cmd.ring.none", trackId);
        int i = 1;
        for (GatePlan.Ring r : rings) {
            int n = i++;
            src.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "%d. (%.1f %.1f %.1f) r=%.1f at s=%.1f", n, r.x(), r.y(), r.z(), r.radius(), r.lapPos())), false);
        }
        return rings.size();
    }

    private static int gateRemove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        if (!ready(src)) return 0;
        if (!canCreate(src)) return denied(src);
        String trackId = string(ctx, "track");
        List<GatePlan.Ring> rings = new ArrayList<>(RaceManager.store().readRings(dim(src), trackId));
        int idx = integer(ctx, "index");
        if (idx < 1 || idx > rings.size()) return fail(src, "raceline.race.cmd.ring.bad_index", idx);
        rings.remove(idx - 1);
        RaceManager.store().writeRings(dim(src), trackId, rings);
        return ok(src, "raceline.race.cmd.ring.removed", idx);
    }

    private static int gateClear(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        if (!ready(src)) return 0;
        if (!canCreate(src)) return denied(src);
        RaceManager.store().writeRings(dim(src), string(ctx, "track"), List.of());
        return ok(src, "raceline.race.cmd.ring.cleared");
    }
}
