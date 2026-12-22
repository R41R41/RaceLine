package io.github.r41r41.raceline.client.ride;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.r41r41.raceline.core.math.Quat;
import io.github.r41r41.raceline.ride.RideRuntime;
import io.github.r41r41.raceline.ride.RideSession;
import net.minecraft.world.entity.Entity;
import org.joml.Quaternionf;

/** Orientation lookups for drawing bodies and vehicles on the road. */
public final class RideRender {
    private RideRender() {}

    public static Quaternionf toJoml(Quat q) {
        return new Quaternionf(q.x(), q.y(), q.z(), q.w());
    }

    public static Quat fromJoml(Quaternionf q) {
        return new Quat(q.w, q.x, q.y, q.z);
    }

    /** The vehicle orientation to draw this entity with (its own, or its vehicle's), or null when it is not on the road. */
    public static Quaternionf vehicleQuat(Entity e, float partial) {
        Entity o = owner(e);
        RideSession s = RideRuntime.carrier(o);
        if (s == null) return null;
        Quat q = s.prevVeh.slerp(s.curVeh, partial);
        Quat turn = io.github.r41r41.raceline.portal.PortalCompat.poseRotation(o); // drawn behind a portal: the road's frame is that of the entrance
        return toJoml(turn == null ? q : turn.mul(q));
    }

    /**
     * Whose road frame to draw with. Normally the entity's own; while the portal mod shows the old boat with its rider, the boat's: the lone
     * rider may meanwhile have a session of its own on the road of the new world, and that frame is not turned by the portal any more.
     */
    private static Entity owner(Entity e) {
        Entity v = e.getVehicle();
        return v != null && io.github.r41r41.raceline.portal.PortalCompat.poseRotation(v) != null && RideRuntime.carrier(v) != null ? v : e;
    }

    public static double headingDeg(Entity e, float partial) {
        RideSession s = RideRuntime.carrier(owner(e));
        if (s == null) return 0;
        double a = s.prevHeadingDeg, b = s.headingDeg;
        double d = ((b - a + 540.0) % 360.0) - 180.0;
        return a + d * partial;
    }

    /** Multiply the pose stack by a rotation (the method name differs between the two builds). */
    public static void rotate(PoseStack stack, Quaternionf q) {
        //? if >=26.1 {
        stack.rotate(q);
        //?} else {
        /*stack.mulPose(q);
        *///?}
    }
}
