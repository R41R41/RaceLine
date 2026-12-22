package io.github.r41r41.raceline.client.ride;

import io.github.r41r41.raceline.core.math.Quat;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.ride.RideMath;
import io.github.r41r41.raceline.ride.RideRuntime;
import io.github.r41r41.raceline.ride.RideSession;
import net.minecraft.client.player.LocalPlayer;
import org.joml.Quaternionf;

/**
 * Keeps the local player's look numbers consistent while riding. On the road they are relative to the road frame (so the
 * mouse works in the frame and the look rides along with the road); off it they are the usual world yaw / pitch.
 * Converts at boarding, at landing on a different frame, and when leaving (with a short roll fade).
 */
public final class RideLook {
    private RideLook() {}

    private static boolean local;
    private static Quat lastEff = Quat.IDENTITY;
    private static long seenReanchor = Long.MIN_VALUE;
    /** Road-frame look numbers from the last tick on the road, and whether we are waiting for the vehicle after a portal into another dimension. */
    private static float savedYaw, savedPitch;
    private static boolean gap;

    public static boolean local() { return local; }

    /** The road-frame look numbers of the last tick on the road. */
    public static float roadYaw() { return savedYaw; }

    public static float roadPitch() { return savedPitch; }

    public static void reset() {
        local = false;
        gap = false;
        seenReanchor = Long.MIN_VALUE;
        RideCamera.clearFade();
    }

    /** The player is about to be put somewhere else: back to world numbers now, so that the look the server sends with it stays as sent. */
    public static void leaveNow(LocalPlayer p) {
        if (!local) return;
        setLook(p, lastEff.rotate(RideMath.dir(p.getYRot(), p.getXRot())));
        reset();
    }

    public static void tick(LocalPlayer p) {
        RideSession s = RideRuntime.carrier(p);
        long now = p.level().getGameTime();
        if (s != null && local && !p.isPassenger() && !io.github.r41r41.raceline.portal.PortalTransit.LEGACY
                && io.github.r41r41.raceline.portal.PortalTransit.active()) {
            // carried alone on the road between two dimensions: the server's look is a world yaw turned by the portal; keep the road-frame numbers
            gap = true;
            p.setYRot(savedYaw);
            p.yRotO = savedYaw;
            p.setXRot(savedPitch);
            p.xRotO = savedPitch;
            p.yHeadRot = savedYaw;
            p.yHeadRotO = savedYaw;
            handsFollow(p);
            return;
        }
        if (s != null) {
            Quat eff = RideCamera.effective(s.curFrame, RideCamera.rollK(s, now, 0));
            if (!local) {
                // boarding: keep looking where we were looking, expressed in the road frame
                Vec3 dw = RideMath.dir(p.getYRot(), p.getXRot());
                setLook(p, eff.conjugate().rotate(dw));
                local = true;
                RideCamera.clearFade();
            } else if (gap && !io.github.r41r41.raceline.portal.PortalTransit.LEGACY) {
                // back on the road after a portal into another dimension: the road frame continues through the portal, so the look
                // numbers (road-frame numbers) stay as they were; what the server sent meanwhile is a world yaw that was turned by the portal
                p.setYRot(savedYaw);
                p.yRotO = savedYaw;
                p.setXRot(savedPitch);
                p.xRotO = savedPitch;
                p.yHeadRot = savedYaw;
                p.yHeadRotO = savedYaw;
                handsFollow(p);
            } else if (s.reanchorTick > seenReanchor) {
                // the frame jumped (landed on the band after a flight): keep the world look direction
                Vec3 dw = lastEff.rotate(RideMath.dir(p.getYRot(), p.getXRot()));
                setLook(p, eff.conjugate().rotate(dw));
            }
            gap = false;
            lastEff = eff;
            seenReanchor = s.reanchorTick;
            savedYaw = p.getYRot();
            savedPitch = p.getXRot();
        } else if (local && io.github.r41r41.raceline.portal.PortalTransit.active()) {
            // between two dimensions the vehicle is briefly gone: not leaving the road, the numbers stay road-frame numbers
            gap = !io.github.r41r41.raceline.portal.PortalTransit.LEGACY;
            return;
        } else if (local) {
            // leaving: back to world numbers; the leftover roll relaxes over a few ticks
            float yawL = p.getYRot(), pitchL = p.getXRot();
            Vec3 dw = lastEff.rotate(RideMath.dir(yawL, pitchL));
            Quaternionf cameraBefore = RideRender.toJoml(lastEff).mul(RideCamera.lookRotation(yawL, pitchL));
            setLook(p, dw);
            Quaternionf cameraAfter = RideCamera.lookRotation(p.getYRot(), p.getXRot());
            RideCamera.startFade(cameraBefore.mul(cameraAfter.invert()), now);
            local = false;
        }
    }

    /**
     * A server position packet just set the player's look. Right after a portal into another dimension it carries a world yaw that was
     * turned by the portal, while our numbers are road-frame numbers that did not change: put them back at once (before the next frame
     * is drawn), so the screen never turns sideways, not even for one frame.
     */
    public static void afterServerLook(LocalPlayer p) {
        if (!local || io.github.r41r41.raceline.portal.PortalTransit.LEGACY || !io.github.r41r41.raceline.portal.PortalTransit.active()) return;
        if (Math.abs(RideMath.wrapDeg(p.getYRot() - savedYaw)) < 45.0) return; // a normal mouse turn: leave it
        p.setYRot(savedYaw);
        p.yRotO = savedYaw;
        p.setXRot(savedPitch);
        p.xRotO = savedPitch;
        p.yHeadRot = savedYaw;
        p.yHeadRotO = savedYaw;
        handsFollow(p);
    }

    /** The hand lags behind the look by a few degrees; when the look numbers are put back it must not swing round from the other ones. */
    private static void handsFollow(LocalPlayer p) {
        if (Math.abs(p.yBob - savedYaw) > 45.0F || Math.abs(p.yBobO - savedYaw) > 45.0F) {
            p.yBob = savedYaw;
            p.yBobO = savedYaw;
        }
        if (Math.abs(p.xBob - savedPitch) > 45.0F || Math.abs(p.xBobO - savedPitch) > 45.0F) {
            p.xBob = savedPitch;
            p.xBobO = savedPitch;
        }
    }

    private static void setLook(LocalPlayer p, Vec3 dir) {
        float yaw = (float) RideMath.wrapDeg(RideMath.yawOf(dir));
        float pitch = Math.max(-90.0F, Math.min(90.0F, (float) RideMath.pitchOf(dir)));
        p.setYRot(yaw);
        p.yRotO = yaw;
        p.setXRot(pitch);
        p.xRotO = pitch;
        p.yHeadRot = yaw;
        p.yHeadRotO = yaw;
    }
}
