package io.github.r41r41.raceline.mixin.race;

import io.github.r41r41.raceline.client.race.RaceClientState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Riders do not collide, so another racer can be right at (or around) the camera and fill the screen. Another racer of my race
 * (vehicle and rider) is not drawn while it is nearer than a short distance. Entity.shouldRender(x, y, z) is the same on 1.21.11 and
 * 26.x and is where the renderer asks "draw this one from this camera position?".
 */
@Mixin(Entity.class)
public abstract class EntityNearCameraMixin {
    @Inject(method = "shouldRender(DDD)Z", at = @At("HEAD"), cancellable = true)
    private void raceline$notWhenTooNear(double camX, double camY, double camZ, CallbackInfoReturnable<Boolean> cir) {
        if (RaceClientState.hideNearRacer((Entity) (Object) this, camX, camY, camZ)) cir.setReturnValue(false);
    }
}
