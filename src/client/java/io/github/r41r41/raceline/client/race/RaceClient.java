package io.github.r41r41.raceline.client.race;

import com.mojang.brigadier.CommandDispatcher;
import io.github.r41r41.raceline.core.motion.Input;
import io.github.r41r41.raceline.race.RacePayloads;
import io.github.r41r41.raceline.race.logic.Pilot;
import io.github.r41r41.raceline.client.ride.RideClientNet;
import io.github.r41r41.raceline.ride.RideApi;
import io.github.r41r41.raceline.ride.RideDriver;
import io.github.r41r41.raceline.ride.RideRuntime;
import io.github.r41r41.raceline.ride.RideSession;
import io.github.r41r41.raceline.ride.RideStateData;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
//? if >=26.1 {
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
//?} else {
/*import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
*///?}
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;

import java.util.function.Consumer;

/**
 * Client entry point of the race layer. Called once from RaceLineClient.
 *
 * <p>Receives what the server says about the race (HUD numbers, gate plan, ghost, result), draws the panel and the gates / ghost,
 * and holds the vehicle still before GO (through the ride layer's input filter).
 */
public final class RaceClient {
    private RaceClient() {}

    private static final String DEV_CAM_FILE = System.getProperty("raceline.devCamFile");
    private static final String DEV_CAMERA = System.getProperty("raceline.devRaceCamera");

    public static void init() {
        RaceClientConfig.load();
        io.github.r41r41.raceline.race.DevStop.hook = () -> net.minecraft.client.Minecraft.getInstance().execute(() -> net.minecraft.client.Minecraft.getInstance().stop());
        if (DEV_CAM_FILE != null) {
            // development: the camera is chosen by the text in this file (first | back | front), read twice a second
            net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(mc -> {
                if (mc.player == null || mc.level == null || mc.level.getGameTime() % 10 != 0) return;
                if (mc.level.getGameTime() % 40 == 0) io.github.r41r41.raceline.RaceLineMod.LOGGER.info("[RACEFPS] fps={}", mc.getFps()); // dev only (this handler runs with devCamFile)
                try {
                    java.nio.file.Path f = java.nio.file.Path.of(DEV_CAM_FILE);
                    if (!java.nio.file.Files.exists(f)) return;
                    String v = java.nio.file.Files.readString(f).trim();
                    net.minecraft.client.CameraType ct = v.equals("first") ? net.minecraft.client.CameraType.FIRST_PERSON : v.equals("front") ? net.minecraft.client.CameraType.THIRD_PERSON_FRONT : net.minecraft.client.CameraType.THIRD_PERSON_BACK;
                    if (mc.options.getCameraType() != ct) mc.options.setCameraType(ct);
                } catch (java.io.IOException | RuntimeException ignored) {
                }
            });
        }
        RideApi.setClientInputFilter(RaceClient::filterInput);
        ClientPlayNetworking.registerGlobalReceiver(RacePayloads.HudS2C.TYPE, (payload, ctx) -> {
            RacePayloads.Hud before = RaceClientState.hud;
            RaceClientState.setHud(payload.hud());
            if (payload.hud().phase() == RacePayloads.PHASE_NONE && before != null && before.phase() != RacePayloads.PHASE_NONE) {
                io.github.r41r41.raceline.client.ride.RideClient.forgetRide(); // the race closed and took the vehicle
            }
            // development: choose the camera when a race starts (-Draceline.devRaceCamera=third|first), for the screenshots
            if (DEV_CAMERA != null && payload.hud().phase() == RacePayloads.PHASE_PLACING && (before == null || before.phase() == RacePayloads.PHASE_NONE)) {
                ctx.client().options.setCameraType(DEV_CAMERA.equals("third") ? net.minecraft.client.CameraType.THIRD_PERSON_BACK : net.minecraft.client.CameraType.FIRST_PERSON);
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(RacePayloads.InfoS2C.TYPE, (payload, ctx) -> RaceClientState.info = payload.active() ? payload : null);
        ClientPlayNetworking.registerGlobalReceiver(RacePayloads.GhostS2C.TYPE, (payload, ctx) -> {
            RaceClientState.ghost = payload.data();
            RaceClientState.ghostLapMs = payload.lapMs();
        });
        ClientPlayNetworking.registerGlobalReceiver(RacePayloads.ResultS2C.TYPE, (payload, ctx) -> {
            RaceClientState.result = payload;
            RaceClientState.resultNano = System.nanoTime();
        });
        ClientPlayNetworking.registerGlobalReceiver(RacePayloads.RacersS2C.TYPE, (payload, ctx) -> RaceClientState.otherRacers = payload.ids());
        ClientPlayNetworking.registerGlobalReceiver(RacePayloads.PlaceS2C.TYPE, (payload, ctx) -> { RaceClientState.placeNano = System.nanoTime(); io.github.r41r41.raceline.client.ride.RideClient.forgetRide(); endLocalRides(ctx.client()); });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            RaceClientState.hud = null;
            RaceClientState.info = null;
            RaceClientState.result = null;
            RaceClientState.ghost = new float[0];
        });
        HudHook.register();
        RaceRenderHook.register();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> registerCommands(dispatcher));
    }

    /** Before GO: no input. Dev autopilot in a race: its steering, but the speed governor instead of full throttle. */
    private static Input filterInput(Input in) {
        if (RaceClientState.frozen()) return Input.NONE;
        if (RideClientNet.autopilot && RaceClientState.inRace() && in.throttle() > 0) {
            Minecraft mc = Minecraft.getInstance();
            RideSession s = mc.player == null ? null : RideRuntime.carrier(mc.player);
            if (s != null && s.state != null && s.state.onTrack) return new Input(s.state.speed() < Pilot.DEFAULT_SPEED ? 1.0 : 0.0, in.steer());
        }
        return in;
    }

    /** The server is about to teleport us onto the grid: stop riding the road here first, or the road would put us back. */
    private static void endLocalRides(Minecraft mc) {
        if (mc.player == null) return;
        io.github.r41r41.raceline.portal.PortalTransit.end();
        for (Entity e : new Entity[]{mc.player, mc.player.getVehicle()}) {
            if (e == null) continue;
            RideSession s = RideRuntime.session(e, true);
            // a few blocks from here to the grid would be read as a running start
            s.stillUntil = e.level().getGameTime() + 10;
            if (s.state != null) {
                RideDriver.end(e, s, "race_place", "client");
                RideClientNet.send(RideStateData.inactive(e.getId()));
                s.cooldownTrack = null; // put on the same road again: it must hold them at once
            }
            e.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        }
        io.github.r41r41.raceline.client.ride.RideLook.leaveNow(mc.player);
    }

    private static void registerCommands(CommandDispatcher<FabricClientCommandSource> d) {
        d.register(toggle("raceghost", "raceline.race.client.ghost", RaceClientConfig::setGhost));
        d.register(toggle("racehud", "raceline.race.client.hud", RaceClientConfig::setHud));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<FabricClientCommandSource> toggle(String name, String key, Consumer<Boolean> set) {
        return literal(name)
                .then(literal("on").executes(ctx -> {
                    set.accept(true);
                    ctx.getSource().sendFeedback(Component.translatable(key + ".on"));
                    return 1;
                }))
                .then(literal("off").executes(ctx -> {
                    set.accept(false);
                    ctx.getSource().sendFeedback(Component.translatable(key + ".off"));
                    return 1;
                }));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<FabricClientCommandSource> literal(String name) {
        //? if >=26.1 {
        return ClientCommands.literal(name);
        //?} else {
        /*return ClientCommandManager.literal(name);
        *///?}
    }
}
