package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.math.Quat;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.Input;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.TrackMotion;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.world.TrackLookups;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.Collection;
import java.util.Locale;

/**
 * Decides an entity's motion from the road while it rides it. Runs once per tick at the end of the entity's level tick,
 * on the side that has authority (the controlling player's client, or the server for everything else).
 *
 * <p>Order of a tick: (idle) look for a band crossing between last tick's end position and now; (riding) step
 * {@link TrackMotion}, then overwrite position / velocity / rotation / riders. The vanilla tick that ran just before
 * is wasted on purpose; its result is replaced here.
 *
 * <p>Hand-tuned numbers (provisional): {@link #CAPTURE_DOWN}, {@link #CAPTURE_H}, {@link #MAX_AIR_TICKS}, {@link #COOLDOWN}.
 */
public final class RideDriver {
    private RideDriver() {}

    public enum Phase { IDLE, ACTIVE, ENDED }

    /** The capture segment is extended this far below the entity so a boat sitting on a flat band is picked up. */
    public static final double CAPTURE_DOWN = 0.4;
    /** Walk-on capture: the surface must be within this height of the feet (either side). */
    public static final double CAPTURE_H = 0.45;
    /** Nothing moves this far in one tick on its own (a boat on ice: under 4 blocks, a long fall: 4). */
    static final double MAX_STEP = 16;
    /** An air phase lasts at most this long before the road lets go. */
    public static final int MAX_AIR_TICKS = 300;
    /** After leaving a track, do not take it again for this many ticks. */
    public static final int COOLDOWN = 25;

    public static String dimensionId(Level level) {
        return level.dimension().identifier().toString();
    }

    /**
     * One tick. {@code in} is the driver's input (ignored while idle).
     * Returns ACTIVE if the entity is riding after this tick, ENDED if a session ended during this tick, else IDLE.
     */
    public static Phase tick(Entity e, boolean clientSide, Input in, String side) {
        return tick(e, clientSide, in, side, null);
    }

    /** Same, with a vehicle profile given by the caller (the lone player carried on the road through a portal, until its boat is back). */
    public static Phase tick(Entity e, boolean clientSide, Input in, String side, VehicleProfile forced) {
        VehicleProfile profile = forced != null ? forced : RideProfiles.forEntity(e);
        RideSession s = RideRuntime.session(e, true);
        Level level = e.level();
        long now = level.getGameTime();
        Vec3 cur = RideMath.core(e.position());
        if (s.state == null && s.lastPos != null && s.lookedTick >= 0 && now - s.lookedTick > 3) s.lastPos = cur;
        s.lookedTick = now;

        // a rider carried on the road through a portal (forced profile) is not "flying" even if the game mode lets it
        if (profile == null || e.isRemoved() || forced == null && (e.isSpectator() || e instanceof Player p && (p.getAbilities().flying || p.isFallFlying() || p.isSleeping()))) {
            boolean was = s.state != null;
            if (was) end(e, s, "ineligible", side);
            s.lastPos = cur;
            return was ? Phase.ENDED : Phase.IDLE;
        }

        boolean justStarted = false;
        if (s.state == null) {
            if (!capture(e, s, profile, clientSide, cur, now, side)) {
                s.lastPos = cur;
                return Phase.IDLE;
            }
            justStarted = true;
        }
        s.profile = profile;
        s.authority = true;

        MotionState st = s.state;
        double progressBeforeStep = RideApi.progress(st);
        TrackMotion.Event ev = TrackMotion.step(st, in, profile);
        s.updateTick = now;

        // The air phase ends when it would run into real blocks, or lasts too long.
        if (!st.onTrack) {
            TrackMotion.WorldPose wp = TrackMotion.toWorld(st);
            boolean blocked = false;
            if (st.airTicks > MAX_AIR_TICKS) {
                blocked = true;
            } else {
                AABB box = e.getBoundingBox().move(wp.pos().x() - e.getX(), wp.pos().y() - e.getY(), wp.pos().z() - e.getZ());
                blocked = !justStarted && !level.noCollision(e, box);
            }
            if (blocked) {
                end(e, s, st.airTicks > MAX_AIR_TICKS ? "air_timeout" : "air_blocked", side);
                s.lastPos = RideMath.core(e.position());
                return Phase.ENDED;
            }
        }

        double progBefore = justStarted ? RideApi.progress(st) : progressBeforeStep;
        // 箱の中心の、前の tick の終わりと今（ポータルの通り抜けを確かめる線分）
        Vec3 prevEnd = s.lastPos;
        applyPose(e, s, st, justStarted);
        if (ev == TrackMotion.Event.LANDED || justStarted) s.reanchorTick = now;
        if (justStarted) RideApi.fireStart(e, st);
        RideApi.fireProgress(e, st, progBefore);
        log(side, e, s, st, ev, justStarted);
        if (!justStarted && prevEnd != null && RidePortal.hasCrosser()) {
            Vec3 now0 = RideMath.core(e.position());
            Vec3 off = RideMath.core(e.getBoundingBox().getCenter()).sub(now0);
            RidePortal.afterStep(e, prevEnd.add(off), now0.add(off));
        }
        s.lastPos = RideMath.core(e.position());
        return s.state != null ? Phase.ACTIVE : Phase.ENDED;
    }

    /** Ends the session now (vehicle yaw back to a world number, momentum handed back to vanilla). */
    public static void end(Entity e, RideSession s, String reason, String side) {
        MotionState st = s.state;
        if (st == null) return;
        TrackMotion.WorldPose wp = TrackMotion.toWorld(st);
        Vec3 fwd = st.onTrack ? wp.frame().headingVector(st.heading) : st.headingVec;
        double yaw = Math.abs(fwd.x()) + Math.abs(fwd.z()) < 1e-6 ? e.getYRot() : RideMath.yawOf(fwd);
        setBodyYaw(e, (float) yaw, true);
        if (!(e instanceof Player)) e.setXRot(0);
        e.setDeltaMovement(RideMath.mc(wp.vel()));
        e.setOnGround(false);
        e.fallDistance = 0;
        if (RideRuntime.LOG) {
            RaceLineMod.LOGGER.info("[RIDE] {} END ent={} reason={} s={} u={} airTicks={}", side, e.getId(), reason, f(st.s), f(st.u), st.airTicks);
        }
        RideApi.fireEnd(e, st.track, reason);
        s.cooldownTrack = st.track.id();
        s.cooldownUntil = e.level().getGameTime() + COOLDOWN;
        s.clear();
        s.lastPos = RideMath.core(e.position());
    }

    // ------------------------------------------------------------------ capture

    private static boolean capture(Entity e, RideSession s, VehicleProfile profile, boolean clientSide, Vec3 cur, long now, String side) {
        if (s.lastPos == null) return false;
        if (now <= s.stillUntil && e.isInterpolating()) return false; // still gliding to where it was put: the road at the old place must not take it
        Collection<Track> tracks = TrackLookups.side(clientSide).tracks(dimensionId(e.level()));
        if (tracks == null || tracks.isEmpty()) return false;
        Vec3 prev = now <= s.stillUntil ? cur : s.lastPos;
        Vec3 move = cur.sub(prev);
        if (move.lengthSq() > MAX_STEP * MAX_STEP) return false; // teleported: the way there is not a speed
        Vec3 fwd = worldForward(e, move);
        for (Track tr : tracks) {
            if (tr.id().equals(s.cooldownTrack) && now < s.cooldownUntil) continue;
            MotionState st = null;
            Track.Hit hit = tr.intersect(prev, cur.add(new Vec3(0, -CAPTURE_DOWN, 0)));
            if (hit != null) {
                // Start a ballistic phase at the previous position with the real velocity; TrackMotion lands it on the band.
                st = new MotionState();
                st.track = tr;
                st.onTrack = false;
                st.pos = prev;
                st.vel = move;
                st.headingVec = fwd;
                st.upHint = Vec3.Y;
            } else {
                Track.Projection pr = tr.nearest(cur, 3.0);
                if (pr != null) {
                    Frame f = tr.frameAt(pr.s());
                    boolean inside = Math.abs(pr.u()) <= f.width() / 2 - 0.2 && Math.abs(pr.h()) <= CAPTURE_H;
                    boolean notAtEnds = tr.closed() || (pr.s() > 0.5 && pr.s() < tr.length() - 0.5);
                    if (inside && notAtEnds) st = MotionState.fromWorld(tr, cur, move, fwd, CAPTURE_H + 0.05);
                }
            }
            if (st == null) continue;
            s.state = st;
            s.trackId = tr.id();
            s.profile = profile;
            s.authority = true;
            s.startTick = now;
            s.updateTick = now;
            s.controller = null;
            if (RideRuntime.LOG) {
                RaceLineMod.LOGGER.info("[RIDE] {} START ent={} type={} track={} via={} speed={} age={} riders={} uuid={}", side, e.getId(),
                        e.getType().toShortString(), tr.id(), hit != null ? "cross" : "near", f(move.length()), e.tickCount,
                        e.getPassengers().size(), e.getUUID());
            }
            return true;
        }
        return false;
    }

    private static Vec3 worldForward(Entity e, Vec3 move) {
        Vec3 h = new Vec3(move.x(), 0, move.z());
        if (h.length() > 0.04) return h.normalize();
        double yaw = (e instanceof Player ? e.getYRot() : e.getYRot()) * RideMath.DEG;
        return new Vec3(-StrictMath.sin(yaw), 0, StrictMath.cos(yaw));
    }

    // ------------------------------------------------------------------ apply

    /** 状態の姿勢を乗り物・乗り手へ反映する（位置・速度・向き・描画用の向き）。 */
    static void applyPose(Entity e, RideSession s, MotionState st, boolean fresh) {
        TrackMotion.WorldPose wp = TrackMotion.toWorld(st);
        Frame ref = st.track.frameAt(st.s);
        Quat veh = wp.orientation();
        Quat frameQ = ref.orientation();
        Vec3 hv = st.onTrack ? ref.headingVector(st.heading) : st.headingVec;
        double psi = st.onTrack ? st.heading : StrictMath.atan2(hv.dot(ref.b()), hv.dot(ref.t()));
        double psiDeg = RideMath.wrapDeg(psi / RideMath.DEG);

        e.setPos(wp.pos().x(), wp.pos().y(), wp.pos().z());
        e.setDeltaMovement(RideMath.mc(wp.vel()));
        e.setOnGround(st.onTrack);
        e.fallDistance = 0;
        setBodyYaw(e, (float) psiDeg, false);
        if (!(e instanceof Player)) e.setXRot(0);

        s.pushOrientation(veh, frameQ, psiDeg, fresh);
        for (Entity p : e.getPassengers()) e.positionRider(p);
    }

    /** 位置は触らず、描画・カメラ用の向きの記録だけ新しい状態へ（サーバーの写しなど、位置を自分で決めない側）。 */
    static void pushPose(RideSession s, MotionState st) {
        TrackMotion.WorldPose wp = TrackMotion.toWorld(st);
        Frame ref = st.track.frameAt(st.s);
        Vec3 hv = st.onTrack ? ref.headingVector(st.heading) : st.headingVec;
        double psi = st.onTrack ? st.heading : StrictMath.atan2(hv.dot(ref.b()), hv.dot(ref.t()));
        s.pushOrientation(wp.orientation(), ref.orientation(), RideMath.wrapDeg(psi / RideMath.DEG), true);
    }

    /**
     * Body / vehicle yaw number. For players only the body yaw (the look yaw is the player's own camera).
     * With {@code snap} the previous-tick values follow too (no interpolation sweep).
     */
    static void setBodyYaw(Entity e, float yaw, boolean snap) {
        if (e instanceof Player) {
            e.setYBodyRot(yaw);
            return;
        }
        e.setYRot(yaw);
        if (snap) e.yRotO = yaw;
        if (e instanceof LivingEntity le) {
            le.setYBodyRot(yaw);
            le.setYHeadRot(yaw);
        }
    }

    // ------------------------------------------------------------------ log

    private static void log(String side, Entity e, RideSession s, MotionState st, TrackMotion.Event ev, boolean first) {
        if (!RideRuntime.LOG) return;
        boolean event = ev != TrackMotion.Event.NONE;
        if (!event && !first && (RideRuntime.LOG_EVERY <= 0 || st.tick % RideRuntime.LOG_EVERY != 0)) return;
        RaceLineMod.LOGGER.info("[RIDE] {} t={} ent={} on={} s={} u={} h={} vt={} vb={} fn={} lap={} air={} ev={} y={} vy={}", side, st.tick, e.getId(),
                st.onTrack, f(st.s), f(st.u), f(st.h), f(st.vt), f(st.vb), f(st.lastNormalForce), st.laps, st.airTicks, ev, f(e.getY()), f(e.getDeltaMovement().y));
    }

    static String f(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }
}
