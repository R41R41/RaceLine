package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.motion.Input;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.world.TrackLookups;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server side of the ride layer: drives entities that no player controls, mirrors the ones a client drives (for riders'
 * positions, relaxed anti-cheat and relaying the pose to others), and sends poses to the players who track them.
 */
public final class RideServer {
    private RideServer() {}

    /** Players with the dev autopilot on (server's memory; the client also holds the flag). */
    private static final Set<UUID> AUTOPILOT = ConcurrentHashMap.newKeySet();
    /** Entity ids that have a live session, per level. */
    private static final Map<ServerLevel, Set<Integer>> LIVE = new HashMap<>();
    private static final int MIRROR_TIMEOUT = 20;

    public static void setAutopilot(ServerPlayer p, boolean on) {
        if (on) AUTOPILOT.add(p.getUUID()); else AUTOPILOT.remove(p.getUUID());
        ServerPlayNetworking.send(p, new RidePayloads.AutopilotS2C(on));
    }

    public static boolean autopilot(UUID id) { return AUTOPILOT.contains(id); }

    /** A client reports the entity it drives. */
    public static void onClientState(ServerPlayer sp, RideStateData d) {
        ServerLevel level = sp.level();
        Entity e = level.getEntity(d.entityId());
        if (e == null) return;
        boolean legit = (e == sp && !sp.isPassenger()) || (e != sp && e == sp.getVehicle() && e.getControllingPassenger() == sp);
        if (!legit) return;
        long now = level.getGameTime();
        if (!d.active()) {
            endMirror(level, e, false);
            relay(e, sp, RideStateData.inactive(e.getId()));
            return;
        }
        Track tr = TrackLookups.server().get(RideDriver.dimensionId(level), d.trackId());
        if (!RideSync.apply(e, d, tr, now, new RideSync.UUIDHolder(sp.getUUID()))) return;
        e.fallDistance = 0;
        live(level).add(e.getId());
        relay(e, sp, d);
    }

    public static void tickLevel(ServerLevel level) {
        String dim = RideDriver.dimensionId(level);
        long now = level.getGameTime();
        // 1. entities nobody controls
        if (!TrackLookups.server().tracks(dim).isEmpty()) {
            List<Entity> candidates = new ArrayList<>();
            for (Entity e : level.getAllEntities()) {
                if (RideProfiles.serverDrivable(e)) candidates.add(e);
            }
            for (Entity e : candidates) {
                RideDriver.Phase ph = RideDriver.tick(e, false, RideApi.serverInput(e), "server");
                if (ph == RideDriver.Phase.ACTIVE) {
                    live(level).add(e.getId());
                    relay(e, null, RideStateData.of(e.getId(), RideRuntime.session(e, false)));
                } else if (ph == RideDriver.Phase.ENDED) {
                    live(level).remove(e.getId());
                    relay(e, null, RideStateData.inactive(e.getId()));
                }
            }
        }
        // 2. mirrors of client-driven rides: watchdog
        Set<Integer> ids = live(level);
        if (ids.isEmpty()) return;
        for (Integer id : new ArrayList<>(ids)) {
            Entity e = level.getEntity(id);
            RideSession s = e == null ? null : RideRuntime.session(e, false);
            if (e == null || e.isRemoved() || s == null || s.state == null) {
                ids.remove(id);
                continue;
            }
            e.fallDistance = 0;
            boolean playerControlled = e instanceof ServerPlayer || e.getControllingPassenger() instanceof ServerPlayer;
            if (playerControlled && now - s.updateTick > MIRROR_TIMEOUT) {
                endMirror(level, e, true);
                relay(e, null, RideStateData.inactive(e.getId()));
            }
        }
    }

    private static void endMirror(ServerLevel level, Entity e, boolean timeout) {
        RideSession s = RideRuntime.session(e, false);
        if (s != null && s.state != null) {
            if (RideRuntime.LOG) RaceLineMod.LOGGER.info("[RIDE] server mirror END ent={} {}", e.getId(), timeout ? "timeout" : "client_end");
            RideApi.fireEnd(e, s.state.track, timeout ? "timeout" : "client_end");
            s.clear();
        }
        live(level).remove(e.getId());
    }

    private static Set<Integer> live(ServerLevel level) {
        return LIVE.computeIfAbsent(level, k -> ConcurrentHashMap.newKeySet());
    }

    private static void relay(Entity e, ServerPlayer except, RideStateData d) {
        for (ServerPlayer p : PlayerLookup.tracking(e)) {
            if (p == except) continue;
            ServerPlayNetworking.send(p, new RidePayloads.StateS2C(d));
        }
    }

    public static void reset() {
        LIVE.clear();
        AUTOPILOT.clear();
    }
}
