package io.github.r41r41.raceline;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.StringReader;
//? if <26.1
//import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
//? if >=26.1
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.player.Player;

import java.util.function.Predicate;

/**
 * Making courses needs commands to be allowed (permission level 2). Whoever lacks that is told here how to get it, in the words
 * of the game's own menus: the game itself only says "Incorrect argument for command", which looks as if the mod was broken.
 */
public final class Cheats {
    private Cheats() {}

    public static final Predicate<CommandSourceStack> ALLOWED = Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER));

    /** The opposite of {@link #ALLOWED}, as a check of the game's own kind: the game takes no other condition on a command from 26.4 on. */
    private static final Predicate<CommandSourceStack> LACKING = Commands.hasPermission(new PermissionCheck() {
        @Override
        public boolean check(PermissionSet has) { return !has.hasPermission(Permissions.COMMANDS_GAMEMASTER); }

        @Override
        public MapCodec<? extends PermissionCheck> codec() { return MapCodec.unit(this); }
    });

    public static boolean allowed(Player p) { return p.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER); }

    /** owner: this is the player's own world (single player, or the host of a LAN world). */
    public static MutableComponent how(boolean owner, String player) {
        if (!owner) return Component.translatable("raceline.cheats.how_server", player);
        //? if >=26.1 {
        return Component.translatable("raceline.cheats.how_menu", Component.translatable("options.worldOptions.button"), Component.translatable("selectWorld.allowCommands"), Component.translatable("menu.multiplayerOptions.applyChanges"));
        //?} else {
        /*return Component.translatable("raceline.cheats.how_lan", Component.translatable("menu.shareToLan"), Component.translatable("selectWorld.allowCommands"), Component.translatable("lanServer.start"));
        *///?}
    }

    public static MutableComponent title() { return Component.translatable("raceline.cheats.title"); }

    public static void tell(ServerPlayer p) {
        var server = p.level().getServer();
        p.sendSystemMessage(title().withStyle(ChatFormatting.RED));
        p.sendSystemMessage(how(!server.isDedicatedServer() && server.isSingleplayerOwner(p.nameAndId()), p.getPlainTextName()).withStyle(ChatFormatting.YELLOW));
    }

    /** The answer to a command that is not allowed. */
    public static int deny(CommandSourceStack src) {
        ServerPlayer p = src.getPlayer();
        if (p != null) tell(p);
        else src.sendFailure(title());
        return 0;
    }

    /** A command without arguments, for those who make courses. */
    public static LiteralArgumentBuilder<CommandSourceStack> command(String name, Command<CommandSourceStack> run) {
        return Commands.literal(name).executes(guarded(run));
    }

    /** A branch for those who make courses. Everyone may write it, but only who is allowed gets anything done: all others are told how to be allowed. */
    @SafeVarargs
    public static LiteralArgumentBuilder<CommandSourceStack> branch(String name, ArgumentBuilder<CommandSourceStack, ?>... children) {
        LiteralArgumentBuilder<CommandSourceStack> b = Commands.literal(name);
        for (ArgumentBuilder<CommandSourceStack, ?> c : children) b.then(c);
        return open(b.build());
    }

    /**
     * The words are open to everyone, with a check in front of what they do. (The game looks at no other branch once a word fits, so a
     * word that is closed ends in "Incorrect argument for command".) The arguments, with all that is behind them, are closed as usual;
     * in their place, others have one argument that takes whatever they write and answers with {@link #deny}.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> open(LiteralCommandNode<CommandSourceStack> word) {
        LiteralArgumentBuilder<CommandSourceStack> b = Commands.literal(word.getLiteral()).executes(guarded(word.getCommand()));
        for (CommandNode<CommandSourceStack> c : word.getChildren()) {
            if (c instanceof LiteralCommandNode<CommandSourceStack> w) {
                b.then(open(w));
                continue;
            }
            ArgumentBuilder<CommandSourceStack, ?> a = c.createBuilder().requires(ALLOWED);
            for (CommandNode<CommandSourceStack> x : c.getChildren()) a.then(x);
            b.then(a);
        }
        //? if >=26.1 {
        var rest = StringArgument.greedyString();
        //?} else {
        /*var rest = StringArgumentType.greedyString();
        *///?}
        return b.then(Commands.argument("needs_cheats", rest).requires(LACKING).executes(ctx -> deny(ctx.getSource())));
    }

    /** run: null where the command is not complete yet. */
    private static Command<CommandSourceStack> guarded(Command<CommandSourceStack> run) {
        return ctx -> {
            if (!ALLOWED.test(ctx.getSource())) return deny(ctx.getSource());
            if (run != null) return run.run(ctx);
            StringReader end = new StringReader(ctx.getInput());
            end.setCursor(end.getTotalLength());
            throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownCommand().createWithContext(end);
        };
    }
}
