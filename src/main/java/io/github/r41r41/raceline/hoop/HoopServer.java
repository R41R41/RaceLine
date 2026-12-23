package io.github.r41r41.raceline.hoop;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.Xform;
import io.github.r41r41.raceline.hoop.logic.Hoop;
import io.github.r41r41.raceline.hoop.logic.HoopCourse;
import io.github.r41r41.raceline.hoop.logic.HoopRecords;
import io.github.r41r41.raceline.hoop.logic.HoopRun;
import io.github.r41r41.raceline.race.Race;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.LevelResource;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The hoop courses of the world and the runs of the players. Every tick, the way each player moved is held against the hoops; the time is taken where
 * the way crosses the hoop, not at the end of the tick. Server thread only.
 */
final class HoopServer {
    private HoopServer() {}

    static final int COUNTDOWN_TICKS = 60;
    /** A run in which no hoop was passed for this long is given up. (provisional) */
    static final int IDLE_TICKS = 90 * 20;
    /** After this long without a hoop, the first hoop of another course starts that one. (provisional) */
    static final int SWITCH_TICKS = 10 * 20;
    /** Longer than any flight in one tick, also when the server hangs for a moment: a jump that was not announced. */
    static final double MAX_STEP = 60;

    private static final Map<String, HoopCourse> COURSES = new TreeMap<>();
    private static final Map<UUID, Way> WAYS = new HashMap<>();
    private static final Map<UUID, Run> RUNS = new HashMap<>();
    private static final Set<UUID> SENT = new HashSet<>();
    private static HoopStore store;

    /** Where a player was at the end of the last tick, and what happened to them since. */
    private static final class Way {
        String dimension;
        Vec3 pos;
        boolean jumped;
        Xform portal;
    }

    private static final class Run {
        final HoopRun run;
        final Group group;
        final HoopRecords.Entry best;
        /** What the player moved with, counted at the hoops. */
        final Map<String, Integer> how = new TreeMap<>();
        int lastTick;

        Run(HoopRun run, Group group, HoopRecords.Entry best, int tick) {
            this.run = run;
            this.group = group;
            this.best = best;
            this.lastTick = tick;
        }
    }

    /** Players who were sent off by the same countdown. */
    private static final class Group {
        final List<UUID> members = new ArrayList<>();
        final List<Line> lines = new ArrayList<>();

        /** @param run null if it was given up */
        record Line(String name, HoopRun run) {}
    }

    static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            store = new HoopStore(server.getWorldPath(LevelResource.ROOT).resolve("raceline").resolve("hoops"));
            COURSES.clear();
            for (HoopCourse c : store.load()) COURSES.put(c.id(), c);
            if (!COURSES.isEmpty()) RaceLineMod.LOGGER.info("[HOOP] {} hoop courses", COURSES.size());
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            COURSES.clear();
            WAYS.clear();
            RUNS.clear();
            SENT.clear();
            store = null;
        });
        ServerTickEvents.END_SERVER_TICK.register(HoopServer::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> server.execute(() -> forget(server, handler.getPlayer())));
        ServerPlayNetworking.registerGlobalReceiver(HoopPayloads.SaveC2S.TYPE, (m, ctx) -> onSave(ctx.player(), m));
        ServerPlayNetworking.registerGlobalReceiver(HoopPayloads.CourseC2S.TYPE, (m, ctx) -> {
            if (!m.start()) onDelete(ctx.player(), m.id());
            else if (RUNS.containsKey(ctx.player().getUUID())) quit(ctx.player());
            else {
                String err = start(ctx.player().level().getServer(), m.id(), List.of(ctx.player()));
                if (err != null) ack(ctx.player(), err, m.id());
            }
        });
    }

    // ---------------------------------------------------------------- courses

    static boolean ready() { return store != null; }

    static Collection<HoopCourse> courses() { return new ArrayList<>(COURSES.values()); }

    static HoopCourse course(String id) { return COURSES.get(id); }

    static List<HoopRecords.Entry> table(HoopCourse c) { return HoopRecords.table(store.records(c.id()), c); }

    static boolean mayEdit(ServerPlayer p) { return p.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER); }

    /** Saves a course (new, changed or renamed) and tells everybody. Returns a language key if it cannot be, null if it is done. */
    static String put(MinecraftServer server, String oldId, HoopCourse c) {
        if (!HoopCourse.validId(c.id())) return "raceline.hoop.msg.bad_name";
        if (c.size() > HoopCourse.MAX_HOOPS) return "raceline.hoop.msg.too_many";
        for (Hoop h : c.hoops()) if (!h.pos().isFinite() || Double.isNaN(h.radius())) return "raceline.hoop.msg.bad_course";
        boolean renamed = !oldId.isEmpty() && !oldId.equals(c.id()) && COURSES.containsKey(oldId);
        // names that differ only in upper and lower case would share a file on some systems
        for (String id : COURSES.keySet()) {
            if (id.equalsIgnoreCase(c.id()) && !(renamed && id.equals(oldId)) && (renamed || !id.equals(c.id()))) return "raceline.hoop.msg.name_taken";
        }
        if (renamed) {
            // the best lists come along (and those of an earlier course with the new name stay)
            store.saveRecords(c.id(), HoopRecords.merge(store.records(c.id()), store.records(oldId)));
            remove(server, oldId);
        }
        HoopCourse before = COURSES.put(c.id(), c);
        store.save(c);
        if (before != null && !before.revision().equals(c.revision())) stopRunsOf(server, c.id());
        broadcast(server, c);
        return null;
    }

    static boolean remove(MinecraftServer server, String id) {
        if (COURSES.remove(id) == null) return false;
        stopRunsOf(server, id);
        store.delete(id);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) send(p, new HoopPayloads.RemoveS2C(id));
        return true;
    }

    private static void stopRunsOf(MinecraftServer server, String id) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Run r = RUNS.get(p.getUUID());
            if (r != null && r.run.course.id().equals(id)) giveUp(p, "raceline.hoop.msg.changed");
        }
    }

    private static HoopPayloads.CourseS2C info(HoopCourse c) {
        List<HoopRecords.Entry> t = table(c);
        return new HoopPayloads.CourseS2C(c, t.isEmpty() ? "" : t.get(0).name(), t.isEmpty() ? -1 : t.get(0).value());
    }

    private static void broadcast(MinecraftServer server, HoopCourse c) {
        HoopPayloads.CourseS2C m = info(c);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) send(p, m);
    }

    private static void send(ServerPlayer p, CustomPacketPayload m) {
        if (ServerPlayNetworking.canSend(p, m.type())) ServerPlayNetworking.send(p, m);
    }

    private static void ack(ServerPlayer p, String key, String arg) { send(p, new HoopPayloads.AckS2C(key, arg)); }

    private static void onSave(ServerPlayer p, HoopPayloads.SaveC2S m) {
        if (!ready()) return;
        String err = mayEdit(p) ? put(p.level().getServer(), m.oldId(), m.course()) : "raceline.hoop.msg.no_permission";
        if (err == null) return;
        ack(p, err, m.course().id());
        // what the client shows is not what is stored: give it back the real one
        if (!COURSES.containsKey(m.course().id())) send(p, new HoopPayloads.RemoveS2C(m.course().id()));
        for (String id : new String[]{m.oldId(), m.course().id()}) if (COURSES.containsKey(id)) send(p, info(COURSES.get(id)));
    }

    private static void onDelete(ServerPlayer p, String id) {
        if (!ready()) return;
        if (!mayEdit(p)) {
            ack(p, "raceline.hoop.msg.no_permission", id);
            if (COURSES.containsKey(id)) send(p, info(COURSES.get(id)));
        } else if (remove(p.level().getServer(), id)) ack(p, "raceline.hoop.msg.deleted", id);
    }

    // ---------------------------------------------------------------- movement

    static void jumped(ServerPlayer p) {
        Way w = WAYS.get(p.getUUID());
        if (w != null) w.jumped = true;
    }

    static void throughPortal(ServerPlayer p, Xform x) {
        Way w = WAYS.get(p.getUUID());
        if (w == null || w.pos == null) return;
        // the portal puts the player on the other side with a teleport, but the way does go on there; two portals in one tick are not followed
        w.jumped = w.portal != null;
        w.portal = x;
    }

    private static void forget(MinecraftServer server, ServerPlayer p) {
        UUID id = p.getUUID();
        if (server.getPlayerList().getPlayer(id) != null) return; // already back
        Run r = RUNS.remove(id);
        if (r != null) leaveGroup(server, r, p.getPlainTextName(), null);
        WAYS.remove(id);
        SENT.remove(id);
    }

    private static void tick(MinecraftServer server) {
        if (store == null) return;
        int tick = server.getTickCount();
        for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
            if (!SENT.contains(p.getUUID()) && ServerPlayNetworking.canSend(p, HoopPayloads.CourseS2C.TYPE)) {
                SENT.add(p.getUUID());
                send(p, new HoopPayloads.RemoveS2C(""));
                for (HoopCourse c : COURSES.values()) send(p, info(c));
            }
            Run r = RUNS.get(p.getUUID());
            if (r != null && (!p.isAlive() || p.isSpectator())) giveUp(p, "raceline.hoop.msg.stopped");
            move(p, tick);
            r = RUNS.get(p.getUUID());
            if (r == null) continue;
            if (r.run.endIfTimeUp(tick * 50.0)) finish(p, r);
            else if (tick - r.lastTick > IDLE_TICKS) giveUp(p, "raceline.hoop.msg.idle");
            else if (tick % 10 == 0) hud(p, r);
        }
    }

    /** Holds the way of this tick against the hoops. */
    private static void move(ServerPlayer p, int tick) {
        Way w = WAYS.computeIfAbsent(p.getUUID(), k -> new Way());
        String dim = p.level().dimension().identifier().toString();
        net.minecraft.world.phys.Vec3 c = p.getBoundingBox().getCenter();
        Vec3 now = new Vec3(c.x, c.y, c.z), before = w.pos;
        String dimBefore = w.dimension;
        Xform portal = w.portal;
        boolean jumped = w.jumped;
        w.pos = now;
        w.dimension = dim;
        w.portal = null;
        w.jumped = false;
        if (before == null || jumped || !p.isAlive() || p.isSpectator() || COURSES.isEmpty()) return;
        if (portal != null) {
            // the same movement, seen from both sides of the portal
            Vec3 after = portal.point(before);
            if (after.distance(now) > MAX_STEP) return;
            step(p, dimBefore, before, portal.inverse().point(now), tick);
            step(p, dim, after, now, tick);
        } else if (dim.equals(dimBefore) && before.distance(now) <= MAX_STEP) step(p, dim, before, now, tick);
    }

    private record Hit(HoopCourse course, int index, Hoop.Cross cross) {}

    private static void step(ServerPlayer p, String dim, Vec3 a, Vec3 b, int tick) {
        if (a.distance(b) < 1e-9) return;
        List<Hit> hits = new ArrayList<>();
        for (HoopCourse c : COURSES.values()) {
            for (int i = 0; i < c.size(); i++) {
                Hoop h = c.hoops().get(i);
                if (!h.dimension().equals(dim)) continue;
                Hoop.Cross x = h.cross(a, b);
                if (x != null) hits.add(new Hit(c, i, x));
            }
        }
        if (hits.isEmpty() || Race.racing(p.getUUID())) return;
        hits.sort(Comparator.comparingDouble(h -> h.cross().fraction()));
        for (Hit h : hits) hit(p, h, (tick - 1 + h.cross().fraction()) * 50.0, tick);
    }

    private static void hit(ServerPlayer p, Hit h, double ms, int tick) {
        Run r = RUNS.get(p.getUUID());
        boolean first = h.index() == 0 && h.course().playable();
        if (r != null && !r.run.course.id().equals(h.course().id())) {
            if (!first || tick - r.lastTick < SWITCH_TICKS) return; // the hoops of another course hang here too
            giveUp(p, "raceline.hoop.msg.stopped");
            r = null;
        }
        boolean bullseye = h.course().hoops().get(h.index()).bullseye(h.cross());
        if (r != null && first && h.cross().forward() && (r.group == null || r.group.members.size() < 2) && h.course().mode() == HoopCourse.Mode.TIME && r.run.passed(0) && ms - r.run.lastMs() > 500) {
            // back through the first hoop, in the direction of the course: try again
            RUNS.remove(p.getUUID());
            leaveGroup(p.level().getServer(), r, p.getPlainTextName(), null);
            r = null;
        }
        if (r == null) {
            // while hoops are being placed nothing starts by itself (the wand has a key to try the course)
            if (!first || p.getMainHandItem().getItem() == HoopItems.WAND) return;
            r = begin(p, h.course(), ms, null, tick);
        }
        HoopRun.Pass x = r.run.pass(h.index(), ms, bullseye);
        if (x == null) {
            if (r.run.course.ordered() && ms >= r.run.startMs && !r.run.over() && !r.run.passed(h.index())) {
                send(p, new HoopPayloads.PassS2C(false, r.run.next(), 0, false, r.run.total(), HoopPayloads.NO_DELTA));
            }
            return;
        }
        r.lastTick = tick;
        r.how.merge(how(p), 1, Integer::sum);
        int n = r.run.total();
        int delta = r.best != null && r.run.course.mode() == HoopCourse.Mode.TIME && n > 1 && n <= r.best.splits().size() ? r.run.recordMs() - r.best.splits().get(n - 1) : HoopPayloads.NO_DELTA;
        send(p, new HoopPayloads.PassS2C(true, x.index(), x.points(), x.bullseye(), n, delta));
        HoopPayloads.FlashS2C flash = new HoopPayloads.FlashS2C(h.course().id(), h.index(), bullseye);
        for (ServerPlayer q : p.level().players()) send(q, flash);
        if (r.run.over()) finish(p, r);
        else hud(p, r);
    }

    private static String how(ServerPlayer p) {
        Entity v = p.getVehicle();
        if (v != null) {
            String t = BuiltInRegistries.ENTITY_TYPE.getKey(v.getType()).getPath();
            return t.endsWith("boat") || t.endsWith("raft") ? "boat" : t.contains("minecart") ? "minecart" : t.contains("horse") || t.equals("donkey") || t.equals("mule") ? "horse" : "ride";
        }
        return p.isFallFlying() ? "elytra" : p.getAbilities().flying ? "fly" : p.isSwimming() ? "swim" : "walk";
    }

    // ---------------------------------------------------------------- runs

    private static Run begin(ServerPlayer p, HoopCourse c, double ms, Group g, int tick) {
        HoopRecords.Entry best = HoopRecords.best(store.records(c.id()), c, p.getUUID().toString());
        Run r = new Run(new HoopRun(c, ms, g != null), g, best, tick);
        RUNS.put(p.getUUID(), r);
        RaceLineMod.LOGGER.info("[HOOP] {} starts {}{}", p.getPlainTextName(), c.id(), g != null ? " (countdown)" : "");
        return r;
    }

    /** Sends the players off together after a countdown. Returns a language key if that is not possible. */
    static String start(MinecraftServer server, String id, Collection<ServerPlayer> players) {
        if (!ready()) return "raceline.race.cmd.not_ready";
        HoopCourse c = COURSES.get(id);
        if (c == null) return "raceline.hoop.msg.unknown";
        if (!c.playable()) return c.mode() == HoopCourse.Mode.TIME ? "raceline.hoop.msg.need_two" : "raceline.hoop.msg.need_one";
        Group g = new Group();
        int go = server.getTickCount() + COUNTDOWN_TICKS;
        for (ServerPlayer p : players) {
            if (Race.racing(p.getUUID())) continue;
            if (RUNS.containsKey(p.getUUID())) giveUp(p, null);
            g.members.add(p.getUUID());
            hud(p, begin(p, c, go * 50.0, g, go));
        }
        return g.members.isEmpty() ? "raceline.hoop.msg.in_race" : null;
    }

    static boolean quit(ServerPlayer p) {
        if (!RUNS.containsKey(p.getUUID())) return false;
        giveUp(p, "raceline.hoop.msg.stopped");
        return true;
    }

    private static void giveUp(ServerPlayer p, String key) {
        Run r = RUNS.remove(p.getUUID());
        if (r == null) return;
        RaceLineMod.LOGGER.info("[HOOP] {} left {} after {} hoops ({})", p.getPlainTextName(), r.run.course.id(), r.run.total(), key);
        send(p, HoopPayloads.HudS2C.NONE);
        if (key != null) ack(p, key, r.run.course.id());
        leaveGroup(p.level().getServer(), r, p.getPlainTextName(), null);
    }

    private static void hud(ServerPlayer p, Run r) {
        HoopRun x = r.run;
        boolean[] passed = new boolean[x.course.size()];
        for (int i = 0; i < passed.length; i++) passed[i] = x.passed(i);
        send(p, new HoopPayloads.HudS2C(true, x.course.id(), (int) Math.round(p.level().getServer().getTickCount() * 50.0 - x.clockMs()), x.score(), x.rounds(), x.next(), passed,
                r.best == null ? -1 : r.best.value()));
    }

    private static void finish(ServerPlayer p, Run r) {
        MinecraftServer server = p.level().getServer();
        RUNS.remove(p.getUUID());
        send(p, HoopPayloads.HudS2C.NONE);
        HoopRun x = r.run;
        HoopCourse c = x.course;
        boolean scoring = c.mode() == HoopCourse.Mode.SCORE;
        // the time runs from the first hoop, also after a countdown: so it compares with every other run. Only the order of a group counts from GO.
        int value = scoring ? x.score() : x.recordMs(), fromGo = !scoring && r.group != null && r.group.members.size() > 1 ? x.elapsedMs() : -1;
        int place = 0;
        if (x.complete()) {
            String how = r.how.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("walk");
            HoopRecords.Entry e = new HoopRecords.Entry(c.revision(), p.getPlainTextName(), p.getUUID().toString(), value, x.recordMs(), how, LocalDate.now().toString(), scoring ? List.of() : x.splits());
            HoopRecords.Added a = HoopRecords.add(store.records(c.id()), c, e);
            place = a.place();
            if (place > 0) store.saveRecords(c.id(), a.entries());
            if (place == 1) {
                broadcast(server, c); // the sign at the first hoop
                Component msg = Component.translatable("raceline.hoop.chat.record", e.name(), c.id(), value(c, value), Component.translatable("raceline.hoop.how." + how));
                for (ServerPlayer q : server.getPlayerList().getPlayers()) if (q != p) q.sendSystemMessage(msg);
            }
        }
        RaceLineMod.LOGGER.info("[HOOP] {} finished {}: {} (from GO {}) hoops={} bullseyes={} place={} how={}", p.getPlainTextName(), c.id(), value, fromGo, x.total(), x.bullseyes(), place, r.how);
        send(p, new HoopPayloads.ResultS2C(c.id(), scoring, value, fromGo, r.best == null ? -1 : r.best.value(), place, x.total(), x.bullseyes()));
        leaveGroup(server, r, p.getPlainTextName(), x);
    }

    /** The last one of a group is in (or gave up): the order of arrival, for all of them. */
    private static void leaveGroup(MinecraftServer server, Run r, String name, HoopRun result) {
        Group g = r.group;
        if (g == null || g.members.size() < 2) return;
        g.lines.add(new Group.Line(name, result));
        if (g.lines.size() < g.members.size()) return;
        HoopCourse c = r.run.course;
        boolean scoring = c.mode() == HoopCourse.Mode.SCORE;
        g.lines.sort(Comparator.comparing((Group.Line l) -> l.run() == null)
                .thenComparingInt(l -> l.run() == null ? 0 : scoring ? -l.run().score() : l.run().elapsedMs()).thenComparingInt(l -> l.run() == null ? 0 : l.run().elapsedMs()));
        List<Component> out = new ArrayList<>();
        out.add(Component.translatable(scoring ? "raceline.hoop.chat.board" : "raceline.hoop.chat.board_time", c.id()));
        int i = 1;
        for (Group.Line l : g.lines) {
            out.add(l.run() == null ? Component.translatable("raceline.hoop.chat.gave_up", l.name())
                    : Component.translatable("raceline.hoop.chat.line", i++, l.name(), value(c, scoring ? l.run().score() : l.run().elapsedMs())));
        }
        for (UUID id : g.members) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) for (Component m : out) p.sendSystemMessage(m);
        }
    }

    /** A time or a number of points as text. */
    static Component value(HoopCourse c, int v) {
        return c.mode() == HoopCourse.Mode.SCORE ? Component.translatable("raceline.hoop.points", v) : Component.literal(Hoops.time(v));
    }
}
