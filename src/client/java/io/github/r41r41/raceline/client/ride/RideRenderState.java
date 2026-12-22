package io.github.r41r41.raceline.client.ride;

import org.joml.Quaternionf;

/** Duck interface on {@code EntityRenderState}: the road tilt to draw this entity with. */
public interface RideRenderState {
    boolean raceline$tilted();

    Quaternionf raceline$tilt();

    float raceline$bodyYaw();

    void raceline$set(boolean tilted, float bodyYaw);
}
