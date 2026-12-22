package io.github.r41r41.raceline.race;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.ride.RideCompat;
import io.github.r41r41.raceline.ride.RideMath;
import io.github.r41r41.raceline.ride.RideServer;
import io.github.r41r41.raceline.world.DemoTracks;
import io.github.r41r41.raceline.world.TrackWorld;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Development only. {@code -Draceline.devRace=ride|race} does the typing for an unattended test, a while after the first player joined:
 * <ul>
 *   <li>both: build the demo track {@code t1} at the player's feet (if there is none yet) and switch the player's autopilot on;</li>
 *   <li>{@code ride}: put the player in a boat on the track (no race), to check that a real world track can be driven;</li>
 *   <li>{@code race}: create a room for {@code t1}, join, add the bots, get ready (the room starts by itself).</li>
 * </ul>
 * Other properties: {@code raceline.devRaceBots} (2), {@code raceline.devRaceLaps} (2), {@code raceline.devRaceVehicle} (boat),
 * {@code raceline.devRaceRuns} (1; after a room closes, the next run starts, so a second run shows the ghost),
 * {@code raceline.devRaceAutopilot} (true).
 */
final class RaceDevScenario {
    private RaceDevScenario() {}

    private static final String MODE = System.getProperty("raceline.devRace", "");
    private static final int DELAY = Integer.getInteger("raceline.devRaceDelay", 100);
    private static final int BOTS = Integer.getInteger("raceline.devRaceBots", 2);
    private static final int LAPS = Integer.getInteger("raceline.devRaceLaps", 2);
    private static final int RUNS = Integer.getInteger("raceline.devRaceRuns", 1);
    /** raceline.devRaceHumans: how many real players join one room (the first one to reach the start creates it, the others are put in it). */
    private static final int HUMANS = Integer.getInteger("raceline.devRaceHumans", 1);
    /** raceline.devRaceLate=Name:ticks: that player's autopilot starts this many ticks after GO (a spread between two humans). */
    private static final String LATE = System.getProperty("raceline.devRaceLate", "");
    /** raceline.devRaceNoon (default true): keep the overworld at noon, so the screenshots are bright. */
    private static final boolean NOON = !"false".equals(System.getProperty("raceline.devRaceNoon", "true"));
    private static final String VEHICLE = System.getProperty("raceline.devRaceVehicle", "boat");
    /** {@code -Draceline.devRaceAs=survival|road|fly}: the player races in survival (cannot fly; "road": joins standing on the road), or flies in creative before the race. */
    private static final String AS = System.getProperty("raceline.devRaceAs", "");
    /** {@code -Draceline.devRaceFloor=true}: lay a stone floor under the first road of the Nether course (a world without ground). */
    private static final boolean FLOOR = Boolean.getBoolean("raceline.devRaceFloor");
    private static final boolean AUTOPILOT = !"false".equals(System.getProperty("raceline.devRaceAutopilot", "true"));
    /** {@code -Draceline.devRaceCourse=portal}: build the portal demo course (needs the portal mod) and race on its first road. */
    private static final String COURSE = System.getProperty("raceline.devRaceCourse", "");
    private static final boolean PORTAL_NETHER = "portal_nether".equals(COURSE);
    private static final boolean PORTAL_COURSE = "portal".equals(COURSE) || PORTAL_NETHER;
    private static final String TRACK = PORTAL_NETHER ? "pn_a" : PORTAL_COURSE ? "pd_a" : "t1";

    private static final class Pending {
        final UUID player;
        final int joinTick;
        int stage;
        int runs;
        boolean roomSeen;
        ServerLevel home;
        boolean autopilotOn;
        int runningSince = -1;
        int seatPhase;
        int seatTick;
        Entity seatBoat;
        int dumpAt;

        Pending(UUID player, int joinTick) {
            this.player = player;
            this.joinTick = joinTick;
        }
    }

    private static final List<Pending> PENDING = new ArrayList<>();

    static void init() {
        if (MODE.isBlank()) return;
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            synchronized (PENDING) { PENDING.add(new Pending(handler.getPlayer().getUUID(), server.getTickCount())); }
        });
        RideCompat.onEndLevelTick(level -> {
            MinecraftServer server = level.getServer();
            if (level != server.overworld()) return;
            if (NOON && server.getTickCount() % 200 == 0) server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "time set noon");
            synchronized (PENDING) {
                var it = PENDING.iterator();
                while (it.hasNext()) {
                    Pending p = it.next();
                    ServerPlayer pl = server.getPlayerList().getPlayer(p.player);
                    if (pl == null) {
                        it.remove();
                        continue;
                    }
                    try {
                        if (!step(server, pl, p)) it.remove();
                    } catch (RuntimeException ex) {
                        RaceLineMod.LOGGER.error("[RACE] dev scenario failed", ex);
                        it.remove();
                    }
                }
            }
        });
    }

    /**
     * Dev check of "/raceline track portal connect": take the junctions off both roads, then run the real command for each road's end
     * (as the player, in that road's dimension). The race that follows only works through the portals if the command rebuilt them.
     */
    private static void devConnect(MinecraftServer server, ServerPlayer pl) {
        var tracks = io.github.r41r41.raceline.world.ServerTracks.current();
        String[][] roads = {{"minecraft:overworld", "pn_a"}, {"minecraft:the_nether", "pn_b"}};
        for (String[] r : roads) {
            Track t = tracks.get(r[0], r[1]);
            RaceLineMod.LOGGER.info("[RACE] dev connect: {} {} junctions before={}", r[0], r[1], t == null ? -1 : t.junctions().size());
            if (t != null) tracks.put(r[0], t.withJunctions(java.util.List.of()));
        }
        for (String[] r : roads) {
            var lvl = r[0].endsWith("nether") ? server.getLevel(net.minecraft.world.level.Level.NETHER) : server.overworld();
            var src = server.createCommandSourceStack().withLevel(lvl);
            server.getCommands().performPrefixedCommand(src, "raceline track portal connect " + r[1]);
            Track t = tracks.get(r[0], r[1]);
            if (t != null && t.junctions().isEmpty()) {
                var res = io.github.r41r41.raceline.portal.PortalConnect.connectEnd(lvl, tracks, t);
                RaceLineMod.LOGGER.info("[RACE] dev connect: direct call -> {} {}", res.ok(), res.key());
                t = tracks.get(r[0], r[1]);
            }
            RaceLineMod.LOGGER.info("[RACE] dev connect: {} {} junctions after the command={}", r[0], r[1], t == null ? -1 : t.junctions().size());
        }
    }

    /** The portal course is built at a fixed place (the same-dimension demo apart from the Nether one, so old plates never overlap). */
    private static final double ANCHOR_X = PORTAL_NETHER ? 0.5 : 600.5;

    private static net.minecraft.world.phys.Vec3 groundAt0(ServerLevel level) {
        int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) ANCHOR_X, 0);
        // the same-dimension course has a floor plate 9 blocks under its road: float the whole course so it clears the world floor
        return new net.minecraft.world.phys.Vec3(ANCHOR_X, PORTAL_NETHER ? y : Math.max(y, 0) + 30, 0.5);
    }

    /** Returns false when the scenario for this player is over. */
    private static boolean step(MinecraftServer server, ServerPlayer pl, Pending p) {
        int age = server.getTickCount() - p.joinTick;
        ServerLevel level = pl.level();
        // the course stays where it was built: a human who walked through a portal and is in the Nether when the room closes must not start the next room there
        if (p.stage == 1 && p.home == null) p.home = level;
        ServerLevel home = p.home != null ? p.home : level;
        String dim = level.dimension().identifier().toString();
        if (p.stage == 0) {
            if (age < DELAY) return true;
            if (TrackWorld.server() == null) return true;
            if (PORTAL_COURSE && (level != server.overworld() || Math.abs(pl.getX() - ANCHOR_X) > 4 || Math.abs(pl.getZ() - 0.5) > 4)) {
                // a fixed place in the overworld, whatever the saved position was (a world saved mid-race in the Nether would hold the course there)
                pl.stopRiding();
                pl.teleportTo(server.overworld(), ANCHOR_X, 100, 0.5, java.util.Set.of(), 0f, 0f, true);
                return true;
            }
            if (PORTAL_COURSE && p.runs == 0) { // mobs (zombie horses) wander onto the road and block the boats: no spawning during the dev run
                var src = server.createCommandSourceStack().withSuppressedOutput();
                for (String c : new String[]{"gamerule spawn_mobs false", "gamerule doMobSpawning false", "time set day", "weather clear"}) {
                    try { server.getCommands().performPrefixedCommand(src, c); } catch (RuntimeException ignored) { }
                }
            }
            if (FLOOR && p.runs == 0) {
                for (int x = -8; x <= 8; x++) for (int z = -8; z <= 125; z++) level.setBlock(new net.minecraft.core.BlockPos(x, -60, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 2);
            }
            if (PORTAL_COURSE) { // always rebuilt (the world may hold an older version of the course; old roads in the same place would catch the boats)
                for (String old : new String[]{"pd_a", "pd_b", "pn_a", "pn_b", "t1"}) {
                    for (String d : new String[]{dim, "minecraft:the_nether"}) TrackWorld.server().remove(d, old);
                }
                double[] len = new double[2];
                net.minecraft.world.phys.Vec3 south = new net.minecraft.world.phys.Vec3(0, 0, 1);
                String err = PORTAL_NETHER ? io.github.r41r41.raceline.portal.PortalDemo.buildNether(level, "pn", groundAt0(level), south, len)
                        : io.github.r41r41.raceline.portal.PortalDemo.build(level, "pd", groundAt0(level), south, len);
                RaceLineMod.LOGGER.info("[RACE] dev: portal course {} ({} m + {} m) err={}", TRACK, Math.round(len[0]), Math.round(len[1]), err);
                if (err != null) {
                    RaceManager.devExitSoon();
                    return false;
                }
                if (PORTAL_NETHER && Boolean.getBoolean("raceline.devConnect")) devConnect(server, pl);
            } else if (TrackWorld.server().get(dim, TRACK) == null) {
                net.minecraft.world.phys.Vec3 f = pl.position();
                Track t = DemoTracks.build(TRACK, new Vec3(f.x, f.y + 0.4, f.z), Vec3.Z);
                // the wall run tilts the road up to 80 degrees: its low edge would go into the ground and the camera / rider with it (a black screen). Lift the whole course.
                double low = Double.MAX_VALUE;
                for (double q = 0; q < t.length(); q += 1) {
                    Frame fr = t.frameAt(q);
                    for (double u : new double[]{-fr.width() / 2, 0, fr.width() / 2}) low = Math.min(low, fr.at(u, 0).y());
                }
                double lift = Math.max(0, f.y + 0.2 - low);
                if (lift > 0) t = DemoTracks.build(TRACK, new Vec3(f.x, f.y + 0.4 + lift, f.z), Vec3.Z);
                RaceLineMod.LOGGER.info("[RACE] dev: demo track low edge {} (ground {}), lifted by {}", Math.round(low * 10) / 10.0, f.y, Math.round(lift * 10) / 10.0);
                TrackWorld.server().put(dim, t);
                RaceLineMod.LOGGER.info("[RACE] dev: built demo track {} ({} m) at {}, {}, {}", TRACK, Math.round(t.length()), Math.round(f.x), Math.round(f.y), Math.round(f.z));
            }
            p.stage = 1;
            return true;
        }
        if (p.stage == 1) {
            if (age < DELAY + 40) return true;
            Track t = TrackWorld.server().get(dim, TRACK);
            if (t == null) return false;
            if (MODE.equals("seat")) {
                if (server.getPlayerList().getPlayerCount() < HUMANS) return true;
                p.stage = 10;
                return true;
            }
            if (MODE.equals("ride")) {
                Frame f = t.frameAt(4);
                net.minecraft.world.phys.Vec3 w = RideMath.mc(f.at(0, 0.15));
                double yaw = RideMath.yawOf(f.t());
                pl.teleportTo(level, w.x, w.y + 1, w.z, java.util.Set.of(), (float) yaw, 0f, true);
                Entity boat = RaceVehicle.BOAT.spawn(level, w.x, w.y, w.z, (float) yaw);
                if (boat != null) pl.startRiding(boat, true, false);
                RaceLineMod.LOGGER.info("[RACE] dev: ride mode, boat on {} at s=4", TRACK);
                return false;
            }
            if (HUMANS > 1) {
                if (server.getPlayerList().getPlayerCount() < HUMANS) return true;
                if (RaceManager.roomOf(pl.getUUID()) == null) {
                    RaceRoom ex = null;
                    for (ServerPlayer o : server.getPlayerList().getPlayers()) if (o != pl) { ex = RaceManager.roomOf(o.getUUID()); if (ex != null) break; }
                    if (ex != null) { RaceManager.join(ex, pl); p.roomSeen = true; }
                    else startRun(level, pl, p, false);
                }
                p.stage = 2;
                return true;
            }
            if (AS.equals("road") && p.dumpAt == 0) {
                Frame f = t.frameAt(20);
                net.minecraft.world.phys.Vec3 w = RideMath.mc(f.at(1.5, 0.1));
                pl.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                pl.teleportTo(level, w.x, w.y, w.z, java.util.Set.of(), 33f, 5f, true);
                p.dumpAt = server.getTickCount() + 40;
                return true;
            }
            if (AS.equals("road") && server.getTickCount() < p.dumpAt) return true;
            if (AS.equals("survival")) pl.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            if (AS.equals("fly")) {
                pl.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                pl.teleportTo(level, pl.getX() + 20, pl.getY() + 12, pl.getZ(), java.util.Set.of(), 90f, 10f, true);
                pl.getAbilities().flying = true;
                pl.onUpdateAbilities();
            }
            dumpBoats(server, "pre-race");
            startRun(level, pl, p);
            p.stage = 2;
            return true;
        }
        if (HUMANS > 1) {
            RaceRoom lobby = RaceManager.roomOf(pl.getUUID());
            if (lobby != null && lobby.state == RaceRoom.State.LOBBY && lobby.humans().size() >= HUMANS) for (Racer rr : lobby.racers) rr.ready = true;
        }
        if (p.stage == 99) { // the run is over: look again for boats a little later
            if (server.getTickCount() < p.dumpAt) return true;
            dumpBoats(server, "post-race+5s");
            return false;
        }
        if (p.stage == 10) return seat(server, level, pl, p, TrackWorld.server().get(dim, TRACK));
        // stage 2: wait for the room to exist and then to be gone, then maybe start the next run
        RaceRoom room = RaceManager.roomOf(pl.getUUID());
        if (room != null) p.roomSeen = true;
        // the dev autopilot starts at GO (before that the boat would be pushed off the grid and the run voided as a false start)
        if (room != null && room.state == RaceRoom.State.RUNNING && p.runningSince < 0) p.runningSince = server.getTickCount();
        if (room == null) p.runningSince = -1;
        int lateTicks = lateTicks(pl);
        if (AUTOPILOT && room != null && room.state == RaceRoom.State.RUNNING && !p.autopilotOn && server.getTickCount() - p.runningSince >= lateTicks) {
            p.autopilotOn = true;
            RideServer.setAutopilot(pl, true);
        }
        if (room == null && p.roomSeen) {
            dumpBoats(server, "post-race");
            p.dumpAt = server.getTickCount() + 100;
            p.runs++;
            p.roomSeen = false;
            p.autopilotOn = false;
            if (p.runs >= RUNS) { p.stage = 99; return true; }
            RaceLineMod.LOGGER.info("[RACE] dev: starting run {}", p.runs + 1);
            startRun(home, pl, p);
        }
        return true;
    }

    /**
     * {@code devRace=seat}: how a rider sits in a boat, in numbers (a line every second: rider y - boat y) and for screenshots. Phase 0: a boat
     * off the road (the reference), 1: the same on the road, stopped, 2: the boat driving (autopilot) along the road. Marks "[SEAT]" in the log.
     */
    private static boolean seat(MinecraftServer server, ServerLevel level, ServerPlayer pl, Pending p, Track t) {
        if (t == null) return false;
        int side = pl.getGameProfile().name().equals("Racer2") ? 1 : 0;
        if (p.seatBoat == null || p.seatBoat.isRemoved() || pl.getVehicle() != p.seatBoat) {
            if (p.seatTick > 0 && p.seatPhase >= 0) { p.seatPhase = -1; }
        }
        if (p.seatPhase == 0 && p.seatTick == 0 || p.seatTick == -1) {
            // enter the phase: put a fresh boat down
            int ph = p.seatPhase;
            Frame f = t.frameAt(ph == 0 ? 4 : 20);
            double u = ph == 0 ? 25 + 3 * side : (side == 0 ? -1.5 : 1.5);
            net.minecraft.world.phys.Vec3 w = RideMath.mc(f.at(u, 0.15));
            double yaw = RideMath.yawOf(f.t());
            if (p.seatBoat != null) { pl.stopRiding(); p.seatBoat.discard(); }
            pl.teleportTo(level, w.x, w.y + 1, w.z, java.util.Set.of(), (float) yaw, 0f, true);
            Entity boat = RaceVehicle.BOAT.spawn(level, w.x, w.y, w.z, (float) yaw);
            if (boat == null) return false;
            pl.startRiding(boat, true, false);
            p.seatBoat = boat;
            p.seatTick = 1;
            RaceLineMod.LOGGER.info("[SEAT] {} phase {} start", pl.getGameProfile().name(), ph);
            return true;
        }
        p.seatTick++;
        if (p.seatTick % 20 == 0 && p.seatBoat != null) {
            var info = io.github.r41r41.raceline.ride.RideApi.info(p.seatBoat);
            RaceLineMod.LOGGER.info("[SEAT] {} phase {} t={} dy={} boatY={} riderY={} s={} speed={}", pl.getGameProfile().name(), p.seatPhase, p.seatTick,
                    String.format(java.util.Locale.ROOT, "%.3f", pl.getY() - p.seatBoat.getY()), String.format(java.util.Locale.ROOT, "%.2f", p.seatBoat.getY()),
                    String.format(java.util.Locale.ROOT, "%.2f", pl.getY()), info == null ? "-" : String.format(java.util.Locale.ROOT, "%.0f", info.s()),
                    info == null ? "-" : String.format(java.util.Locale.ROOT, "%.2f", info.speed()));
        }
        int[] len = {600, 600, 1400};
        if (p.seatPhase >= 0 && p.seatPhase < 3 && p.seatTick > len[p.seatPhase]) {
            p.seatPhase++;
            p.seatTick = -1;
            if (p.seatPhase == 3) return false;
            if (p.seatPhase == 2) io.github.r41r41.raceline.ride.RideServer.setAutopilot(pl, true);
            return true;
        }
        if (p.seatPhase == 2 && p.seatTick == 5) io.github.r41r41.raceline.ride.RideServer.setAutopilot(pl, true);
        return true;
    }

    /** Dev log: every boat in every dimension near the course (uuid, place, riders), to see which ones a run leaves behind. */
    private static void dumpBoats(MinecraftServer server, String tag) {
        int total = 0;
        for (ServerLevel l : server.getAllLevels()) {
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(ANCHOR_X - 400, -80, -400, ANCHOR_X + 400, 400, 400);
            for (Entity e : l.getEntities((Entity) null, box, x -> x.getType().toShortString().endsWith("boat"))) {
                total++;
                RaceLineMod.LOGGER.info("[RACE] boats {}: {} {} uuid={} pos={},{},{} riders={} age={}", tag, l.dimension().identifier(), e.getType().toShortString(),
                        e.getUUID().toString().substring(0, 8), Math.round(e.getX()), Math.round(e.getY()), Math.round(e.getZ()), e.getPassengers().size(), e.tickCount);
            }
        }
        RaceLineMod.LOGGER.info("[RACE] boats {}: total {}", tag, total);
    }

    private static int lateTicks(ServerPlayer pl) {
        int c = LATE.indexOf(':');
        if (c < 0 || !LATE.startsWith("any:") && !LATE.substring(0, c).equals(pl.getGameProfile().name())) return 0;
        try { return Integer.parseInt(LATE.substring(c + 1)); } catch (NumberFormatException e) { return 0; }
    }

    private static void startRun(ServerLevel level, ServerPlayer pl, Pending p) { startRun(level, pl, p, true); }

    private static void startRun(ServerLevel level, ServerPlayer pl, Pending p, boolean ready) {
        RaceRoom room = RaceManager.create(level, TRACK, LAPS, pl);
        RaceVehicle v = RaceVehicle.parse(VEHICLE);
        if (v != null) room.vehicle = v;
        RaceManager.join(room, pl);
        for (int i = 0; i < BOTS; i++) room.addBot();
        Racer r = room.find(pl.getUUID());
        if (r != null) r.ready = ready;
        p.roomSeen = true;
    }
}
