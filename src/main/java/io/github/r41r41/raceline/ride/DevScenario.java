package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.math.Vec3;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Development only: {@code -Draceline.devScenario=boat|walk} puts every joining player on the dev circuit a while after joining
 * (boat: summon an oak boat just above the start of the band and mount it; walk: stand on it), with the autopilot on, so a
 * ride can be tested without typing anything. Uses the server's own command source, so no permission is needed.
 *
 * <p>Steps are spread over a few seconds so the client has the chunks and the boat before it is asked to ride it.
 */
public final class DevScenario {
    private DevScenario() {}

    private static final String MODE = System.getProperty("raceline.devScenario", "");
    private static final int DELAY = Integer.getInteger("raceline.devScenarioDelay", 60);
    private static final List<Pending> PENDING = new ArrayList<>();

    private static final class Pending {
        final UUID player;
        final int joinTick;
        int stage;

        Pending(UUID player, int joinTick) {
            this.player = player;
            this.joinTick = joinTick;
        }
    }

    public static void init() {
        if (MODE.isBlank()) return;
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            synchronized (PENDING) { PENDING.add(new Pending(handler.getPlayer().getUUID(), server.getTickCount())); }
        });
        RideCompat.onEndLevelTick(level -> {
            MinecraftServer server = level.getServer();
            if (level != server.overworld()) return;
            synchronized (PENDING) {
                var it = PENDING.iterator();
                while (it.hasNext()) {
                    Pending p = it.next();
                    ServerPlayer pl = server.getPlayerList().getPlayer(p.player);
                    if (pl == null) {
                        it.remove();
                        continue;
                    }
                    int age = server.getTickCount() - p.joinTick;
                    if (p.stage == 0 && age >= DELAY) {
                        stageTeleport(server, pl);
                        p.stage = 1;
                    } else if (p.stage == 1 && age >= DELAY + 50 && MODE.equals("boat")) {
                        run(server, src(server, pl), String.format(Locale.ROOT, "summon minecraft:oak_boat %f %f %f {Rotation:[0f,0f],Tags:[\"raceline_dev_%s\"]}", x(), y(), z(), tag(pl)));
                        p.stage = 2;
                    } else if (p.stage == 2 && age >= DELAY + 80) {
                        run(server, src(server, pl), "ride @s mount @e[type=minecraft:oak_boat,tag=raceline_dev_" + tag(pl) + ",limit=1,sort=nearest]");
                        it.remove();
                    } else if (p.stage == 1 && !MODE.equals("boat")) {
                        it.remove();
                    }
                }
            }
        });
    }

    private static String tag(ServerPlayer p) { return Integer.toString(p.getId()); }

    private static double x() { return DevTrack.origin().x(); }

    private static double y() { return DevTrack.origin().y() + 0.9; }

    private static double z() { return DevTrack.origin().z() + 3; }

    private static CommandSourceStack src(MinecraftServer server, ServerPlayer p) {
        return server.createCommandSourceStack().withEntity(p).withLevel(p.level());
    }

    private static void stageTeleport(MinecraftServer server, ServerPlayer p) {
        RaceLineMod.LOGGER.info("[RIDE] dev scenario '{}' for {} at {},{},{}", MODE, p.getPlainTextName(), x(), y(), z());
        RideServer.setAutopilot(p, true);
        run(server, src(server, p), String.format(Locale.ROOT, "tp @s %f %f %f 0 0", x(), y() + (MODE.equals("boat") ? 0.2 : 0.0), z()));
    }

    private static void run(MinecraftServer server, CommandSourceStack src, String cmd) {
        server.getCommands().performPrefixedCommand(src, cmd);
    }
}
