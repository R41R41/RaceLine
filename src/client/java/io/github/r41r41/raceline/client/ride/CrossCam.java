package io.github.r41r41.raceline.client.ride;

import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.TrackMotion;
import io.github.r41r41.raceline.ride.RideMath;
import io.github.r41r41.raceline.ride.RidePortal;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Camera position for the first moments after a portal into another dimension. The entities are swapped, ticks may run in a bunch and
 * the interpolation fraction restarts, so the entity-based camera stutters. For a short time the camera is instead moved along the road
 * by real time from the state carried through the portal (start position = the camera of the first frame after the crossing), then it
 * is blended back to the entity-based position.
 */
public final class CrossCam {
    private CrossCam() {}

    /** Seconds on the pure road estimate, then seconds of blending back to the entity camera. */
    private static final double HOLD = 0.40, BLEND = 0.40;
    private static final double MAX_GAP = 4.0;

    /** The player's boat as it was before the crossing: drawn in its place while the new world has no boat for the player yet. */
    private static net.minecraft.world.entity.Entity lastBoat, ghostBoat;

    /** The old boat, placed with the camera, while the player has no vehicle in the new world (null otherwise). */
    public static net.minecraft.world.entity.Entity ghost() {
        net.minecraft.world.entity.Entity g = ghostBoat;
        Vec3 adj = lastAdj;
        if (!active || g == null || adj == null || boatRel == null) return null;
        net.minecraft.client.player.LocalPlayer pl = net.minecraft.client.Minecraft.getInstance().player;
        net.minecraft.world.entity.Entity pv = pl == null ? null : pl.getVehicle();
        // no vehicle yet, or still the boat of the old world (removed / from another level object): draw the old boat in its place
        if (pl == null || pv != null && !pv.isRemoved() && pv.level() == pl.level()) return null;
        Vec3 p = adj.subtract(boatRel);
        g.setPos(p.x, p.y, p.z);
        g.xo = g.xOld = p.x;
        g.yo = g.yOld = p.y;
        g.zo = g.zOld = p.z;
        return g;
    }

    private static final boolean dbg = io.github.r41r41.raceline.ride.RideRuntime.LOG;
    private static int lightVeh = -1, lightPlayer = -1;

    public static boolean isActive() { return active; }

    /**
     * Light of the player's own boat / the player. Right after a portal the chunk the entity really stands in may not have light data on the client
     * yet (the entity would be drawn black in a dark world): keep the brightness it had before the crossing until the data is there.
     */
    public static int light(boolean vehicle, int own) {
        int mem = vehicle ? lightVeh : lightPlayer;
        if (!active) {
            if (vehicle) lightVeh = own; else lightPlayer = own;
            return own;
        }
        if (mem < 0) return own;
        int block = Math.max((own >> 4) & 15, (mem >> 4) & 15), sky = Math.max((own >> 20) & 15, (mem >> 20) & 15);
        return block << 4 | sky << 20;
    }

    private static Level lastLevel;
    private static boolean active;
    private static long t0;
    private static MotionState vs;
    private static Vec3 c0;
    private static io.github.r41r41.raceline.core.math.Vec3 p0;
    private static double s0;

    /** How far this frame's camera was moved from the entity-based place. The player's own vehicle and the player are drawn moved by the same amount. */
    private static volatile Vec3 offset = Vec3.ZERO;
    /** Camera of this frame, the camera-to-boat vector of the first frame, and how far the camera has blended back to the entity (0..1). */
    private static volatile Vec3 lastAdj;
    private static Vec3 boatRel;
    private static volatile double lastBlend = 1.0;

    /** Where to draw the player's own vehicle: with the camera, at the distance it had from the camera in the first frame; blended back to the entity at the end. */
    public static Vec3 boat(Vec3 entityBased) {
        Vec3 adj = lastAdj;
        if (!active || adj == null || boatRel == null) return entityBased.add(offset);
        // follow the camera (the boat stays at the same place on screen); only at the very end hand over to the entity's own place
        return adj.subtract(boatRel).lerp(entityBased, Math.pow(lastBlend, 8));
    }

    public static Vec3 offset() { return offset; }

    public static Vec3 adjust(Level level, Vec3 cam, float partial) {
        Vec3 r = adjust0(level, cam, partial);
        offset = r == cam ? Vec3.ZERO : r.subtract(cam);
        lastAdj = r;
        return r;
    }

    private static Vec3 adjust0(Level level, Vec3 cam, float partial) {
        if (io.github.r41r41.raceline.portal.PortalTransit.LEGACY) return cam;
        if (level != lastLevel) {
            Level prev = lastLevel;
            lastLevel = level;
            active = false;
            if (prev != null && io.github.r41r41.raceline.portal.PortalTransit.active()) {
                ghostBoat = lastBoat;
                start(cam, partial);
            }
        }
        if (!active) {
            net.minecraft.client.player.LocalPlayer pl = net.minecraft.client.Minecraft.getInstance().player;
            if (pl != null && pl.getVehicle() != null) lastBoat = pl.getVehicle();
        }
        if (dbg && active) {
            net.minecraft.client.player.LocalPlayer pl = net.minecraft.client.Minecraft.getInstance().player;
            net.minecraft.world.entity.Entity v = pl == null ? null : pl.getVehicle();
            io.github.r41r41.raceline.RaceLineMod.LOGGER.info("[RIDE] crosscam veh={} removed={} sameLevel={} age={} ghost={}", v == null ? "null" : v.getId(),
                    v != null && v.isRemoved(), v != null && v.level() == pl.level(), v == null ? -1 : v.tickCount, ghostBoat == null ? "none" : ghostBoat.getId());
        }
        if (!active) return cam;
        double e = (System.nanoTime() - t0) / 1e9;
        if (e > HOLD + BLEND) {
            active = false;
            return cam;
        }
        vs.s = s0 + vs.vt * 20.0 * e;
        io.github.r41r41.raceline.core.math.Vec3 w;
        try {
            w = TrackMotion.toWorld(vs).pos();
        } catch (RuntimeException ex) {
            active = false;
            return cam;
        }
        Vec3 v = c0.add(RideMath.mc(w.sub(p0)));
        if (v.distanceTo(cam) > MAX_GAP) {
            active = false;
            return cam;
        }
        double a = e < HOLD ? 0.0 : (e - HOLD) / BLEND;
        a = a * a * (3 - 2 * a);
        lastBlend = a;
        return v.lerp(cam, a);
    }

    private static void start(Vec3 cam, float partial) {
        RidePortal.Pre pre = RidePortal.pre();
        if (pre == null) return;
        String[] tid = new String[1];
        MotionState ns = RidePortal.carriedState(pre, true, tid);
        if (ns == null || !ns.onTrack) return;
        ns.s -= (1.0 - partial) * ns.vt; // the camera of this frame is partway through the tick
        vs = ns;
        s0 = ns.s;
        c0 = cam;
        lastBlend = 0.0;
        boatRel = null;
        net.minecraft.client.player.LocalPlayer pl = net.minecraft.client.Minecraft.getInstance().player;
        if (pl != null && pl.getVehicle() != null) {
            net.minecraft.world.entity.Entity b = pl.getVehicle();
            boatRel = cam.subtract(new Vec3(net.minecraft.util.Mth.lerp(partial, b.xo, b.getX()), net.minecraft.util.Mth.lerp(partial, b.yo, b.getY()),
                    net.minecraft.util.Mth.lerp(partial, b.zo, b.getZ())));
        }
        p0 = TrackMotion.toWorld(ns).pos();
        t0 = System.nanoTime();
        active = true;
    }
}
