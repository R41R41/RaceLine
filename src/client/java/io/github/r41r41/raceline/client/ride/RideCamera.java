package io.github.r41r41.raceline.client.ride;

import io.github.r41r41.raceline.core.math.Quat;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.ride.RideDriver;
import io.github.r41r41.raceline.ride.RideRuntime;
import io.github.r41r41.raceline.ride.RideSession;
import io.github.r41r41.raceline.world.TrackLookups;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import org.joml.Quaternionf;

/**
 * The camera on the road. The camera's orientation is {@code frame * look}: the road frame (forward T, up N), eased by the
 * roll setting and by a short ramp after boarding, times the vanilla look rotation built from the player's look numbers,
 * which are road-local while riding (see {@link io.github.r41r41.raceline.ride.RideSession}). So the mouse turns the view
 * about the road's up axis, and "right" stays right when the road is upside down.
 *
 * <p>Provisional numbers: {@link #RAMP_TICKS}, {@link #FADE_TICKS}, the 0.45 camera margin.
 */
public final class RideCamera {
    /** Dev diagnostics: world-space Y of the camera's up and forward vectors in the last frame the road camera drove. */
    public static volatile float lastUpY, lastFwdY;
    private static int frameNo, logged;

    /** Dev diagnostics (only with -Draceline.devCapture): road-frame normal vs the camera axes, every 5th rendered frame. */
    public static void frameLog(net.minecraft.world.entity.Entity e, float partial) {
        if (!DevCapture.enabled() || logged > 600 || (frameNo++ % 5) != 0) return;
        var s = io.github.r41r41.raceline.ride.RideRuntime.carrier(e);
        if (s == null || s.state == null) return;
        logged++;
        var n = s.state.track.frameAt(s.state.s).n();
        io.github.r41r41.raceline.RaceLineMod.LOGGER.info(String.format(java.util.Locale.ROOT, "[RIDE] frame s=%.1f nY=%.3f camUpY=%.3f camFwdY=%.3f", s.state.s, n.y(), lastUpY, lastFwdY));
    }

    private RideCamera() {}

    /** The roll builds up over this many ticks after boarding, so the horizon does not snap. */
    public static final int RAMP_TICKS = 10;
    /** The leftover roll relaxes to level over this many ticks after leaving the road. */
    public static final int FADE_TICKS = 14;

    private static double lastFlatYaw;
    /** Correction left over from leaving the road (null when none); camera = fade * vanilla look. */
    static Quaternionf fade;
    static long fadeStart;

    public record View(net.minecraft.world.phys.Vec3 pos, Quaternionf rotation) {}

    // ---------------------------------------------------------------- frame easing

    /** Yaw-only orientation facing the same way as the frame's forward axis (keeps the horizon level). */
    static Quat flat(Quat frame) {
        Vec3 t = frame.rotate(Vec3.Z);
        if (Math.abs(t.x()) + Math.abs(t.z()) > 0.2) lastFlatYaw = StrictMath.atan2(t.x(), t.z());
        return Quat.fromAxisAngle(Vec3.Y, lastFlatYaw);
    }

    /** The frame the camera follows: level at k = 0, the road's frame at k = 1. */
    public static Quat effective(Quat frame, double k) {
        if (k >= 0.9999) return frame;
        return flat(frame).slerp(frame, k);
    }

    /** Roll amount: the user's setting, ramped in after boarding. */
    public static double rollK(RideSession s, long now, float partial) {
        double ramp = Math.min(1.0, Math.max(0.0, (now - s.startTick + partial) / RAMP_TICKS));
        ramp = ramp * ramp * (3 - 2 * ramp);
        return RideConfig.cameraRoll() * ramp;
    }

    // ---------------------------------------------------------------- the view

    /** Returns the camera pose, or null when this camera entity is not on the road (and no fade is running). */
    public static View compute(Entity entity, Level level, float partial, double eyeHeight, boolean detached, boolean mirror) {
        RideSession s = RideRuntime.carrier(entity);
        long now = level.getGameTime();
        Quaternionf frame;
        if (s != null) {
            double k = rollK(s, now, partial);
            Quat a = effective(s.prevFrame, k), b = effective(s.curFrame, k);
            frame = RideRender.toJoml(a.slerp(b, partial));
        } else if (fade != null) {
            double t = (now - fadeStart + partial) / FADE_TICKS;
            if (t >= 1) {
                fade = null;
                return null;
            }
            t = t * t * (3 - 2 * t);
            frame = new Quaternionf(fade).slerp(new Quaternionf(), (float) t);
        } else {
            return null;
        }

        float yaw = entity.getViewYRot(partial), pitch = entity.getViewXRot(partial);
        if (detached && mirror) {
            yaw += 180.0F;
            pitch = -pitch;
        }
        Quaternionf look = lookRotation(yaw, pitch);
        Quaternionf rot = new Quaternionf(frame).mul(look);

        double px = Mth.lerp(partial, entity.xo, entity.getX());
        double py = Mth.lerp(partial, entity.yo, entity.getY());
        double pz = Mth.lerp(partial, entity.zo, entity.getZ());
        org.joml.Vector3f up = frame.transform(new org.joml.Vector3f(0, (float) eyeHeight, 0));
        net.minecraft.world.phys.Vec3 eye = new net.minecraft.world.phys.Vec3(px + up.x, py + up.y, pz + up.z);
        net.minecraft.world.phys.Vec3 pos = eye;

        if (detached) {
            double dist = cameraDistance(entity);
            org.joml.Vector3f back = rot.transform(new org.joml.Vector3f(0, 0, 1));
            net.minecraft.world.phys.Vec3 dir = new net.minecraft.world.phys.Vec3(back.x, back.y, back.z);
            net.minecraft.world.phys.Vec3 want = eye.add(dir.scale(dist));
            double len = dist;
            // blocks
            HitResult hit = level.clip(new ClipContext(eye, want, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, entity));
            if (hit.getType() != HitResult.Type.MISS) len = Math.min(len, hit.getLocation().distanceTo(eye) - 0.2);
            // the road band itself: do not end up behind its surface (loops curve toward the camera)
            for (Track tr : TrackLookups.client().tracks(RideDriver.dimensionId(level))) {
                Track.Hit h = tr.intersect(new Vec3(eye.x, eye.y, eye.z), new Vec3(want.x, want.y, want.z));
                if (h != null) len = Math.min(len, h.tParam() * dist - 0.45);
            }
            len = Math.max(0.3, len);
            pos = eye.add(dir.scale(len));
        }
        return new View(pos, rot);
    }

    /** Vanilla's look rotation for world-style yaw / pitch numbers (Camera.setRotation). */
    public static Quaternionf lookRotation(float yaw, float pitch) {
        return new Quaternionf().rotationYXZ((float) Math.PI - yaw * (float) (Math.PI / 180.0), -pitch * (float) (Math.PI / 180.0), 0.0F);
    }

    private static double cameraDistance(Entity entity) {
        float scale = 1.0F, dist = 4.0F;
        if (entity instanceof LivingEntity le) {
            scale = le.getScale();
            dist = (float) le.getAttributeValue(Attributes.CAMERA_DISTANCE);
        }
        float mScale = scale, mDist = dist;
        if (entity.isPassenger() && entity.getVehicle() instanceof LivingEntity m) {
            mScale = m.getScale();
            mDist = (float) m.getAttributeValue(Attributes.CAMERA_DISTANCE);
        }
        return Math.max(scale * dist, mScale * mDist);
    }

    public static void startFade(Quaternionf from, long now) {
        fade = from;
        fadeStart = now;
    }

    public static void clearFade() { fade = null; }

    public static Minecraft mc() { return Minecraft.getInstance(); }
}
