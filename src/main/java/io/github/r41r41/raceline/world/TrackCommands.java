package io.github.r41r41.raceline.world;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
//? if >=26.1 {
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
//?} else {
/*import com.mojang.brigadier.arguments.StringArgumentType;
*///?}
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import io.github.r41r41.raceline.Cheats;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * `/raceline track ...`（権限レベル 2 以上）。エディタができるまでの道具で、試験にも使う。
 * <ul>
 *   <li>`demo &lt;id&gt;`: 足元から見本のコースを作る</li>
 *   <li>`list` / `remove &lt;id&gt;` / `info &lt;id&gt;`</li>
 *   <li>`export &lt;id&gt;`: ワールドの `raceline/export/&lt;id&gt;.json` へ書く</li>
 *   <li>`import &lt;file&gt;`: `raceline/export/` の中のファイルを、今いるディメンションへ読み込む</li>
 * </ul>
 */
final class TrackCommands {
    private TrackCommands() {}

    /** 道の名前の候補（そのディメンションの道）。26.x は Mojang の「サーバーだけの候補」の型で包む。 */
    private static final SuggestionProvider<CommandSourceStack> IDS = idSuggestions();

    private static SuggestionProvider<CommandSourceStack> idSuggestions() {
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
                for (Track tr : t.tracks(dimOf(ctx.getSource()))) builder.suggest(tr.id());
            }
            return builder.buildFuture();
        };
        *///?}
    }

    static void register(CommandDispatcher<CommandSourceStack> d) {
        // The permission is on "track", not on the root, so other layers can put commands for everyone under /raceline.
        d.register(Commands.literal("raceline")
                .then(Cheats.branch("track",
                        Commands.literal("demo")
                                .then(Commands.literal("portal")
                                        .executes(ctx -> demoPortal(ctx, "portal_demo", false))
                                        .then(Commands.argument("id", word()).executes(ctx -> demoPortal(ctx, string(ctx, "id"), false))))
                                .then(Commands.literal("portal_nether")
                                        .executes(ctx -> demoPortal(ctx, "portal_nether", true))
                                        .then(Commands.argument("id", word()).executes(ctx -> demoPortal(ctx, string(ctx, "id"), true))))
                                .then(Commands.argument("id", word()).executes(ctx -> demo(ctx, false))
                                        .then(Commands.literal("here").executes(ctx -> demo(ctx, true)))),
                        Commands.literal("portal")
                                .then(Commands.literal("connect")
                                        .then(Commands.argument("id", word()).suggests(IDS).executes(TrackCommands::portalConnect))),
                        Commands.literal("list").executes(TrackCommands::list),
                        Commands.literal("remove")
                                .then(Commands.argument("id", word()).suggests(IDS).executes(TrackCommands::remove)),
                        Commands.literal("export")
                                .then(Commands.argument("id", word()).suggests(IDS).executes(TrackCommands::export)),
                        Commands.literal("import")
                                .then(Commands.argument("file", greedy()).executes(TrackCommands::importFile)),
                        Commands.literal("info")
                                .then(Commands.argument("id", word()).suggests(IDS).executes(TrackCommands::info)))));
    }

    // 26.x は Brigadier の引数の型をそのまま使えず、Mojang の包み（StringArgument）を使う。
    private static ArgumentType<String> word() {
        //? if >=26.1 {
        return StringArgument.word();
        //?} else {
        /*return StringArgumentType.word();
        *///?}
    }

    private static ArgumentType<String> greedy() {
        //? if >=26.1 {
        return StringArgument.greedyString();
        //?} else {
        /*return StringArgumentType.greedyString();
        *///?}
    }

    private static String string(CommandContext<CommandSourceStack> ctx, String name) {
        //? if >=26.1 {
        return StringArgument.getString(ctx, name);
        //?} else {
        /*return StringArgumentType.getString(ctx, name);
        *///?}
    }

    private static String dimOf(CommandSourceStack src) {
        return src.getLevel().dimension().identifier().toString();
    }

    private static int fail(CommandSourceStack src, String key, Object... args) {
        src.sendFailure(Component.translatable(key, args));
        return 0;
    }

    private static int ok(CommandSourceStack src, String key, Object... args) {
        src.sendSuccess(() -> Component.translatable(key, args), true);
        return 1;
    }

    private static String fmt(double v) { return String.format(java.util.Locale.ROOT, "%.1f", v); }

    /** here: 地形を見ずに、ちょうど足元から。普段は、地形や木に突っ込まない高さまで持ち上げる。 */
    private static int demo(CommandContext<CommandSourceStack> ctx, boolean here) {
        CommandSourceStack src = ctx.getSource();
        ServerTracks tracks = ServerTracks.current();
        if (tracks == null) return fail(src, "raceline.world.cmd.no_server");
        String id = string(ctx, "id");
        if (!ServerTracks.validId(id)) return fail(src, "raceline.world.cmd.bad_id", id);
        net.minecraft.world.phys.Vec3 p = src.getPosition();
        net.minecraft.world.phys.Vec3 look = src.getEntity() != null ? src.getEntity().getLookAngle() : new net.minecraft.world.phys.Vec3(0, 0, 1);
        Track t;
        try {
            // 足元より少し上（地面と重ならない高さ）から、見ている向きへ
            Vec3 at = new Vec3(p.x, p.y + 0.4, p.z), forward = new Vec3(look.x, 0, look.z);
            t = here ? DemoTracks.build(id, at, forward) : DemoTracks.build(id, at, forward, Ground.of(src.getLevel()));
        } catch (RuntimeException e) {
            return fail(src, "raceline.world.cmd.failed", String.valueOf(e.getMessage()));
        }
        boolean replaced = tracks.put(dimOf(src), t);
        ok(src, replaced ? "raceline.world.cmd.demo.replaced" : "raceline.world.cmd.demo.done",
                id, fmt(t.length()), t.nodes().size());
        long up = Math.round(t.nodes().get(0).pos().y() - p.y);
        return up < 1 ? 1 : ok(src, "raceline.world.cmd.demo.above", up);
    }

    /** 見本のコース（ポータル 2 組）。ポータルMOD が無ければ作れない。 */
    private static int demoPortal(CommandContext<CommandSourceStack> ctx, String id, boolean nether) {
        CommandSourceStack src = ctx.getSource();
        if (!ServerTracks.validId(id)) return fail(src, "raceline.world.cmd.bad_id", id);
        net.minecraft.world.phys.Vec3 look = src.getEntity() != null ? src.getEntity().getLookAngle() : new net.minecraft.world.phys.Vec3(0, 0, 1);
        double[] len = new double[3];
        String err;
        try {
            err = nether ? io.github.r41r41.raceline.portal.PortalDemo.buildNether(src.getLevel(), id, src.getPosition(), look, len)
                    : io.github.r41r41.raceline.portal.PortalDemo.build(src.getLevel(), id, src.getPosition(), look, len);
        } catch (RuntimeException e) {
            return fail(src, "raceline.world.cmd.failed", String.valueOf(e.getMessage()));
        }
        if (err != null) return fail(src, err);
        ok(src, "raceline.world.cmd.demo_portal.done", id + "_a", fmt(len[0]), id + "_b", fmt(len[1]));
        return len[2] < 1 ? 1 : ok(src, "raceline.world.cmd.demo.above", (int) len[2]);
    }

    /** 道の終わりを、近くのポータルへつなぐ。 */
    private static int portalConnect(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerTracks tracks = ServerTracks.current();
        if (tracks == null) return fail(src, "raceline.world.cmd.no_server");
        String id = string(ctx, "id");
        Track t = tracks.get(dimOf(src), id);
        if (t == null) return fail(src, "raceline.world.cmd.missing", id);
        io.github.r41r41.raceline.portal.PortalConnect.Result r = io.github.r41r41.raceline.portal.PortalConnect.connectEnd(src.getLevel(), tracks, t);
        return r.ok() ? ok(src, r.key(), r.args()) : fail(src, r.key(), r.args());
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerTracks tracks = ServerTracks.current();
        if (tracks == null) return fail(src, "raceline.world.cmd.no_server");
        var all = tracks.tracks(dimOf(src));
        if (all.isEmpty()) return ok(src, "raceline.world.cmd.list.empty", dimOf(src));
        ok(src, "raceline.world.cmd.list.header", all.size(), dimOf(src));
        for (Track t : all) {
            src.sendSuccess(() -> Component.translatable("raceline.world.cmd.list.entry", t.id(), fmt(t.length()),
                    t.nodes().size(), Component.translatable(t.closed() ? "raceline.world.closed" : "raceline.world.open")), false);
        }
        return all.size();
    }

    private static int remove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerTracks tracks = ServerTracks.current();
        if (tracks == null) return fail(src, "raceline.world.cmd.no_server");
        String id = string(ctx, "id");
        if (!tracks.remove(dimOf(src), id)) return fail(src, "raceline.world.cmd.missing", id);
        return ok(src, "raceline.world.cmd.remove.done", id);
    }

    private static int info(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerTracks tracks = ServerTracks.current();
        if (tracks == null) return fail(src, "raceline.world.cmd.no_server");
        String id = string(ctx, "id");
        Track t = tracks.get(dimOf(src), id);
        if (t == null) return fail(src, "raceline.world.cmd.missing", id);
        Map<SurfaceType, Integer> count = new EnumMap<>(SurfaceType.class);
        for (Track.Node n : t.nodes()) count.merge(n.surface(), 1, Integer::sum);
        ok(src, "raceline.world.cmd.info", id, fmt(t.length()), t.nodes().size(), t.junctions().size(),
                Component.translatable(t.closed() ? "raceline.world.closed" : "raceline.world.open"));
        src.sendSuccess(() -> Component.translatable("raceline.world.cmd.info.surfaces", count.toString()), false);
        return 1;
    }

    private static int export(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerTracks tracks = ServerTracks.current();
        if (tracks == null) return fail(src, "raceline.world.cmd.no_server");
        String id = string(ctx, "id");
        Track t = tracks.get(dimOf(src), id);
        if (t == null) return fail(src, "raceline.world.cmd.missing", id);
        Path f = tracks.exportDir().resolve(id + ".json");
        try {
            Files.createDirectories(f.getParent());
            Files.writeString(f, TrackJson.write(t, dimOf(src), true), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return fail(src, "raceline.world.cmd.io_failed", String.valueOf(e.getMessage()));
        }
        return ok(src, "raceline.world.cmd.export.done", id, f.toString());
    }

    private static int importFile(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerTracks tracks = ServerTracks.current();
        if (tracks == null) return fail(src, "raceline.world.cmd.no_server");
        String name = string(ctx, "file").trim();
        if (name.startsWith("\"") && name.endsWith("\"") && name.length() >= 2) name = name.substring(1, name.length() - 1);
        Path dir = tracks.exportDir().toAbsolutePath().normalize();
        Path f = dir.resolve(name.endsWith(".json") ? name : name + ".json").normalize();
        if (!f.startsWith(dir)) return fail(src, "raceline.world.cmd.import.outside", name);
        if (!Files.isRegularFile(f)) return fail(src, "raceline.world.cmd.import.missing", f.toString());
        Track t;
        try {
            t = TrackJson.read(Files.readString(f, StandardCharsets.UTF_8)).track();
        } catch (IOException | IllegalArgumentException e) {
            return fail(src, "raceline.world.cmd.failed", String.valueOf(e.getMessage()));
        }
        if (!ServerTracks.validId(t.id())) return fail(src, "raceline.world.cmd.bad_id", t.id());
        boolean replaced = tracks.put(dimOf(src), t);
        return ok(src, replaced ? "raceline.world.cmd.import.replaced" : "raceline.world.cmd.import.done",
                t.id(), fmt(t.length()), t.nodes().size());
    }
}
