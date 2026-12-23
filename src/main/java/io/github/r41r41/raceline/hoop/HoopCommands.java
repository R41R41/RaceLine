package io.github.r41r41.raceline.hoop;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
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
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.hoop.logic.DemoHoops;
import io.github.r41r41.raceline.hoop.logic.Hoop;
import io.github.r41r41.raceline.hoop.logic.HoopCourse;
import io.github.r41r41.raceline.hoop.logic.HoopRecords;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/** {@code /raceline hoop ...}. Everybody can start, stop and look; changing courses and starting others needs the permission of a game master. */
final class HoopCommands {
    private HoopCommands() {}

    private static final SuggestionProvider<CommandSourceStack> COURSES = courseSuggestions();

    private static SuggestionProvider<CommandSourceStack> courseSuggestions() {
        //? if >=26.1 {
        ServerOnlyCustomSuggestion s = (server, ctx, builder) -> {
            for (HoopCourse c : HoopServer.courses()) builder.suggest(c.id());
            return builder.buildFuture();
        };
        return s.toBrigadier();
        //?} else {
        /*return (ctx, builder) -> {
            for (HoopCourse c : HoopServer.courses()) builder.suggest(c.id());
            return builder.buildFuture();
        };
        *///?}
    }

    // 26.x has its own wrappers of Brigadier's argument types
    //? if >=26.1 {
    private static ArgumentType<String> word() { return StringArgument.word(); }

    private static ArgumentType<Integer> integer(int min, int max) { return IntegerArgument.integer(min, max); }

    private static ArgumentType<Double> dbl(double min, double max) { return DoubleArgument.doubleArg(min, max); }

    private static String string(CommandContext<CommandSourceStack> ctx, String name) { return StringArgument.getString(ctx, name); }

    private static int integer(CommandContext<CommandSourceStack> ctx, String name) { return IntegerArgument.getInteger(ctx, name); }

    private static double dbl(CommandContext<CommandSourceStack> ctx, String name) { return DoubleArgument.getDouble(ctx, name); }
    //?} else {
    /*private static ArgumentType<String> word() { return StringArgumentType.word(); }

    private static ArgumentType<Integer> integer(int min, int max) { return IntegerArgumentType.integer(min, max); }

    private static ArgumentType<Double> dbl(double min, double max) { return DoubleArgumentType.doubleArg(min, max); }

    private static String string(CommandContext<CommandSourceStack> ctx, String name) { return StringArgumentType.getString(ctx, name); }

    private static int integer(CommandContext<CommandSourceStack> ctx, String name) { return IntegerArgumentType.getInteger(ctx, name); }

    private static double dbl(CommandContext<CommandSourceStack> ctx, String name) { return DoubleArgumentType.getDouble(ctx, name); }
    *///?}

    private static RequiredArgumentBuilder<CommandSourceStack, String> course() { return Commands.argument("course", word()).suggests(COURSES); }

    static void register(CommandDispatcher<CommandSourceStack> d) {
        Predicate<CommandSourceStack> master = Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER));
        LiteralArgumentBuilder<CommandSourceStack> hoop = Commands.literal("hoop");
        // for everybody
        hoop.then(Commands.literal("list").executes(HoopCommands::list));
        hoop.then(Commands.literal("top").then(course().executes(HoopCommands::top)));
        hoop.then(Commands.literal("quit").executes(HoopCommands::quit));
        hoop.then(Commands.literal("start").then(course()
                .executes(ctx -> {
                    ServerPlayer p = player(ctx);
                    return p == null ? 0 : start(ctx, List.of(p));
                })
                .then(Commands.argument("players", EntityArgument.players()).requires(master)
                        .executes(ctx -> start(ctx, EntityArgument.getPlayers(ctx, "players"))))));
        // for those who make courses
        hoop.then(Commands.literal("wand").requires(master).executes(HoopCommands::wand));
        hoop.then(Commands.literal("demo").requires(master).then(Commands.argument("course", word()).executes(HoopCommands::demo)));
        hoop.then(Commands.literal("add").requires(master).then(course()
                .then(Commands.argument("radius", dbl(Hoop.MIN_RADIUS, Hoop.MAX_RADIUS)).executes(ctx -> add(ctx, 10))
                        .then(Commands.argument("points", integer(1, Hoop.MAX_POINTS)).executes(ctx -> add(ctx, integer(ctx, "points")))))));
        hoop.then(Commands.literal("remove").requires(master).then(course()
                .then(Commands.argument("number", integer(1, HoopCourse.MAX_HOOPS)).executes(ctx -> {
                    int n = integer(ctx, "number");
                    HoopCourse c = HoopServer.course(string(ctx, "course"));
                    return c != null && n > c.size() ? fail(ctx, "raceline.hoop.msg.no_hoop", n) : change(ctx, x -> x.remove(n - 1));
                }))));
        LiteralArgumentBuilder<CommandSourceStack> mode = Commands.literal("mode").requires(master);
        mode.then(course().then(Commands.literal("time").executes(ctx -> change(ctx, c -> c.withMode(HoopCourse.Mode.TIME))))
                .then(Commands.literal("score").executes(ctx -> change(ctx, c -> c.withMode(HoopCourse.Mode.SCORE)))));
        hoop.then(mode);
        hoop.then(Commands.literal("order").requires(master).then(course()
                .then(Commands.literal("on").executes(ctx -> change(ctx, c -> c.withOrdered(true))))
                .then(Commands.literal("off").executes(ctx -> change(ctx, c -> c.withOrdered(false))))));
        hoop.then(Commands.literal("seconds").requires(master).then(course()
                .then(Commands.argument("seconds", integer(0, HoopCourse.MAX_SECONDS)).executes(ctx -> change(ctx, c -> c.withSeconds(integer(ctx, "seconds")))))));
        hoop.then(Commands.literal("rename").requires(master).then(course()
                .then(Commands.argument("name", word()).executes(HoopCommands::rename))));
        hoop.then(Commands.literal("delete").requires(master).then(course().executes(HoopCommands::delete)));
        d.register(Commands.literal("raceline").then(hoop));
    }

    // ---------------------------------------------------------------- helpers

    private static int fail(CommandContext<CommandSourceStack> ctx, String key, Object... args) {
        ctx.getSource().sendFailure(Component.translatable(key, args));
        return 0;
    }

    private static int ok(CommandContext<CommandSourceStack> ctx, String key, Object... args) {
        ctx.getSource().sendSuccess(() -> Component.translatable(key, args), false);
        return 1;
    }

    private static ServerPlayer player(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p == null) fail(ctx, "raceline.race.cmd.player_only");
        return p;
    }

    /** The course that was named; tells the player if there is none. */
    private static HoopCourse named(CommandContext<CommandSourceStack> ctx) {
        String id = string(ctx, "course");
        HoopCourse c = HoopServer.ready() ? HoopServer.course(id) : null;
        if (c == null) fail(ctx, "raceline.hoop.msg.unknown", id);
        return c;
    }

    private static int save(CommandContext<CommandSourceStack> ctx, String oldId, HoopCourse c) {
        String err = HoopServer.put(ctx.getSource().getServer(), oldId, c);
        return err != null ? fail(ctx, err, c.id()) : ok(ctx, "raceline.hoop.cmd.saved", c.id(), c.size(), rules(c));
    }

    private static int change(CommandContext<CommandSourceStack> ctx, UnaryOperator<HoopCourse> f) {
        HoopCourse c = named(ctx);
        return c == null ? 0 : save(ctx, "", f.apply(c));
    }

    /** "for time, any order" / "for points, 60 s" */
    static Component rules(HoopCourse c) {
        Component order = Component.translatable(c.ordered() ? "raceline.hoop.ordered" : "raceline.hoop.any_order");
        return c.mode() == HoopCourse.Mode.TIME ? Component.translatable("raceline.hoop.rules.time", order)
                : c.seconds() == 0 ? Component.translatable("raceline.hoop.rules.score_free", order) : Component.translatable("raceline.hoop.rules.score", c.seconds(), order);
    }

    // ---------------------------------------------------------------- commands

    private static int list(CommandContext<CommandSourceStack> ctx) {
        Collection<HoopCourse> all = HoopServer.courses();
        if (all.isEmpty()) return ok(ctx, "raceline.hoop.cmd.none");
        for (HoopCourse c : all) ok(ctx, "raceline.hoop.cmd.entry", c.id(), c.size(), rules(c));
        return all.size();
    }

    private static int top(CommandContext<CommandSourceStack> ctx) {
        HoopCourse c = named(ctx);
        if (c == null) return 0;
        List<HoopRecords.Entry> t = HoopServer.table(c);
        ok(ctx, "raceline.hoop.chat.board", c.id());
        if (t.isEmpty()) return ok(ctx, "raceline.race.cmd.top.none");
        int i = 1;
        for (HoopRecords.Entry e : t) ok(ctx, "raceline.hoop.cmd.top", i++, e.name(), HoopServer.value(c, e.value()), Component.translatable("raceline.hoop.how." + e.how()), e.date());
        return t.size();
    }

    private static int start(CommandContext<CommandSourceStack> ctx, Collection<ServerPlayer> players) {
        String id = string(ctx, "course");
        String err = HoopServer.start(ctx.getSource().getServer(), id, players);
        return err != null ? fail(ctx, err, id) : ok(ctx, "raceline.hoop.cmd.start", id, players.size());
    }

    private static int quit(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer p = player(ctx);
        return p == null ? 0 : HoopServer.quit(p) ? 1 : fail(ctx, "raceline.hoop.msg.no_run");
    }

    private static int wand(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer p = player(ctx);
        if (p == null) return 0;
        p.addItem(new ItemStack(HoopItems.WAND));
        return ok(ctx, "raceline.hoop.cmd.wand");
    }

    private static int demo(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        String id = string(ctx, "course");
        if (!HoopServer.ready()) return fail(ctx, "raceline.race.cmd.not_ready");
        if (HoopServer.course(id) != null) return fail(ctx, "raceline.hoop.msg.name_taken", id);
        ServerPlayer p = player(ctx);
        if (p == null) return 0;
        ServerLevel level = p.level();
        net.minecraft.world.phys.Vec3 at = p.getEyePosition(), look = p.getLookAngle();
        List<Hoop> hoops = DemoHoops.build(level.dimension().identifier().toString(), new Vec3(at.x, at.y, at.z), new Vec3(look.x, look.y, look.z), (x, z) -> {
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            level.getChunk(bx >> 4, bz >> 4); // the height is only known where the world is loaded
            return level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
        });
        return save(ctx, "", HoopCourse.empty(id).withHoops(hoops));
    }

    /** A hoop where the command is run, facing the way it looks ("execute positioned ... rotated ..." works too). */
    private static int add(CommandContext<CommandSourceStack> ctx, int points) {
        CommandSourceStack src = ctx.getSource();
        if (!HoopServer.ready()) return fail(ctx, "raceline.race.cmd.not_ready");
        String id = string(ctx, "course");
        net.minecraft.world.phys.Vec3 at = src.getPosition(), look = net.minecraft.world.phys.Vec3.directionFromRotation(src.getRotation());
        // a player means "around me", not "around my feet"
        if (src.getEntity() instanceof ServerPlayer p && at.equals(p.position())) at = p.getBoundingBox().getCenter();
        HoopCourse c = HoopServer.course(id);
        Hoop h = new Hoop(src.getLevel().dimension().identifier().toString(), new Vec3(at.x, at.y, at.z), dbl(ctx, "radius"), new Vec3(look.x, look.y, look.z), points);
        return save(ctx, "", (c == null ? HoopCourse.empty(id) : c).insert(-1, h));
    }

    private static int rename(CommandContext<CommandSourceStack> ctx) {
        HoopCourse c = named(ctx);
        return c == null ? 0 : save(ctx, c.id(), c.withId(string(ctx, "name")));
    }

    private static int delete(CommandContext<CommandSourceStack> ctx) {
        HoopCourse c = named(ctx);
        if (c == null) return 0;
        HoopServer.remove(ctx.getSource().getServer(), c.id());
        return ok(ctx, "raceline.hoop.msg.deleted", c.id());
    }
}
