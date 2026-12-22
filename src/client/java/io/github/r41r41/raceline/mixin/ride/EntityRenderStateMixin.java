package io.github.r41r41.raceline.mixin.ride;

import io.github.r41r41.raceline.client.ride.RideRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Carries the road tilt from "extract" to "submit" on the render state. */
@Mixin(EntityRenderState.class)
public abstract class EntityRenderStateMixin implements RideRenderState {
    @Unique private final Quaternionf raceline$q = new Quaternionf();
    @Unique private boolean raceline$tilted;
    @Unique private float raceline$yaw;

    @Override public boolean raceline$tilted() { return raceline$tilted; }

    @Override public Quaternionf raceline$tilt() { return raceline$q; }

    @Override public float raceline$bodyYaw() { return raceline$yaw; }

    @Override
    public void raceline$set(boolean tilted, float bodyYaw) {
        raceline$tilted = tilted;
        raceline$yaw = bodyYaw;
    }
}
