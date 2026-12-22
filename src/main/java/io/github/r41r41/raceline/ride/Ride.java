package io.github.r41r41.raceline.ride;

import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;

/**
 * Common (server + client) entry point of the ride layer. Called once from RaceLineMod.
 *
 * <p>What this layer does: carries entities on the road (player on foot, boats, horses and other mounts) by stepping
 * {@code core.motion.TrackMotion}, relays their pose, relaxes the server's movement checks for them, and (client side)
 * rolls the camera and bodies with the road.
 */
public final class Ride {
    private Ride() {}

    private static int serverErrors;

    public static void init() {
        RidePayloads.register();
        ServerPlayNetworking.registerGlobalReceiver(RidePayloads.StateC2S.TYPE,
                (payload, context) -> RideServer.onClientState(context.player(), payload.data()));
        RideCompat.onEndLevelTick(level -> {
            try {
                RideServer.tickLevel(level);
            } catch (RuntimeException ex) {
                if (serverErrors++ < 5) io.github.r41r41.raceline.RaceLineMod.LOGGER.error("[RIDE] server tick failed", ex);
            }
        });
        ServerLifecycleEvents.SERVER_STARTING.register(server -> DevTrack.install());
        ServerLifecycleEvents.SERVER_STARTED.register(server -> DevTrack.install());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> RideServer.reset());
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> registerCommands(dispatcher));
        DevTrack.install();
        DevScenario.init();
    }

    private static void registerCommands(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("raceline")
                .then(Commands.literal("dev")
                        .requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.literal("autopilot")
                                .then(Commands.literal("on").executes(ctx -> autopilot(ctx.getSource(), true)))
                                .then(Commands.literal("off").executes(ctx -> autopilot(ctx.getSource(), false))))));
    }

    private static int autopilot(CommandSourceStack src, boolean on) {
        ServerPlayer p = src.getPlayer();
        if (p == null) {
            src.sendFailure(Component.translatable("raceline.ride.command.player_only"));
            return 0;
        }
        RideServer.setAutopilot(p, on);
        src.sendSuccess(() -> Component.translatable(on ? "raceline.ride.autopilot.on" : "raceline.ride.autopilot.off"), false);
        return 1;
    }
}
