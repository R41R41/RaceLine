package io.github.r41r41.raceline.race;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.track.Chain;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.portal.PortalCompat;
import io.github.r41r41.raceline.race.logic.BackOnRoad;
import io.github.r41r41.raceline.race.logic.CourseShape;
import io.github.r41r41.raceline.race.logic.GatePlan;
import io.github.r41r41.raceline.race.logic.RacerProgress;
import io.github.r41r41.raceline.race.logic.SpeedGuard;
import io.github.r41r41.raceline.ride.RideApi;
import io.github.r41r41.raceline.ride.RideDriver;
import io.github.r41r41.raceline.ride.RideMath;
import io.github.r41r41.raceline.ride.RideRuntime;
import io.github.r41r41.raceline.ride.RideSession;
import io.github.r41r41.raceline.world.TrackLookups;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** One race: the lobby, the grid, the countdown, the running race and the result. Driven once per tick by {@link RaceManager}. */
final class RaceRoom {
    enum State { LOBBY, PLACING, COUNTDOWN, RUNNING, FINISHED }

    /** Ticks between putting everybody on the grid and the countdown (the clients need a moment to settle on the road). */
    static final int PLACE_TICKS = 30;
    static final double GRID_FIRST_ROW = 3.0;

    final int id;
    final ServerLevel level;
    final MinecraftServer server;
    final String dim;
    /** Follows the road when it is renamed. */
    String trackId;
    final UUID owner;
    final String ownerName;
    int laps;
    RaceVehicle vehicle = RaceVehicle.BOAT;
    State state = State.LOBBY;
    long stateStart;
    long goTick;
    final List<Racer> racers = new ArrayList<>();
    GatePlan plan;
    /** The shape of the course at the start of this race: records and ghosts are kept for it. */
    private String shape = "";
    Track track;
    /** Roads joined through portals (a single road when there is no portal junction). */
    Chain chain;
    private BackOnRoad back;
    private long lastHumanFinishTick = -1;
    private int botCounter;
    private List<Racer> lastOrder = List.of();

    RaceRoom(int id, ServerLevel level, String trackId, int laps, UUID owner, String ownerName) {
        this.id = id;
        this.level = level;
        this.server = level.getServer();
        this.dim = RideDriver.dimensionId(level);
        this.trackId = trackId;
        this.laps = laps;
        this.owner = owner;
        this.ownerName = ownerName;
        this.stateStart = level.getGameTime();
    }

    boolean frozen() { return state == State.PLACING || state == State.COUNTDOWN; }

    Racer find(UUID uuid) {
        for (Racer r : racers) if (r.id.equals(uuid)) return r;
        return null;
    }

    List<Racer> humans() {
        List<Racer> l = new ArrayList<>();
        for (Racer r : racers) if (!r.bot) l.add(r);
        return l;
    }

    int botCount() { return racers.size() - humans().size(); }

    ServerPlayer player(Racer r) { return r.bot ? null : server.getPlayerList().getPlayer(r.id); }

    // ------------------------------------------------------------------ lobby

    Racer addHuman(ServerPlayer p) {
        Racer r = new Racer(p.getUUID(), p.getPlainTextName(), false);
        racers.add(r);
        broadcast(Component.translatable("raceline.race.msg.joined", r.name, racers.size()));
        return r;
    }

    Racer addBot() {
        botCounter++;
        Racer r = new Racer(UUID.randomUUID(), "Bot " + botCounter, true);
        RaceConfig c = RaceConfig.get();
        r.botThrottle = c.botSkillMin + Math.random() * Math.max(0, c.botSkillMax - c.botSkillMin);
        r.ready = true;
        racers.add(r);
        broadcast(Component.translatable("raceline.race.msg.bot_added", r.name));
        return r;
    }

    void remove(Racer r) {
        racers.remove(r);
        r.left = true;
        ServerPlayer p = player(r);
        if (p != null) {
            takeVehicle(r, p, false);
            clearClient(p);
        } else discardVehicle(r);
        RaceManager.unregister(r);
        broadcast(Component.translatable("raceline.race.msg.left", r.name));
    }

    /** Somebody leaves (by command or with their connection): an empty lobby goes away with its last human. */
    void leave(Racer r) {
        remove(r);
        if (humans().isEmpty() && state == State.LOBBY) close();
    }

    boolean allHumansReady() {
        List<Racer> h = humans();
        if (h.isEmpty()) return false;
        for (Racer r : h) if (!r.ready) return false;
        return true;
    }

    // ------------------------------------------------------------------ start

    /** Builds the gate plan, puts everybody on the grid and hands out the vehicles. Returns an error key or null. */
    String begin() {
        track = TrackLookups.server().get(dim, trackId);
        if (track == null) return "raceline.race.cmd.no_track";
        if (racers.isEmpty()) return "raceline.race.cmd.empty";
        RaceConfig cfg = RaceConfig.get();
        int rows = (racers.size() + 1) / 2;
        double lineS = GRID_FIRST_ROW + rows * cfg.gridRowSpacing + 3;
        chain = Chain.resolve(dim, track, (d, id) -> TrackLookups.server().get(d, id));
        boolean multi = chain.multi();
        if (multi && chain.ring()) lineS = Math.max(lineS, chain.origin() + 1); // the line sits on the start road, after the point the ring comes back to
        double lapEstimate = multi ? (chain.ring() ? chain.length() : chain.length() - lineS - 1)
                : track.closed() ? track.length() : track.length() - lineS - 1;
        if (lapEstimate < 20) return "raceline.race.cmd.too_short";
        int gates = (int) Math.max(2, Math.min(40, Math.floor(lapEstimate / Math.max(10, cfg.gateSpacing))));
        List<GatePlan.Ring> rings = new ArrayList<>();
        List<GatePlan.Ring> stored = multi ? List.of() : RaceManager.store().readRings(dim, trackId);
        shape = CourseShape.of(chain, stored);
        if (!multi) {
            for (GatePlan.Ring g : stored) { // stored with the arc length they sit at; the plan wants the distance after the line
                rings.add(new GatePlan.Ring(g.x(), g.y(), g.z(), g.radius(), g.nx(), g.ny(), g.nz(), track.closed() ? g.lapPos() : g.lapPos() - lineS));
            }
            plan = new GatePlan(track.closed(), track.length(), lineS, laps, gates, rings);
        } else if (chain.ring()) {
            plan = GatePlan.chainRing(chain.length(), lineS, laps, gates, rings);
        } else {
            plan = new GatePlan(false, chain.length(), lineS, 1, gates, rings);
        }
        back = new BackOnRoad(chain, plan);
        int k = 0;
        for (Racer r : racers) {
            r.carried = false;
            r.progOffset = 0;
            r.offSince = -1;
            r.offFrom = 0;
            r.seenIn = null;
            r.backsNext = -1;
            r.slot = k;
            r.prog = new RacerProgress(plan);
            r.recording = false;
            r.lapSamples = 0;
            r.falseStart = false;
            r.lastRaceProg = Double.NaN;
            r.lastPortals = 0;
            r.invalidLogged = false;
            r.startLogged = false;
            place(r, k++);
        }
        state = State.PLACING;
        stateStart = level.getGameTime();
        RaceLineMod.LOGGER.info("[RACE] room {} begin: track={} laps={} racers={} gates/lap={} (+{} rings) lapLen={} vehicle={}", id, trackId, plan.laps,
                racers.size(), plan.gateCount, rings.size(), String.format(Locale.ROOT, "%.1f", plan.lapLen), vehicle.key());
        for (Racer r : humans()) {
            ServerPlayer p = player(r);
            if (p == null) continue;
            sendInfo(p, true);
            RaceStore.Ghost g = RaceManager.store().readGhost(dim, trackId, shape, r.id);
            if (g != null) ServerPlayNetworking.send(p, new RacePayloads.GhostS2C(g.lapMs(), g.data()));
            else ServerPlayNetworking.send(p, new RacePayloads.GhostS2C(0, new float[0]));
        }
        return null;
    }

    private void place(Racer r, int k) {
        Frame f = slotFrame(k);
        double u = slotU(k, f);
        Vec3 w = RideMath.mc(f.at(u, 0.15));
        double yaw = RideMath.yawOf(f.t());
        ServerPlayer p = player(r);
        if (p != null) r.back = RaceReturn.Spot.of(p);
        putOn(r, level, w, (float) yaw, vehicle == RaceVehicle.FREE);
        r.startX = w.x;
        r.startZ = w.z;
    }

    /** Puts a racer on the road, standing still, in a new vehicle of the race. {@code keepOwn}: the vehicle they brought themselves comes along. */
    private void putOn(Racer r, ServerLevel to, Vec3 w, float yaw, boolean keepOwn) {
        var chunk = to.getChunkAt(net.minecraft.core.BlockPos.containing(w)).getPos();
        if (r.bot) {
            to.getChunkSource().addTicketWithRadius(TicketType.ENDER_PEARL, chunk, 3);
            RaceManager.unregister(r);
            discardVehicle(r);
            r.vehicle = RaceVehicle.spawnBotBoat(to, w.x, w.y, w.z, yaw, r.name);
            if (r.vehicle != null) RaceManager.registerBot(r, this);
            return;
        }
        ServerPlayer p = player(r);
        if (p == null) return;
        ServerPlayNetworking.send(p, new RacePayloads.PlaceS2C());
        endSessions(p);
        p.resetFallDistance();
        if (keepOwn && p.isPassenger()) {
            p.getRootVehicle().teleport(new TeleportTransition(to, w, Vec3.ZERO, yaw, 0f, Set.of(), TeleportTransition.DO_NOTHING));
            return;
        }
        p.stopRiding();
        p.setDeltaMovement(Vec3.ZERO);
        if (vehicle == RaceVehicle.WALK) {
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
        }
        p.teleportTo(to, w.x, w.y, w.z, Set.of(), yaw, 0f, true);
        discardVehicle(r);
        Entity v = vehicle.spawn(to, w.x, w.y, w.z, yaw);
        if (v != null) {
            r.vehicle = v;
            p.startRiding(v, true, false);
        }
    }

    // ------------------------------------------------------------------ off the road

    /** The client needs a moment in a new dimension, and after it was put somewhere. */
    private static final int SETTLE_DIMENSION = 100, SETTLE_PLACE = 40;

    private boolean ourRoad(RideApi.Info info) {
        return info != null && (info.track().id().equals(trackId) || chain != null && chain.contains(info.track().id()));
    }

    /** Race progress of somebody a road of the race carries, else NaN. */
    private double raceProgress(Racer r, RideApi.Info info) {
        if (!ourRoad(info)) {
            r.carried = false;
            return Double.NaN;
        }
        if (!r.carried && !info.onTrack()) return Double.NaN; // taken up in the air: where on the road is only known once they touch it
        double p = plan.raceProgress(info.progress());
        if (!r.carried) {
            r.carried = true;
            r.progOffset = back.offset(p, info.track().id(), info.s(), r.prog.lastRaceProgress());
            if (r.progOffset != 0) RaceLineMod.LOGGER.info("[RACE] room {} {} on the road again: progress {} counts as {}", id, r.name,
                    String.format(Locale.ROOT, "%.1f", p), String.format(Locale.ROOT, "%.1f", p + r.progOffset));
        }
        return p + r.progOffset;
    }

    /** Puts a racer back who has been off the road for a while and does not get back onto it. */
    private void watchRoad(Racer r, Entity e, Entity body, RideApi.Info info, long now) {
        double seconds = RaceConfig.get().returnSeconds;
        if (seconds <= 0 || r.prog.finished) return;
        if (r.seenIn != body.level()) {
            if (r.seenIn != null) r.offFrom = now + SETTLE_DIMENSION;
            r.seenIn = body.level();
        }
        if (now < r.offFrom || !offRoad(e, body, info)) {
            r.offSince = -1;
            return;
        }
        if (r.offSince < 0) r.offSince = now;
        // with a vehicle of their own they may be on their way to a ring off the road
        double patience = vehicle == RaceVehicle.FREE && !r.bot ? 4 : 1;
        if (now - r.offSince >= seconds * 20 * patience) putBack(r, now);
    }

    private boolean offRoad(Entity e, Entity body, RideApi.Info info) {
        if (e instanceof ServerPlayer p) {
            if (p.isDeadOrDying() || p.isSpectator()) return false;
            if (vehicle == RaceVehicle.FREE && (p.isFallFlying() || p.getAbilities().flying)) return false;
            if (vehicle.handedOut() && !p.isPassenger()) return true; // got off, or it broke
        }
        if (ourRoad(info)) {
            if (info.onTrack()) return false;
            // in the air: a jump, or a fall?
            RideSession s = RideRuntime.carrier(e);
            if (s == null || s.state == null) return true;
            List<PortalCompat.Plate> plates = body.level() instanceof ServerLevel l ? PortalCompat.portals(l) : List.of();
            return !BackOnRoad.lands(s.state, s.profile != null ? s.profile : VehicleProfile.ICE_BOAT, (a, b) -> {
                for (PortalCompat.Plate p : plates) if (p.leadsThrough(a, b, 0.5)) return true;
                return false;
            });
        }
        // nobody tells us about a ride: they fell off, or their client is only late
        return !back.onRoad(RideDriver.dimensionId(body.level()), RideMath.core(body.position()));
    }

    /** Back onto the road at the last gate they passed; who falls there again and again starts further back. */
    void putBack(Racer r, long now) {
        if (r.backsNext != r.prog.next) {
            r.backsNext = r.prog.next;
            r.backs = 0;
        }
        VehicleProfile prof = r.bot ? VehicleProfile.ICE_BOAT : vehicle.profile();
        BackOnRoad.Spot at = back.find(r.prog.next, r.backs / 2, prof);
        r.backs++;
        ServerLevel to = null;
        for (ServerLevel l : server.getAllLevels()) if (RideDriver.dimensionId(l).equals(at.dimension())) to = l;
        if (to == null) return;
        Frame f = at.track().frameAt(at.s());
        Vec3 w = freePlace(r, to, f);
        RaceLineMod.LOGGER.info("[RACE] room {} {} put back on the road: track={} s={} raceProg={} (was {}, next gate {}, time {})", id, r.name, at.track().id(),
                String.format(Locale.ROOT, "%.1f", at.s()), String.format(Locale.ROOT, "%.1f", at.raceProgress()),
                String.format(Locale.ROOT, "%.1f", r.prog.lastRaceProgress()), r.prog.next, r.backs);
        putOn(r, to, w, (float) RideMath.yawOf(f.t()), vehicle == RaceVehicle.FREE);
        r.prog.movedTo(at.raceProgress());
        r.lastRaceProg = Double.NaN;
        r.carried = false;
        r.offSince = -1;
        r.offFrom = now + SETTLE_PLACE;
        r.seenIn = to;
        ServerPlayer p = player(r);
        if (p != null) title(p, Component.empty(), Component.translatable("raceline.race.title.back").withStyle(ChatFormatting.YELLOW), 0, 25, 10);
    }

    /** The middle of the road, or a side of it if somebody is there. */
    private Vec3 freePlace(Racer r, ServerLevel to, Frame f) {
        double side = Math.max(0, Math.min(f.width() / 2 - 1, 2.2));
        for (double u : new double[]{0, -side, side}) {
            Vec3 w = RideMath.mc(f.at(u, 0.15));
            boolean free = true;
            for (Racer o : racers) {
                Entity oe = o == r ? null : tracked(o);
                if (oe != null && oe.level() == to && oe.position().distanceToSqr(w) < 1.8 * 1.8) free = false;
            }
            if (free) return w;
        }
        return RideMath.mc(f.at(0, 0.15));
    }

    private Frame slotFrame(int k) {
        double d = GRID_FIRST_ROW + (k / 2) * RaceConfig.get().gridRowSpacing;
        return track.frameAt(plan.arcOf(-d));
    }

    private double slotU(int k, Frame f) {
        if (racers.size() == 1) return 0;
        double half = Math.min(f.width() * 0.25, 2.2);
        return (k % 2 == 0 ? -1 : 1) * half;
    }

    private static void endSessions(Entity p) {
        for (Entity e : new Entity[]{p, p.getVehicle()}) {
            if (e == null) continue;
            RideSession s = RideRuntime.session(e, false);
            if (s != null && s.state != null) RideDriver.end(e, s, "race_place", "server");
        }
    }

    void discardVehicle(Racer r) {
        Entity v = r.vehicle;
        if (v != null) {
            if (!v.isRemoved()) v.discard();
            // A vehicle that went through a portal is a new entity with the same UUID, and the room stops following it once the racer has finished:
            // the stale reference is not enough, or the boat stays on the road (empty, once the rider gets off) after the room closes.
            for (ServerLevel l : server.getAllLevels()) {
                Entity n = l.getEntity(v.getUUID());
                if (n != null && !n.isRemoved()) n.discard();
            }
        }
        r.vehicle = null;
    }

    // ------------------------------------------------------------------ tick

    void tick() {
        long now = level.getGameTime();
        switch (state) {
            case LOBBY -> {
                if (allHumansReady() && racers.size() >= 1) {
                    String err = begin();
                    if (err != null) broadcast(Component.translatable(err).withStyle(ChatFormatting.RED));
                    else {
                        // not ready any more once the race starts; ready again for the next one
                        for (Racer r : racers) if (!r.bot) r.ready = false;
                    }
                }
            }
            case PLACING -> {
                sendHuds(now, true);
                checkFalseStart();
                if (now - stateStart >= PLACE_TICKS) {
                    state = State.COUNTDOWN;
                    stateStart = now;
                    countdown(now); // the first number is due now
                }
            }
            case COUNTDOWN -> countdown(now);
            case RUNNING -> {
                running(now);
                if (DEV_LEAVE > 0 && now - stateStart == DEV_LEAVE) {
                    for (Racer r : humans()) if (player(r) != null) server.getCommands().performPrefixedCommand(player(r).createCommandSourceStack(), "raceline race leave");
                }
                if (DEV_QUIT > 0 && now - stateStart == DEV_QUIT) RaceManager.devExitSoon();
            }
            case FINISHED -> {
                if (now - stateStart >= RaceConfig.get().resultSeconds * 20L || devCloseAtPortal(now)) close();
            }
        }
    }

    /** Dev only (-Draceline.devCloseAtPortal=ticks:nth): close the finished room this many ticks after a human's nth change of dimension (1 = the first, 0 = after the finish). */
    private static final int DEV_LEAVE = Integer.getInteger("raceline.devLeaveAfter", 0);
    private static final int DEV_QUIT = Integer.getInteger("raceline.devQuitAfter", 0);
    private static final String DEV_CLOSE = System.getProperty("raceline.devCloseAtPortal", "");
    private String devDim;
    private int devPasses;
    private long devCloseTick = -1;

    private boolean devCloseAtPortal(long now) {
        if (DEV_CLOSE.isEmpty()) return false;
        for (Racer r : humans()) {
            ServerPlayer p = player(r);
            if (p == null) continue;
            String at = RideDriver.dimensionId(p.level());
            String[] a = DEV_CLOSE.split(":");
            if (a[1].equals("0")) return now - stateStart >= Integer.parseInt(a[0]);
            if (devDim != null && !devDim.equals(at) && ++devPasses == Integer.parseInt(a[1])) devCloseTick = now + Integer.parseInt(a[0]);
            devDim = at;
            break;
        }
        return devCloseTick >= 0 && now >= devCloseTick;
    }

    private void countdown(long now) {
        RaceConfig cfg = RaceConfig.get();
        long elapsed = now - stateStart;
        long total = cfg.countdownSeconds * 20L;
        checkFalseStart();
        if (elapsed >= total) {
            state = State.RUNNING;
            goTick = now;
            lastHumanFinishTick = -1;
            for (Racer r : racers) {
                ServerPlayer p = player(r);
                if (p != null) {
                    title(p, Component.translatable("raceline.race.title.go").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD), Component.empty(), 0, 16, 8);
                    sound(p, SoundEvents.NOTE_BLOCK_PLING.value(), 1.0f, 2.0f);
                }
            }
            RaceLineMod.LOGGER.info("[RACE] room {} GO", id);
            sendHuds(now, true);
            return;
        }
        if (elapsed % 20 == 0) {
            long left = (total - elapsed) / 20;
            for (Racer r : racers) {
                ServerPlayer p = player(r);
                if (p == null) continue;
                ChatFormatting col = left <= 1 ? ChatFormatting.RED : left == 2 ? ChatFormatting.GOLD : ChatFormatting.YELLOW;
                title(p, Component.literal(Long.toString(left)).withStyle(col, ChatFormatting.BOLD), Component.empty(), 0, 18, 2);
                sound(p, SoundEvents.NOTE_BLOCK_PLING.value(), 1.0f, 1.0f);
            }
            RaceLineMod.LOGGER.info("[RACE] room {} countdown {}", id, left);
        }
        sendHuds(now, true);
    }

    private void checkFalseStart() {
        for (Racer r : humans()) {
            if (r.falseStart) continue;
            ServerPlayer p = player(r);
            if (p == null) continue;
            Entity e = p.getVehicle() != null ? p.getVehicle() : p;
            double dx = e.getX() - r.startX, dz = e.getZ() - r.startZ;
            if (dx * dx + dz * dz > 6.0 * 6.0 && state == State.COUNTDOWN) {
                r.falseStart = true;
                r.prog.markInvalid("false_start");
                p.sendSystemMessage(Component.translatable("raceline.race.msg.false_start").withStyle(ChatFormatting.RED));
                RaceLineMod.LOGGER.info("[RACE] room {} false start by {}", id, r.name);
            }
        }
    }

    private void running(long now) {
        RaceConfig cfg = RaceConfig.get();
        double t = now - goTick;
        for (Racer r : racers) updateRacer(r, t, now);
        boolean allDone = true, humansDone = true, anyHuman = false;
        for (Racer r : racers) {
            if (!r.prog.finished) allDone = false;
            if (!r.bot) {
                anyHuman = true;
                if (!r.prog.finished) humansDone = false;
            }
        }
        if (anyHuman && humansDone && lastHumanFinishTick < 0) lastHumanFinishTick = now;
        boolean grace = lastHumanFinishTick >= 0 && now - lastHumanFinishTick >= cfg.graceSeconds * 20L;
        boolean timeUp = t >= cfg.timeLimitSeconds * 20.0;
        boolean noHumans = humans().isEmpty();
        sendHuds(now, now % 2 == 0);
        if (allDone || grace || timeUp || noHumans) finish(timeUp ? "time" : allDone ? "all_finished" : noHumans ? "no_humans" : "grace");
    }

    // ------------------------------------------------------------------ one racer, one tick

    private Entity tracked(Racer r) {
        if (r.bot) {
            Entity v = r.vehicle;
            if (v != null && v.isRemoved()) { // a portal into another dimension makes a new entity with the same UUID
                for (ServerLevel l : server.getAllLevels()) {
                    Entity n = l.getEntity(v.getUUID());
                    if (n != null && !n.isRemoved()) {
                        RaceManager.rebindBot(r, this, v, n);
                        r.vehicle = n;
                        return n;
                    }
                }
            }
            return v;
        }
        ServerPlayer p = player(r);
        if (p == null) return null;
        // a portal into another dimension makes a new vehicle entity (same UUID): keep following it. Only the one the race handed out: it is
        // taken away in the end, the player's own is not.
        Entity rv = p.getVehicle();
        if (rv != null && rv != r.vehicle && r.vehicle != null && r.vehicle.isRemoved() && rv.getUUID().equals(r.vehicle.getUUID())) r.vehicle = rv;
        return p;
    }

    private static final int JUMP_WINDOW_TICKS = 10;

    private void updateRacer(Racer r, double t, long now) {
        Entity e = tracked(r);
        if (e == null || e.isRemoved()) {
            // a bot whose boat broke gets a new one
            double seconds = RaceConfig.get().returnSeconds;
            if (r.bot && seconds > 0 && !r.prog.finished) {
                if (r.offSince < 0) r.offSince = now;
                else if (now - r.offSince >= seconds * 20) putBack(r, now);
            }
            return;
        }
        // A bot boat is not near any player once the human is in another dimension (or far down the road): without a ticket its chunk
        // unloads, the boat is saved and comes back as a new entity with age 0 and speed 0 (found on the Nether course, "START age=0 speed=0").
        if (r.bot && e.level() instanceof ServerLevel bl) bl.getChunkSource().addTicketWithRadius(TicketType.ENDER_PEARL, e.chunkPosition(), 3);
        RideApi.Info info = RideApi.info(e);
        Entity body = e.getVehicle() != null ? e.getVehicle() : e;
        double[] pos = {body.getX(), body.getY(), body.getZ()};
        double raceProg = raceProgress(r, info);
        if (info != null && info.portals() != r.lastPortals) { // came through a portal: the world position jumped, the road progress did not
            r.lastPortals = info.portals();
            r.prog.resetPosition();
            r.lastRaceProg = Double.NaN; // the distance may step forward by the landing offset: not a jump to judge
        }
        RideSession sess = RideRuntime.carrier(e);

        // anti-cheat: faster than the vehicle's top speed times the factor voids the lap
        VehicleProfile prof = sess != null && sess.profile != null ? sess.profile : VehicleProfile.ICE_BOAT;
        double factor = RaceConfig.get().speedFactor;
        if (info != null && SpeedGuard.tooFast(info.speed(), prof.maxSpeed(), factor)) voidLap(r, "speed " + String.format(Locale.ROOT, "%.2f", info.speed()));
        // the jump rule looks over a window of at least 10 ticks: a client-driven rider's progress arrives in bursts (found in the real run: one
        // tick showed 4-5 blocks on the boost pad and voided an honest lap)
        if (!Double.isNaN(raceProg)) {
            if (Double.isNaN(r.lastRaceProg) || r.lastRaceProgTick < 0) {
                r.lastRaceProg = raceProg;
                r.lastRaceProgTick = now;
            } else if (now - r.lastRaceProgTick >= JUMP_WINDOW_TICKS) {
                int dt = (int) (now - r.lastRaceProgTick);
                if (SpeedGuard.tooFar(Math.abs(raceProg - r.lastRaceProg), dt, prof.maxSpeed(), factor)) voidLap(r, "jump " + String.format(Locale.ROOT, "%.1f", raceProg - r.lastRaceProg));
                r.lastRaceProg = raceProg;
                r.lastRaceProgTick = now;
            }
        }

        r.prog.update(t, raceProg, pos, new RacerProgress.Events() {
            @Override public void gatePassed(int index, double tick) { onGate(r, index, tick); }
            @Override public void lapDone(int lap, double ticks, boolean valid) { onLap(r, lap, ticks, valid); }
            @Override public void finished(double tick) { onFinished(r, tick); }
        });

        watchRoad(r, e, body, info, now);

        if (!r.startLogged && state == State.RUNNING && info != null) {
            r.startLogged = true;
            RaceLineMod.LOGGER.info("[RACE] room {} {} at GO: s={} progress={} raceProg={} lineS={} lapLen={} track={}", id, r.name, String.format(Locale.ROOT, "%.1f", info.s()),
                    String.format(Locale.ROOT, "%.1f", info.progress()), String.format(Locale.ROOT, "%.1f", raceProg), String.format(Locale.ROOT, "%.1f", plan.lineS),
                    String.format(Locale.ROOT, "%.1f", plan.lapLen), info.track().id());
        }
        if (r.prog.invalid && !r.invalidLogged) {
            r.invalidLogged = true;
            RaceLineMod.LOGGER.info("[RACE] room {} {} race void: {} (raceProg={} next={} portals={})", id, r.name, r.prog.invalidReason,
                    String.format(Locale.ROOT, "%.1f", raceProg), r.prog.next, info == null ? -1 : info.portals());
        }
        if (r.recording && !r.bot) {
            io.github.r41r41.raceline.core.math.Quat q = sess != null ? sess.curVeh : io.github.r41r41.raceline.core.math.Quat.IDENTITY;
            if (sess == null) {
                double yaw = Math.toRadians(body.getYRot());
                // a car-less walker: yaw only (+Z forward at yaw 0, +Y up)
                q = io.github.r41r41.raceline.core.math.Quat.fromAxisAngle(new io.github.r41r41.raceline.core.math.Vec3(0, 1, 0), -yaw);
            }
            r.addSample((float) pos[0], (float) pos[1], (float) pos[2], (float) q.w(), (float) q.x(), (float) q.y(), (float) q.z());
        }
    }

    private void voidLap(Racer r, String why) {
        r.prog.lapInvalid = true;
        if (!r.flaggedSpeedThisLap) {
            r.flaggedSpeedThisLap = true;
            RaceLineMod.LOGGER.info("[RACE] room {} {} lap voided ({})", id, r.name, why);
            ServerPlayer p = player(r);
            if (p != null) p.sendSystemMessage(Component.translatable("raceline.race.msg.lap_void").withStyle(ChatFormatting.RED));
        }
    }

    private void onGate(Racer r, int index, double tick) {
        RaceLineMod.LOGGER.info("[RACE] room {} {} gate {} at {} ms (raceProg={})", id, r.name, index, Math.round(tick * 50), String.format(Locale.ROOT, "%.1f", r.prog.lastRaceProgress()));
        if (plan.isLine(index)) {
            int n = plan.itemsPerLap();
            if (index > 0 && r.recording) finalizeGhost(r, index, tick, n);
            r.recording = index < plan.total();
            r.lapSamples = 0;
            r.flaggedSpeedThisLap = false;
            if (index == 0) RaceLineMod.LOGGER.info("[RACE] room {} {} crossed the line (race time {} ms)", id, r.name, Math.round(tick * 50));
        }
    }

    private void finalizeGhost(Racer r, int index, double tick, int n) {
        if (r.bot) return;
        double prev = r.prog.passTick(index - n);
        if (Double.isNaN(prev) || r.prog.lapInvalid || r.prog.invalid || r.lapSamples < 4) return;
        int ms = (int) Math.round((tick - prev) * 50);
        RaceStore.Ghost old = RaceManager.store().readGhost(dim, trackId, shape, r.id);
        if (old != null && old.lapMs() <= ms) return;
        float[] data = java.util.Arrays.copyOf(r.lapBuf, r.lapSamples * 7);
        RaceManager.store().writeGhost(dim, trackId, shape, r.id, new RaceStore.Ghost(ms, data));
        RaceLineMod.LOGGER.info("[RACE] room {} ghost saved for {}: lap {} ms, {} samples", id, r.name, ms, r.lapSamples);
    }

    private void onLap(Racer r, int lap, double ticks, boolean valid) {
        RaceLineMod.LOGGER.info("[RACE] room {} {} lap {} = {} ms{}", id, r.name, lap, Math.round(ticks * 50), valid ? "" : " (void)");
        ServerPlayer p = player(r);
        if (p != null && lap < plan.laps) {
            p.sendSystemMessage(Component.translatable("raceline.race.msg.lap", lap, plan.laps, fmt(ticks * 50)).withStyle(valid ? ChatFormatting.AQUA : ChatFormatting.RED));
            sound(p, SoundEvents.EXPERIENCE_ORB_PICKUP, 1.0f, 1.2f);
        }
    }

    private void onFinished(Racer r, double tick) {
        int place = 1;
        for (Racer o : racers) if (o != r && o.prog.finished && o.prog.finishTick <= tick) place++;
        RaceLineMod.LOGGER.info("[RACE] room {} {} FINISHED place={} time={} ms{}", id, r.name, place, Math.round(tick * 50), r.prog.invalid ? " (void: " + r.prog.invalidReason + ")" : "");
        ServerPlayer p = player(r);
        if (p != null) {
            title(p, Component.translatable("raceline.race.title.finish").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                    Component.translatable("raceline.race.title.place", place, fmt(tick * 50)), 0, 60, 20);
            sound(p, SoundEvents.PLAYER_LEVELUP, 1.0f, 1.0f);
        }
    }

    // ------------------------------------------------------------------ end

    private List<Racer> sorted() {
        List<Racer> o = new ArrayList<>(racers);
        o.sort((a, b) -> RacerProgress.compare(a.prog, b.prog));
        return o;
    }

    void finish(String why) {
        if (state == State.FINISHED) return;
        long now = level.getGameTime();
        List<Racer> order = sorted();
        lastOrder = order;
        List<RacePayloads.ResultEntry> entries = new ArrayList<>();
        String vname = vehicle.key();
        String date = LocalDate.now().toString();
        int rank = 0;
        for (Racer r : order) {
            rank++;
            RacerProgress pr = r.prog;
            int status = pr.invalid ? 2 : pr.finished ? 0 : 1;
            int timeMs = pr.finished ? (int) Math.round(pr.finishTick * 50) : -1;
            int bestMs = Double.isNaN(pr.bestLapTicks) ? -1 : (int) Math.round(pr.bestLapTicks * 50);
            int record = 0;
            if (!r.bot) {
                if (status == 0 && timeMs > 0) {
                    int pl = RaceManager.store().addRecord(dim, trackId, "races", new RaceStore.Entry(r.name, r.id.toString(), timeMs, plan.laps, vname, date, shape));
                    if (pl > 0) record = pl;
                }
                if (bestMs > 0 && !pr.invalid) {
                    int pl = RaceManager.store().addRecord(dim, trackId, "laps", new RaceStore.Entry(r.name, r.id.toString(), bestMs, plan.laps, vname, date, shape));
                    if (pl > 0) record = record == 0 ? pl : Math.min(record, pl);
                }
            }
            r.record = record;
            entries.add(new RacePayloads.ResultEntry(rank, r.name, status, timeMs, bestMs, r.bot, record));
            RaceLineMod.LOGGER.info("[RACE] room {} result #{} {}{} status={} time={} best={} record={}", id, rank, r.name, r.bot ? " (bot)" : "",
                    status, timeMs, bestMs, record);
        }
        state = State.FINISHED;
        stateStart = now;
        RacePayloads.ResultS2C res = new RacePayloads.ResultS2C(trackId, plan.laps, entries);
        for (Racer r : humans()) {
            ServerPlayer p = player(r);
            if (p == null) continue;
            ServerPlayNetworking.send(p, res);
            // The result board on screen has the full table; chat keeps a one-line trace (the board goes away after a while).
            p.sendSystemMessage(resultSummary(entries, r.name, trackId));
            sendHud(p, r, now);
        }
        // stop the bots (the empty boats just roll on otherwise)
        for (Racer r : racers) if (r.bot) discardVehicle(r);
        RaceLineMod.LOGGER.info("[RACE] room {} finished ({})", id, why);
    }

    /** One chat line: the player's own place and time, and who won. Full table is the on-screen result board. */
    static Component resultSummary(List<RacePayloads.ResultEntry> entries, String playerName, String trackId) {
        RacePayloads.ResultEntry me = null;
        for (RacePayloads.ResultEntry e : entries) if (!e.bot() && e.name().equals(playerName)) { me = e; break; }
        if (me == null) me = entries.get(0);
        String t = me.status() == 0 ? fmt(me.timeMs()) : me.status() == 1 ? "DNF" : "DQ";
        return Component.translatable("raceline.race.msg.result_line", trackId, me.rank(), entries.size(), t, entries.get(0).name())
                .withStyle(ChatFormatting.GOLD);
    }

    /** Removes the room: bots and handed-out vehicles go, clients get their normal screen back. */
    void close() {
        for (Racer r : new ArrayList<>(racers)) {
            ServerPlayer p = player(r);
            if (p != null && Boolean.getBoolean("raceline.devPostClose")) {
                RaceLineMod.LOGGER.info("[RACE] close {} before discard pos={},{},{} dim={} riding={} vehicle={}", p.getGameProfile().name(), p.getX(), p.getY(), p.getZ(),
                        p.level().dimension().identifier().getPath(), p.isPassenger(), r.vehicle == null ? "null" : r.vehicle.getX() + "," + r.vehicle.getY() + "," + r.vehicle.getZ());
            }
            // The client's boat is about a second behind the server's after a portal: when the boat goes away, the rider would walk on from the client's old place
            // (the road session of the vehicle is gone) and the server would answer with "moved too quickly" for every packet. End the road session, and put the
            // player where the server has them with a teleport, so the client's stale moves are dropped.
            if (p != null) {
                takeVehicle(r, p, true);
                clearClient(p);
            } else discardVehicle(r);
            RaceManager.unregister(r);
        }
        racers.clear();
        RaceManager.removeRoom(this);
        RaceLineMod.LOGGER.info("[RACE] room {} closed", id);
    }

    /** Takes the handed-out vehicle from a human. On a road in the air they go back to where they were before the race, else they stay where they are. */
    private void takeVehicle(Racer r, ServerPlayer p, boolean holdPlace) {
        if (Boolean.getBoolean("raceline.devPostClose")) RaceManager.WATCH.add(new Object[]{p.getUUID(), (long) server.getTickCount() + RaceManager.WATCH_TICKS});
        RaceReturn.Spot to = RaceReturn.target(p, r.back);
        boolean back = to != null;
        if (back) ServerPlayNetworking.send(p, new RacePayloads.PlaceS2C()); // the client lets go of the road before the teleport arrives
        if (back || holdPlace) endSessions(p);
        discardVehicle(r);
        if (back) {
            RaceReturn.send(p, to);
            p.sendSystemMessage(Component.translatable("raceline.race.msg.back"));
        } else if (holdPlace) {
            p.teleportTo(p.level(), p.getX(), p.getY(), p.getZ(), java.util.Set.of(), p.getYRot(), p.getXRot(), true);
        }
        r.back = null;
    }

    private void clearClient(ServerPlayer p) {
        ServerPlayNetworking.send(p, new RacePayloads.InfoS2C(false, dim, trackId, false, 0, 0, 0, 0, 0, List.of()));
        ServerPlayNetworking.send(p, new RacePayloads.HudS2C(new RacePayloads.Hud(RacePayloads.PHASE_NONE, false, 0, 0, 0, 0, -1, -1, -1, -1, -1, "", -1, -1, false, false, false, -1)));
    }

    // ------------------------------------------------------------------ client messages

    void broadcast(Component c) {
        for (Racer r : humans()) {
            ServerPlayer p = player(r);
            if (p != null) p.sendSystemMessage(c);
        }
    }

    private void sendInfo(ServerPlayer p, boolean active) {
        List<double[]> rings = new ArrayList<>();
        for (int i = 0; i < plan.itemsPerLap(); i++) {
            GatePlan.Item it = plan.item(i);
            if (!it.isRing()) continue;
            GatePlan.Ring g = it.ring();
            rings.add(new double[]{g.x(), g.y(), g.z(), g.radius(), g.nx(), g.ny(), g.nz(), g.lapPos()});
        }
        if (chain != null && chain.multi()) {
            // The client draws the line on the start road. The gates on the other roads of the chain are sent as rings (drawn for display only;
            // passing is still counted by the distance along the chain).
            for (int i = 1; i < plan.itemsPerLap(); i++) {
                GatePlan.Item it = plan.item(i);
                if (it.isRing()) continue;
                double[] at = chain.locate(plan.lineS + it.lapPos());
                Chain.Link l = chain.links().get((int) at[0]);
                if (!l.dimension().equals(dim)) continue;
                Frame f = l.track().frameAt(at[1]);
                var c = f.at(0, 1.6); var n = f.t();
                rings.add(new double[]{c.x(), c.y(), c.z(), Math.max(2.5, f.width() * 0.4), n.x(), n.y(), n.z(), it.lapPos()});
            }
            ServerPlayNetworking.send(p, new RacePayloads.InfoS2C(active, dim, trackId, false, track.length(), plan.lineS, track.length(), 1, plan.laps, rings));
            return;
        }
        ServerPlayNetworking.send(p, new RacePayloads.InfoS2C(active, dim, trackId, plan.closed, plan.trackLength, plan.lineS, plan.lapLen,
                plan.gateCount, plan.laps, rings));
    }

    private void sendHuds(long now, boolean doIt) {
        if (!doIt) return;
        lastOrder = sorted();
        for (Racer r : humans()) {
            ServerPlayer p = player(r);
            if (p != null) sendHud(p, r, now);
        }
    }

    /** Ids of the vehicles and riders of every other racer (so a client can keep them from filling its screen). */
    private int[] otherRacerEntityIds(Racer me) {
        java.util.LinkedHashSet<Integer> ids = new java.util.LinkedHashSet<>();
        for (Racer o : racers) {
            if (o == me) continue;
            Entity e = tracked(o);
            if (e == null || e.isRemoved()) continue;
            ids.add(e.getId());
            Entity v = e.getVehicle();
            if (v != null) ids.add(v.getId());
            for (Entity pass : e.getPassengers()) ids.add(pass.getId());
            if (v != null) for (Entity pass : v.getPassengers()) ids.add(pass.getId());
        }
        int[] a = new int[ids.size()];
        int i = 0;
        for (int id : ids) a[i++] = id;
        return a;
    }

    private static int ms(double ticks) { return Double.isNaN(ticks) ? -1 : (int) Math.round(ticks * 50); }

    /** Development: -Draceline.race.logGap=true logs what the HUD of each human gets, twice a second (to set against screenshots). */
    private static final boolean LOG_GAP = Boolean.getBoolean("raceline.race.logGap");

    private void sendHud(ServerPlayer p, Racer r, long now) {
        double t = state == State.RUNNING ? now - goTick : state == State.FINISHED ? Math.max(0, (stateStart - goTick)) : 0;
        RacerProgress pr = r.prog;
        int idx = lastOrder.indexOf(r);
        GapField gf = state == State.RUNNING ? GapField.of(lastOrder, r) : GapField.NONE;
        int gap = gf.gap();
        String ahead = gf.ahead();
        if (LOG_GAP && now % 10 == 0 && state == State.RUNNING) RaceLineMod.LOGGER.info("[RACE] hud {} t={} pos={} gap={} ahead={}", r.name, ms(t), idx + 1, gap, ahead);
        int phase = switch (state) {
            case LOBBY -> RacePayloads.PHASE_NONE;
            case PLACING -> RacePayloads.PHASE_PLACING;
            case COUNTDOWN -> RacePayloads.PHASE_COUNTDOWN;
            case RUNNING -> RacePayloads.PHASE_RUNNING;
            case FINISHED -> RacePayloads.PHASE_FINISHED;
        };
        RacePayloads.Hud h = new RacePayloads.Hud(phase, frozen(), idx + 1, racers.size(), Math.max(1, pr.currentLap()), plan.laps,
                state == State.RUNNING || state == State.FINISHED ? ms(t) : -1, ms(pr.lapStartTick), ms(pr.sectionStartTick), ms(pr.lastSectionTicks), gap, ahead,
                ms(pr.bestLapTicks), ms(pr.lastLapTicks), pr.finished, pr.invalid, pr.lapInvalid, ms(pr.finishTick));
        ServerPlayNetworking.send(p, new RacePayloads.HudS2C(h));
        if (now % 10 == 0 || r.racersSentTick < 0) {
            r.racersSentTick = now;
            ServerPlayNetworking.send(p, new RacePayloads.RacersS2C(otherRacerEntityIds(r)));
        }
    }

    /**
     * A sound of the race at a racer. {@code Entity.playSound} on the server leaves the player themselves out, so they get it directly,
     * moving with them. Whoever stands by and is not in this race hears it too; the other racers do not (theirs would all pile up).
     */
    private void sound(ServerPlayer p, SoundEvent s, float volume, float pitch) {
        Holder<SoundEvent> h = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(s);
        long seed = p.getRandom().nextLong();
        p.connection.send(new ClientboundSoundEntityPacket(h, SoundSource.PLAYERS, p, volume, pitch, seed));
        double range = s.getRange(volume);
        for (ServerPlayer o : p.level().players()) {
            if (o != p && find(o.getUUID()) == null && o.distanceToSqr(p) < range * range) {
                o.connection.send(new ClientboundSoundPacket(h, SoundSource.PLAYERS, p.getX(), p.getY(), p.getZ(), volume, pitch, seed));
            }
        }
    }

    private static void title(ServerPlayer p, Component title, Component sub, int in, int stay, int out) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(in, stay, out));
        p.connection.send(new ClientboundSetSubtitleTextPacket(sub));
        p.connection.send(new ClientboundSetTitleTextPacket(title));
    }

    /** m:ss.cc */
    static String fmt(double ms) {
        if (ms < 0 || Double.isNaN(ms)) return "-:--.--";
        long total = Math.round(ms / 10.0);
        long cs = total % 100, s = (total / 100) % 60, m = total / 6000;
        return String.format(Locale.ROOT, "%d:%02d.%02d", m, s, cs);
    }

    String stateKey() { return state.name().toLowerCase(Locale.ROOT); }
}
