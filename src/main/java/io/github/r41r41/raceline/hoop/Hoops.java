package io.github.r41r41.raceline.hoop;

import io.github.r41r41.raceline.core.motion.Xform;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Common (server + client) entry point of the hoops. Called once from RaceLineMod.
 *
 * <p>Hoops hang in the air and need no road. Going through the first hoop of a course starts a run, whatever the player moves with. A course is
 * played for time (until all hoops are passed) or for points. The rules are in {@code hoop.logic} (no Minecraft types), the watching and the runs
 * in {@link HoopServer}.
 */
public final class Hoops {
    private Hoops() {}

    public static void init() {
        HoopItems.register();
        HoopPayloads.register();
        HoopServer.init();
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> HoopCommands.register(dispatcher));
    }

    /** m:ss.cc */
    public static String time(int ms) {
        long cs = Math.round(ms / 10.0);
        return String.format(java.util.Locale.ROOT, "%d:%02d.%02d", cs / 6000, (cs / 100) % 60, cs % 100);
    }

    /** The server put the player somewhere else: the way there is no movement. */
    public static void jumped(ServerPlayer p) { HoopServer.jumped(p); }

    /** An entity went through a portal on the server (it and everybody riding it): the movement goes on behind the exit. */
    public static void throughPortal(Entity e, Xform x) {
        if (e instanceof ServerPlayer p) HoopServer.throughPortal(p, x);
        for (Entity r : e.getPassengers()) throughPortal(r, x);
    }
}
