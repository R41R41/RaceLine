package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.PortalCarry;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.motion.Xform;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.world.TrackLookups;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 道の上の走りを、ポータルを抜けても途切れさせない所（ポータルMOD の型には頼らない。つなぎは {@code portal} 層）。
 *
 * <p>流れ: 通り抜ける直前（{@link #before}）にその乗り物の道の状態と乗り手の視線を控え、抜けた直後（{@link #after}）に、
 * 控えた状態をポータルの変換で写して向こうの道へ渡す（{@link PortalCarry}）。接合は道のデータ
 * （{@link Track.Junction}、ポータル経由）。接合が無い道を走っている時に抜けたら、道から静かに降りる（その先は普通の通り抜け）。
 * 手元（クライアント）もサーバーも、それぞれ自分の持つ状態を同じ式で写すので、食い違わず跳ね戻らない。
 *
 * <p>道に乗っていない時（自由走行）は何もしない。
 */
public final class RidePortal {
    private RidePortal() {}

    /** 抜けた 1 回の事実（ポータルの型を持たない形）。 */
    public record Pass(boolean clientSide, String entranceId, String exitId, Xform xform) {}

    /** 乗り物を「この tick の終わりの位置まで動かした後」に、ポータルの通り抜けを確かめて実行する係（ポータルMOD があれば portal 層が入れる）。 */
    @FunctionalInterface
    public interface Crosser {
        boolean tryCross(Entity entity, Vec3 from, Vec3 to);
    }

    private static volatile Crosser crosser;

    public static void setCrosser(Crosser c) { crosser = c; }

    public static boolean hasCrosser() { return crosser != null; }

    private record Look(UUID id, float yRot, float xRot, float yRotO, float xRotO, float yHeadRot, float yHeadRotO) {}

    /** 抜ける直前の「前の tick の位置」（描画の補間の起点）。抜けた後は、これを同じ変換で写す。 */
    private record OldPos(UUID id, double x, double y, double z) {}

    private record Snapshot(long tick, MotionState state, String dimension, VehicleProfile profile, boolean authority, UUID controller,
                            long startTick, List<Look> looks, List<OldPos> oldPos) {}

    /** The local rider's state at the moment it went into a portal to another dimension (client only), so the road can be continued at once. */
    public record Pre(MotionState state, Xform xform, String entranceId, VehicleProfile profile, String dimension, long nano, Vec3 seatLocal) {}

    private static volatile Pre pre;

    public static Pre pre() {
        Pre p = pre;
        return p != null && System.nanoTime() - p.nano() < 4_000_000_000L ? p : null;
    }

    /** The state on the other side, built from {@link Pre}; null while the other dimension's roads are not known yet. */
    public static MotionState carriedState(Pre p, boolean clientSide, String[] trackIdOut) {
        Track.Junction j = p.state().track.portalJunction(p.entranceId());
        if (j == null) return null;
        String dim = j.targetDimension() != null ? j.targetDimension() : p.dimension();
        Track target = TrackLookups.side(clientSide).get(dim, j.targetTrack());
        if (target == null) return null;
        trackIdOut[0] = target.id();
        return PortalCarry.carry(p.state().copy(), p.xform(), target, j.targetS());
    }

    private static final Map<String, Snapshot> STASH = new HashMap<>();
    private static int errors;

    private static String key(boolean clientSide, Entity e) {
        return (clientSide ? "c" : "s") + e.getUUID();
    }

    // ------------------------------------------------------------------ RideDriver から

    /** RideDriver が、この tick の動きを反映し終えた後に呼ぶ。from / to は箱の中心の、前の tick の終わりと今。 */
    static void afterStep(Entity e, Vec3 from, Vec3 to) {
        Crosser c = crosser;
        if (c == null) return;
        if (RideRuntime.LOG && e.tickCount <= 12) {
            RaceLineMod.LOGGER.info("[RIDE] step ent={} age={} from={} to={} dim={}", e.getId(), e.tickCount, from, to, RideDriver.dimensionId(e.level()));
        }
        try {
            c.tryCross(e, from, to);
        } catch (RuntimeException ex) {
            if (errors++ < 5) RaceLineMod.LOGGER.error("[RIDE] portal crossing failed", ex);
        }
    }

    // ------------------------------------------------------------------ ポータルのイベントから

    /** 通り抜ける直前。乗り物（根の乗り物）の状態を控える。 */
    public static void before(Pass p, Entity e) {
        synchronized (STASH) {
            if (STASH.size() > 64) STASH.values().removeIf(s -> Math.abs(e.level().getGameTime() - s.tick()) > 10);
            RideSession s = RideRuntime.session(e, false);
            if (RideRuntime.LOG) {
                RaceLineMod.LOGGER.info("[RIDE] {} portal before ent={} uuid={} type={} session={}", p.clientSide() ? "client" : "server", e.getId(), e.getUUID(),
                        e.getType().toShortString(), s != null && s.state != null);
                if (s != null && s.state != null) RaceLineMod.LOGGER.info("[RIDE] {} portal speed-before uuid={} speed={}", p.clientSide() ? "client" : "server", e.getUUID(), RideDriver.f(s.state.speed()));
            }
            if (s == null || s.state == null) {
                STASH.remove(key(p.clientSide(), e));
                return;
            }
            List<Look> looks = new ArrayList<>();
            collectLooks(e, looks);
            List<OldPos> olds = new ArrayList<>();
            collectOld(e, olds);
            if (p.clientSide() && io.github.r41r41.raceline.portal.PortalTransit.active() && !io.github.r41r41.raceline.portal.PortalTransit.LEGACY) {
                Vec3 seat = Vec3.ZERO;
                for (Entity r : e.getPassengers()) {
                    if (r instanceof Player) {
                        seat = s.curVeh.conjugate().rotate(RideMath.core(r.position().subtract(e.position())));
                        break;
                    }
                }
                pre = new Pre(s.state.copy(), p.xform(), p.entranceId(), s.profile, RideDriver.dimensionId(e.level()), System.nanoTime(), seat);
            }
            STASH.put(key(p.clientSide(), e), new Snapshot(e.level().getGameTime(), s.state.copy(), RideDriver.dimensionId(e.level()),
                    s.profile, s.authority, s.controller, s.startTick, looks, olds));
        }
    }

    private static void collectOld(Entity e, List<OldPos> out) {
        out.add(new OldPos(e.getUUID(), e.xo, e.yo, e.zo));
        for (Entity r : e.getPassengers()) collectOld(r, out);
    }

    /** 補間の起点も、位置と同じ変換で写す（そのままだと、抜けた tick の残りの間、乗り物とカメラが止まって見える）。 */
    private static void restoreOld(Entity e, List<OldPos> olds, Xform x) {
        for (OldPos o : olds) {
            if (!o.id().equals(e.getUUID())) continue;
            Vec3 n = x.point(new Vec3(o.x(), o.y(), o.z()));
            e.xo = n.x();
            e.yo = n.y();
            e.zo = n.z();
            break;
        }
        for (Entity r : e.getPassengers()) restoreOld(r, olds, x);
    }

    /** 別ディメンションへ抜けた後、手元で乗り手の視線の数（道の枠に対する数）を戻す。控えが無ければ何もしない。 */
    public static void restoreClientLooks(Entity vehicle) {
        Snapshot sn;
        synchronized (STASH) {
            sn = STASH.remove("c" + vehicle.getUUID());
        }
        if (sn != null) restoreLooks(vehicle, sn.looks());
    }

    private static void collectLooks(Entity vehicle, List<Look> out) {
        for (Entity r : vehicle.getPassengers()) {
            out.add(new Look(r.getUUID(), r.getYRot(), r.getXRot(), r.yRotO, r.xRotO,
                    r instanceof net.minecraft.world.entity.LivingEntity le ? le.yHeadRot : r.getYRot(),
                    r instanceof net.minecraft.world.entity.LivingEntity le2 ? le2.yHeadRotO : r.getYRot()));
            collectLooks(r, out);
        }
    }

    /** 抜けた直後。控えた状態を写して、向こうの道で続ける。 */
    public static void after(Pass p, Entity e) {
        Snapshot sn;
        synchronized (STASH) {
            sn = STASH.remove(key(p.clientSide(), e));
        }
        RideSession s = RideRuntime.session(e, sn != null);
        if (RideRuntime.LOG) {
            RaceLineMod.LOGGER.info("[RIDE] {} portal after ent={} uuid={} type={} stash={}", p.clientSide() ? "client" : "server", e.getId(), e.getUUID(),
                    e.getType().toShortString(), sn != null);
        }
        if (sn == null) {
            // 道に乗っていなかった。次の tick に「道を横切った」と数えないよう、位置の起点だけ新しい位置へ。
            if (s != null) s.lastPos = RideMath.core(e.position());
            return;
        }
        long now = e.level().getGameTime();
        MotionState src = sn.state();
        Track.Junction j = src.track.portalJunction(p.entranceId());
        Track target = null;
        if (j != null) {
            String dim = j.targetDimension() != null ? j.targetDimension() : sn.dimension();
            target = TrackLookups.side(p.clientSide()).get(dim, j.targetTrack());
        }
        if (j == null || target == null) {
            if (RideRuntime.LOG) {
                RaceLineMod.LOGGER.info("[RIDE] {} portal pass without a junction ent={} track={} portal={} -> leave the road", p.clientSide() ? "client" : "server",
                        e.getId(), src.track.id(), p.entranceId());
            }
            if (s.state != null) {
                RideApi.fireEnd(e, src.track, "portal");
                s.cooldownTrack = src.track.id();
                s.cooldownUntil = now + RideDriver.COOLDOWN;
                s.clear();
            }
            restoreLooks(e, sn.looks());
            s.lastPos = RideMath.core(e.position());
            return;
        }

        MotionState ns = PortalCarry.carry(src, p.xform(), target, j.targetS());
        s.state = ns;
        s.trackId = target.id();
        s.profile = sn.profile();
        s.authority = sn.authority();
        s.controller = sn.controller();
        s.startTick = sn.startTick();
        s.updateTick = now;
        s.reanchorTick = -1; // 視線は下で控えた数をそのまま戻す（道の枠と一緒に写っている）。枠が飛んだ扱いにしない
        if (sn.authority()) {
            RideDriver.applyPose(e, s, ns, true);
        } else {
            RideDriver.pushPose(s, ns);
        }
        restoreLooks(e, sn.looks());
        if (!io.github.r41r41.raceline.portal.PortalTransit.LEGACY) restoreOld(e, sn.oldPos(), p.xform());
        s.lastPos = RideMath.core(e.position());
        if (!p.clientSide() && j.targetDimension() != null && !j.targetDimension().equals(sn.dimension()) && sn.controller() != null
                && e.level() instanceof net.minecraft.server.level.ServerLevel sl) {
            // another dimension: the vehicle is a new entity, the client's road session ended with the old one: hand it the new state
            net.minecraft.server.level.ServerPlayer sp = sl.getServer().getPlayerList().getPlayer(sn.controller());
            if (sp != null) {
                net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(sp, new RidePayloads.CarryS2C(RideStateData.of(e.getId(), s)));
            }
        }
        if (RideRuntime.LOG) {
            RaceLineMod.LOGGER.info("[RIDE] {} portal pass ent={} {} -> {} s={} u={} onTrack={} v=({},{}) progress={} portals={}", p.clientSide() ? "client" : "server",
                    e.getId(), src.track.id(), target.id(), RideDriver.f(ns.s), RideDriver.f(ns.u), ns.onTrack, RideDriver.f(ns.vt), RideDriver.f(ns.vb),
                    RideDriver.f(ns.progress()), ns.portals);
            RaceLineMod.LOGGER.info("[RIDE] {} portal speed-after uuid={} speed={}", p.clientSide() ? "client" : "server", e.getUUID(), RideDriver.f(ns.speed()));
        }
    }

    /** ポータルが回した乗り手の視線を、控えた数（道の枠に対する数）へ戻す。 */
    private static void restoreLooks(Entity vehicle, List<Look> looks) {
        if (looks.isEmpty()) return;
        restore(vehicle, looks);
    }

    private static void restore(Entity vehicle, List<Look> looks) {
        for (Entity r : vehicle.getPassengers()) {
            for (Look l : looks) {
                if (!l.id().equals(r.getUUID())) continue;
                r.setYRot(l.yRot());
                r.setXRot(l.xRot());
                r.yRotO = l.yRotO();
                r.xRotO = l.xRotO();
                if (r instanceof net.minecraft.world.entity.LivingEntity le) {
                    le.yHeadRot = l.yHeadRot();
                    le.yHeadRotO = l.yHeadRotO();
                }
                if (r instanceof Player pl) pl.setYBodyRot(l.yRot());
                break;
            }
            restore(r, looks);
        }
    }
}
