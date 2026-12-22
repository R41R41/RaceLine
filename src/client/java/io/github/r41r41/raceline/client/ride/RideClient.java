package io.github.r41r41.raceline.client.ride;

import io.github.r41r41.raceline.core.motion.Autopilot;
import io.github.r41r41.raceline.core.motion.Input;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.ride.DevTrack;
import io.github.r41r41.raceline.ride.RideApi;
import io.github.r41r41.raceline.ride.RideDriver;
import io.github.r41r41.raceline.ride.RideProfiles;
import io.github.r41r41.raceline.ride.RideRuntime;
import io.github.r41r41.raceline.ride.RideSession;
import io.github.r41r41.raceline.ride.RideStateData;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Client entry point of the ride layer. Called once from RaceLineClient.
 *
 * <p>The local player decides the motion of itself (on foot) or of the vehicle it controls. That is stepped here at the
 * end of every client tick, the result is sent to the server, and the camera / render mixins read the session.
 */
public final class RideClient {
    private RideClient() {}

    private static Entity lastTarget;
    private static int tickCount;
    private static int errors;
    private static final boolean STEER_TEST = Boolean.getBoolean("raceline.devSteerTest");

    public static void init() {
        RideConfig.load();
        RideClientNet.init();
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            try {
                tick(mc);
            } catch (RuntimeException ex) {
                if (errors++ < 5) io.github.r41r41.raceline.RaceLineMod.LOGGER.error("[RIDE] client tick failed", ex);
            }
        });
    }

    /** Is this entity one the local player drives (so server payloads about it must be ignored)? */
    public static boolean drivenLocally(Minecraft mc, Entity e) {
        return mc.player != null && driveTarget(mc.player) == e;
    }

    static Entity driveTarget(LocalPlayer p) {
        if (!p.isPassenger()) return p;
        Entity v = p.getVehicle();
        return v != null && v.getControllingPassenger() == p ? v : null;
    }

    private static long lastNano;

    private static void tick(Minecraft mc) {
        long nowNano = System.nanoTime();
        if (RideRuntime.LOG && lastNano != 0 && nowNano - lastNano > 300_000_000L) {
            io.github.r41r41.raceline.RaceLineMod.LOGGER.info("[RIDE] client tick gap {} ms", (nowNano - lastNano) / 1_000_000L);
        }
        lastNano = nowNano;
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            lastTarget = null;
            RideLook.reset();
            return;
        }
        if (tickCount++ % 40 == 0) DevTrack.install();

        Entity target = driveTarget(p);
        // between two dimensions the player briefly stands alone on the road (the vehicle is not there yet): do not start a walking session
        // for it, that would convert the look numbers and capture a fresh road frame
        boolean gapDrive = !io.github.r41r41.raceline.portal.PortalTransit.LEGACY && target == p && RideLook.local()
                && io.github.r41r41.raceline.portal.PortalTransit.active();
        if (gapDrive) target = null;
        if (target != lastTarget) {
            releaseOld(lastTarget);
            lastTarget = target;
        }
        if (gapDrive) gapDrive(mc, p);
        if (target != null) installCarry(mc, target);
        if (target != null && RideProfiles.forEntity(target) != null) {
            RideSession s = RideRuntime.session(target, true);
            RideDriver.Phase ph = RideDriver.tick(target, true, RideApi.filterClientInput(readInput(p, s, target)), "client");
            if (ph == RideDriver.Phase.ACTIVE) {
                RideStateData now = RideStateData.of(target.getId(), s);
                RideClientNet.send(now);
                if (target != p) {
                    lastRide = now;
                    lastRideDim = RideDriver.dimensionId(mc.level);
                    lastRideNano = System.nanoTime();
                }
            }
            else if (ph == RideDriver.Phase.ENDED) RideClientNet.send(RideStateData.inactive(target.getId()));
        }
        RideLook.tick(p);
        DevCapture.tick(mc);
    }

    /**
     * Through a portal into another dimension the boat and the rider arrive a few ticks apart. Meanwhile the lone player is carried along
     * the road with the carried state and the boat's profile, so the camera keeps moving; the boat takes the advanced state over when it is back.
     */
    private static io.github.r41r41.raceline.core.math.Vec3 gapSeat;
    /** When the vehicle last took the carried road state over after a portal. */
    private static long takenNano;
    /** The road state of the vehicle after its last driven tick, and where/when that was. */
    private static RideStateData lastRide;
    private static String lastRideDim;
    private static long lastRideNano;
    /** The vehicle that was there right after the crossing can be replaced once more (gone for a few ticks). Only this long after the crossing. */
    private static final long REGAP_NANOS = 1_000_000_000L;
    /** ... and it is back within this time, or it does not come back at all. */
    private static final long REGAP_WAIT_NANOS = 500_000_000L;
    /** The first gap of a crossing: as long as the server's carry packet is good for ({@link #installCarry}), the vehicle cannot take over later. */
    private static final long GAP_WAIT_NANOS = 3_000_000_000L;
    /** The lone rider is carried on until this time at the latest (0 = nobody is carried). */
    private static long gapUntil;

    /** The server ended the ride on purpose (placed the player, closed the race): there is no vehicle to wait for. */
    /** Further than this from where the road has the walker, a position from the server is a teleport and not a small correction. */
    private static final double TELEPORT_DIST = 4.0;

    /** The server just set the position of the local player. Whoever walks on a road and is teleported away must not be pulled back onto it. */
    public static void afterServerPosition(LocalPlayer p, boolean lookSent) {
        if (p.isPassenger() || io.github.r41r41.raceline.portal.PortalTransit.active()) return;
        RideSession s = RideRuntime.session(p, false);
        if (s == null) return;
        if (s.state == null) {
            io.github.r41r41.raceline.core.math.Vec3 at = io.github.r41r41.raceline.ride.RideMath.core(p.position());
            if (s.lastPos != null && at.sub(s.lastPos).length() > TELEPORT_DIST) s.lastPos = at; // the way there is not a speed
            return;
        }
        if (!s.authority) return;
        net.minecraft.world.phys.Vec3 on = io.github.r41r41.raceline.ride.RideMath.mc(io.github.r41r41.raceline.core.motion.TrackMotion.toWorld(s.state).pos());
        if (on.distanceTo(p.position()) < TELEPORT_DIST) return;
        float yaw = p.getYRot(), pitch = p.getXRot();
        RideDriver.end(p, s, "teleported", "client");
        p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        s.cooldownTrack = null;
        p.setYRot(yaw);
        p.setXRot(pitch);
        if (lookSent) RideLook.reset();
        else RideLook.leaveNow(p);
        RideClientNet.send(RideStateData.inactive(p.getId()));
    }

    public static void forgetRide() {
        lastRide = null;
        // nor may a crossing made just before start the carrying now: its vehicle was taken away before it reached the other side
        takenNano = System.nanoTime();
        RideClientNet.carry = null;
        if (gapUntil != 0) gapUntil = 1; // already carried on for it: ends at the next tick
    }

    private static void gapDrive(Minecraft mc, LocalPlayer p) {
        RideSession cur = RideRuntime.session(p, false);
        if (cur != null && cur.state != null && gapUntil != 0 && System.nanoTime() > gapUntil) {
            RideDriver.end(p, cur, "vehicle gone", "client"); // it did not come back: the server took it away
            p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO); // the speed was the vehicle's: without it the rider would slide on along the ice
            forgetRide(); // do not start over from where the vehicle was last seen
            RideClientNet.send(RideStateData.inactive(p.getId()));
            return;
        }
        if (cur == null || cur.state == null) {
            gapUntil = 0;
            // the state on the other side: worked out here from what we had when we went in (the server's carry packet comes later)
            RideStateData d = null;
            long wait = GAP_WAIT_NANOS;
            io.github.r41r41.raceline.ride.RidePortal.Pre pre = io.github.r41r41.raceline.ride.RidePortal.pre();
            // a portal crossing that the vehicle has already taken over is finished: a rider who is alone later (the server took the vehicle away,
            // e.g. the race room closed) must not be carried along the old road state again
            if (pre != null && pre.nano() <= takenNano) {
                // ... except in the first moments: the vehicle is only being replaced, go on from where it had got to
                if (System.nanoTime() - pre.nano() < REGAP_NANOS && lastRide != null && lastRideNano > pre.nano()
                        && RideDriver.dimensionId(mc.level).equals(lastRideDim)) {
                    gapSeat = pre.seatLocal();
                    d = lastRide;
                    wait = REGAP_WAIT_NANOS;
                }
                pre = null;
            }
            if (pre != null) gapSeat = pre.seatLocal();
            if (pre != null) {
                String[] tid = new String[1];
                io.github.r41r41.raceline.core.motion.MotionState ns = io.github.r41r41.raceline.ride.RidePortal.carriedState(pre, true, tid);
                if (ns != null) {
                    RideSession tmp = new RideSession();
                    tmp.state = ns;
                    tmp.trackId = tid[0];
                    tmp.profile = pre.profile();
                    d = RideStateData.of(p.getId(), tmp);
                }
            }
            if (d == null && RideClientNet.carryNano > takenNano) d = RideClientNet.carry;
            if (d == null) return;
            io.github.r41r41.raceline.core.track.Track tr = io.github.r41r41.raceline.world.TrackLookups.client().get(RideDriver.dimensionId(mc.level), d.trackId());
            if (tr == null || !io.github.r41r41.raceline.ride.RideSync.apply(p, d, tr, mc.level.getGameTime(), null)) return;
            cur = RideRuntime.session(p, true);
            gapUntil = System.nanoTime() + wait;
            cur.reanchorTick = -1;
            cur.lastPos = io.github.r41r41.raceline.ride.RideMath.core(p.position());
        }
        cur.authority = true;
        io.github.r41r41.raceline.core.motion.VehicleProfile prof = cur.profile;
        if (prof == null) return;
        double z0 = p.getZ();
        RideDriver.Phase ph = RideDriver.tick(p, true, RideApi.filterClientInput(readInput(p, cur, p)), "client", prof);
        // sit where the vehicle would seat the rider (the vehicle's own point is the feet position of a lone player otherwise: the eye would dip)
        if (ph == RideDriver.Phase.ACTIVE && gapSeat != null) {
            io.github.r41r41.raceline.core.math.Vec3 o = cur.curVeh.rotate(gapSeat);
            net.minecraft.world.phys.Vec3 off = io.github.r41r41.raceline.ride.RideMath.mc(o);
            p.setPos(p.getX() + off.x, p.getY() + off.y, p.getZ() + off.z);
            cur.lastPos = io.github.r41r41.raceline.ride.RideMath.core(p.position());
        }
        if (RideRuntime.LOG) {
            io.github.r41r41.raceline.RaceLineMod.LOGGER.info("[RIDE] gapdrive phase={} s={} z {} -> {} vt={}", ph, cur.state == null ? "-" : cur.state.s, z0, p.getZ(),
                    cur.state == null ? 0 : cur.state.vt);
        }
    }

    /** The boat is back: it continues from where the carried player has got to. Returns false if there was no carried player. */
    private static boolean takeOverFromGap(Minecraft mc, Entity boat, LocalPlayer p) {
        RideSession g = RideRuntime.session(p, false);
        if (g == null || g.state == null || p.getVehicle() != boat) return false;
        RideStateData d2 = RideStateData.of(boat.getId(), g);
        io.github.r41r41.raceline.core.track.Track tr = io.github.r41r41.raceline.world.TrackLookups.client().get(RideDriver.dimensionId(mc.level), d2.trackId());
        if (tr == null || !io.github.r41r41.raceline.ride.RideSync.apply(boat, d2, tr, mc.level.getGameTime(), null)) return false;
        takenNano = System.nanoTime();
        gapUntil = 0;
        g.clear();
        io.github.r41r41.raceline.ride.RidePortal.restoreClientLooks(boat);
        RideSession s = RideRuntime.session(boat, true);
        s.authority = true;
        s.reanchorTick = -1;
        s.profile = RideProfiles.forEntity(boat);
        s.lastPos = io.github.r41r41.raceline.ride.RideMath.core(boat.position());
        if (RideRuntime.LOG) {
            io.github.r41r41.raceline.RaceLineMod.LOGGER.info("[RIDE] client boat back after portal ent={} continues at s={}", boat.getId(), d2.s());
        }
        return true;
    }

    /** After a portal into another dimension the server sends the road state; we take it over when we drive that entity and its road is known. */
    private static void installCarry(Minecraft mc, Entity target) {
        RideStateData d = RideClientNet.carry;
        if (d == null) return;
        if (System.nanoTime() - RideClientNet.carryNano > 3_000_000_000L) {
            RideClientNet.carry = null;
            return;
        }
        if (!io.github.r41r41.raceline.portal.PortalTransit.LEGACY && target != mc.player && mc.player != null && takeOverFromGap(mc, target, mc.player)) return;
        if (d.entityId() != target.getId()) return;
        io.github.r41r41.raceline.core.track.Track tr = io.github.r41r41.raceline.world.TrackLookups.client().get(RideDriver.dimensionId(mc.level), d.trackId());
        if (tr == null) return; // the dimension's roads have not arrived yet
        // not cleared yet: right after a level change the entity can be created again, and a fresh capture would drop the carried
        // state (progress, portal count). It stays pending for a few seconds and is installed again whenever the session lacks it.
        RideSession cur = RideRuntime.session(target, false);
        if (cur != null && cur.state != null && cur.trackId.equals(d.trackId()) && cur.state.portals >= d.portals()) return;
        long now = mc.level.getGameTime();
        // the vehicle can be made once more right after it took over: go on from where it had got to, not from the portal again
        if (target != mc.player && lastRide != null && lastRideNano > RideClientNet.carryNano && System.nanoTime() - lastRideNano < REGAP_WAIT_NANOS
                && lastRide.trackId().equals(d.trackId()) && lastRide.portals() == d.portals() && RideDriver.dimensionId(mc.level).equals(lastRideDim)) d = lastRide;
        if (!io.github.r41r41.raceline.ride.RideSync.apply(target, d, tr, now, null)) return;
        RideSession s = RideRuntime.session(target, true);
        s.authority = true;
        if (!io.github.r41r41.raceline.portal.PortalTransit.LEGACY) {
            s.reanchorTick = -1; // the look numbers are road-frame numbers and stay valid through the portal: no "frame jumped" conversion
            io.github.r41r41.raceline.ride.RidePortal.restoreClientLooks(target);
        }
        takenNano = System.nanoTime();
        s.profile = RideProfiles.forEntity(target);
        s.lastPos = io.github.r41r41.raceline.ride.RideMath.core(target.position());
        if (RideRuntime.LOG) {
            io.github.r41r41.raceline.RaceLineMod.LOGGER.info("[RIDE] client took over the road after a portal into {} ent={} track={} s={} portals={}",
                    RideDriver.dimensionId(mc.level), target.getId(), d.trackId(), d.s(), d.portals());
        }
    }

    /** The player stopped driving this entity (dismounted, or mounted something). */
    private static void releaseOld(Entity old) {
        if (old == null || old.isRemoved()) return;
        RideSession s = RideRuntime.session(old, false);
        if (s == null || s.state == null || !s.authority) return;
        if (old instanceof net.minecraft.world.entity.player.Player) {
            RideDriver.end(old, s, "mounted", "client");
            RideClientNet.send(RideStateData.inactive(old.getId()));
        } else {
            // a vehicle keeps moving on the road; from now on the server drives it and tells us
            s.authority = false;
        }
    }

    private static Input readInput(LocalPlayer p, RideSession s, Entity target) {
        VehicleProfile prof = s.profile != null ? s.profile : RideProfiles.forEntity(target);
        if (STEER_TEST && s.state != null && s.state.onTrack) {
            double ss = s.state.s;
            // dev: hold full right on a straight (s 20-40) and on the loop's inverted part (s 120-145), autopilot elsewhere
            if ((ss >= 22 && ss <= 30) || (ss >= 124 && ss <= 136)) return new Input(1, 1);
        }
        if (RideClientNet.autopilot) {
            if (s.state != null && s.state.onTrack && prof != null) return new Input(1, Autopilot.steer(s.state, prof));
            return Input.NONE;
        }
        var k = p.input.keyPresses;
        double throttle = (k.forward() ? 1 : 0) - (k.backward() ? 1 : 0);
        double steer = (k.right() ? 1 : 0) - (k.left() ? 1 : 0);
        return new Input(throttle, steer);
    }
}
