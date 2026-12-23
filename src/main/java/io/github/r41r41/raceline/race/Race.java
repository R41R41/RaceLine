package io.github.r41r41.raceline.race;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;

/**
 * Common (server + client) entry point of the race layer. Called once from RaceLineMod.
 *
 * <p>What this layer does: rooms where people (and, for development, bots) race on a road: grid, countdown, gates,
 * order, times, records and ghosts. See {@link RaceManager} (rooms), {@link RaceRoom} (one race), {@link RaceCommands}.
 * The arithmetic (gate order, laps, standings) is in {@code race.logic} and has no Minecraft dependency.
 */
public final class Race {
    private Race() {}

    /** The player is about to be saved and removed from the server. */
    public static void quit(net.minecraft.server.level.ServerPlayer p) { RaceManager.quit(p); }

    /** A road got a new name: its records, ghosts and gates go with it. */
    public static void renamed(String dimension, String from, String to) { RaceManager.renamed(dimension, from, to); }

    /** Is the player in a race that has begun? (They are busy: hoops do not start anything.) */
    public static boolean racing(java.util.UUID player) {
        RaceRoom room = RaceManager.roomOf(player);
        return room != null && room.state != RaceRoom.State.LOBBY;
    }

    public static void init() {
        RacePayloads.register();
        RaceManager.init();
        RaceDevScenario.init();
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> RaceCommands.register(dispatcher));
    }
}
