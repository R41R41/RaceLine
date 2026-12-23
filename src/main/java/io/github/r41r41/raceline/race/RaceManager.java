package io.github.r41r41.raceline.race;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.motion.Input;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.track.Chain;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.race.logic.CourseShape;
import io.github.r41r41.raceline.race.logic.Pilot;
import io.github.r41r41.raceline.ride.RideApi;
import io.github.r41r41.raceline.ride.RideCompat;
import io.github.r41r41.raceline.ride.RideProfiles;
import io.github.r41r41.raceline.ride.RideRuntime;
import io.github.r41r41.raceline.ride.RideSession;
import io.github.r41r41.raceline.world.TrackLookups;
import io.github.r41r41.raceline.world.TrackWorld;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** All rooms of the server, who is in which, and the bot steering. Server thread only (the maps are concurrent for the input hook). */
final class RaceManager {
    private RaceManager() {}

    private static final Map<Integer, RaceRoom> ROOMS = new LinkedHashMap<>();
    private static final Map<UUID, RaceRoom> BY_PLAYER = new ConcurrentHashMap<>();
    /** Bot boats by entity id, for the steering hook. */
    private static final Map<Integer, Object[]> BOTS = new ConcurrentHashMap<>();
    private static int nextId = 1;
    private static volatile RaceStore store;
    private static int errors;

    static RaceStore store() { return store; }

    static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (TrackWorld.server() == null) return;
            java.nio.file.Path root = TrackWorld.server().root().resolve("race");
            RaceConfig.load(root);
            store = new RaceStore(root);
            // records from before shapes belong to the roads as they are now, before anybody edits them
            for (String dim : TrackWorld.server().dimensions()) {
                for (Track t : TrackWorld.server().tracks(dim)) store.adopt(dim, t.id(), shapeOf(dim, t.id()));
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> reset());
        RideCompat.onEndLevelTick(RaceManager::tickLevel);
        // before the players are saved: nobody may be saved on a road in the air without a vehicle
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) quit(p);
        });
        RideApi.setServerInput(RaceManager::botInput);
    }

    /** Someone leaves the server (called before they are saved, on the server thread). */
    static void quit(ServerPlayer p) {
        RaceRoom room = BY_PLAYER.get(p.getUUID());
        Racer r = room == null ? null : room.find(p.getUUID());
        if (r != null) room.leave(r);
    }

    /** The shape of a course as it is now, or null if there is no such road. */
    static String shapeOf(String dim, String trackId) {
        Track t = TrackLookups.server().get(dim, trackId);
        if (t == null || store == null) return null;
        Chain c = Chain.resolve(dim, t, (d, id) -> TrackLookups.server().get(d, id));
        return CourseShape.of(c, c.multi() ? List.of() : store.readRings(dim, trackId));
    }

    static void renamed(String dim, String from, String to) {
        if (store == null) return;
        store.rename(dim, from, to);
        for (RaceRoom room : ROOMS.values()) {
            if (room.dim.equals(dim) && room.trackId.equals(from)) room.trackId = to;
        }
    }

    static void reset() {
        ROOMS.clear();
        BY_PLAYER.clear();
        BOTS.clear();
        store = null;
        nextId = 1;
    }

    // ---------------------------------------------------------------- rooms

    static List<RaceRoom> rooms() { return new ArrayList<>(ROOMS.values()); }

    static RaceRoom room(int id) { return ROOMS.get(id); }

    static RaceRoom roomOf(UUID player) { return BY_PLAYER.get(player); }

    static RaceRoom create(ServerLevel level, String trackId, int laps, ServerPlayer owner) {
        RaceRoom room = new RaceRoom(nextId++, level, trackId, laps, owner == null ? new UUID(0, 0) : owner.getUUID(),
                owner == null ? "server" : owner.getPlainTextName());
        ROOMS.put(room.id, room);
        RaceLineMod.LOGGER.info("[RACE] room {} created: track={} laps={} by {}", room.id, trackId, laps, room.ownerName);
        return room;
    }

    static void join(RaceRoom room, ServerPlayer p) {
        room.addHuman(p);
        BY_PLAYER.put(p.getUUID(), room);
    }

    static void unregister(Racer r) {
        if (!r.bot) BY_PLAYER.remove(r.id);
        BOTS.values().removeIf(o -> o[0] == r);
    }

    static void registerBot(Racer r, RaceRoom room) {
        if (r.vehicle != null) BOTS.put(r.vehicle.getId(), new Object[]{r, room});
    }

    static void rebindBot(Racer r, RaceRoom room, Entity old, Entity now) {
        BOTS.remove(old.getId());
        BOTS.put(now.getId(), new Object[]{r, room});
    }

    /** Dev only (-Draceline.devExit=true): leave the game a little after a race room closed (so a script can run several checks in a row).
     *  "stop" leaves it the way a player does (the client sets {@link DevStop#hook}), "true" just ends the process. */
    static void devExitSoon() {
        boolean stop = "stop".equals(System.getProperty("raceline.devExit"));
        if (!stop && !Boolean.getBoolean("raceline.devExit")) return;
        Thread t = new Thread(() -> {
            try { Thread.sleep(4000); } catch (InterruptedException ignored) { }
            Runnable hook = io.github.r41r41.raceline.race.DevStop.hook;
            if (stop && hook != null) hook.run();
            else System.exit(0);
        }, "raceline-dev-exit");
        t.setDaemon(true);
        t.start();
    }

    static void removeRoom(RaceRoom room) {
        devExitSoon();
        ROOMS.remove(room.id);
    }

    /** Dev (-Draceline.devPostClose=true): where the server thinks a human is for {@link #WATCH_TICKS} ticks after the room closed (the "moved too quickly" warnings). */
    static final int WATCH_TICKS = 60;
    static final java.util.List<Object[]> WATCH = new java.util.ArrayList<>();

    private static void devWatch(ServerLevel level) {
        if (WATCH.isEmpty() || level != level.getServer().overworld()) return;
        long now = level.getServer().getTickCount();
        for (java.util.Iterator<Object[]> it = WATCH.iterator(); it.hasNext(); ) {
            Object[] w = it.next();
            ServerPlayer p = level.getServer().getPlayerList().getPlayer((java.util.UUID) w[0]);
            if (p == null || now > (Long) w[1]) { it.remove(); continue; }
            RaceLineMod.LOGGER.info("[RACE] postclose t+{} {} pos={},{},{} dim={} riding={} flying={} yaw={} onGround={} vel={},{},{}", now - ((Long) w[1] - WATCH_TICKS), p.getGameProfile().name(),
                    String.format(java.util.Locale.ROOT, "%.2f", p.getX()), String.format(java.util.Locale.ROOT, "%.2f", p.getY()), String.format(java.util.Locale.ROOT, "%.2f", p.getZ()),
                    p.level().dimension().identifier().getPath(), p.isPassenger(), p.getAbilities().flying, Math.round(p.getYRot()), p.onGround(),
                    String.format(java.util.Locale.ROOT, "%.2f", p.getDeltaMovement().x), String.format(java.util.Locale.ROOT, "%.2f", p.getDeltaMovement().y), String.format(java.util.Locale.ROOT, "%.2f", p.getDeltaMovement().z));
        }
    }

    private static void tickLevel(ServerLevel level) {
        devWatch(level);
        if (ROOMS.isEmpty()) return;
        for (RaceRoom room : rooms()) {
            if (room.level != level) continue;
            try {
                room.tick();
            } catch (RuntimeException ex) {
                if (errors++ < 5) RaceLineMod.LOGGER.error("[RACE] room {} tick failed", room.id, ex);
            }
        }
    }

    // ---------------------------------------------------------------- bots

    /** Steering of the empty boats the layer put on the grid: the dev pilot at a speed a little below the limit (weaker bots a little slower). */
    private static Input botInput(Entity e) {
        Object[] ref = BOTS.get(e.getId());
        if (ref == null) { // a bot boat that went through a portal is a new entity with the same UUID: steer it before the room's tick has rebound it
            for (Object[] o : BOTS.values()) {
                Racer rr = (Racer) o[0];
                if (rr.vehicle != null && rr.vehicle.getUUID().equals(e.getUUID())) { ref = o; break; }
            }
            if (ref == null) return Input.NONE;
        }
        Racer r = (Racer) ref[0];
        RaceRoom room = (RaceRoom) ref[1];
        if (room.state != RaceRoom.State.RUNNING && room.state != RaceRoom.State.FINISHED) return Input.NONE;
        RideSession s = RideRuntime.session(e, false);
        if (s == null || s.state == null) return Input.NONE;
        MotionState st = s.state;
        VehicleProfile prof = s.profile != null ? s.profile : RideProfiles.forEntity(e);
        return Pilot.drive(st, prof, Pilot.DEFAULT_SPEED * r.botThrottle);
    }
}
