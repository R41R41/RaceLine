package io.github.r41r41.raceline.mixin.race;

import io.github.r41r41.raceline.client.race.RaceClientState;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Another racer's rider (or walker) near the camera is drawn translucent by the vanilla way of drawing an invisible entity that
 * the viewer may see (like a team mate): body not visible, but not invisible to the player. Name tag unchanged.
 */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingNearGhostMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V", at = @At("TAIL"))
    private void raceline$ghostNear(LivingEntity entity, LivingEntityRenderState state, float partial, CallbackInfo ci) {
        if (RaceClientState.ghostNear(entity)) {
            state.isInvisible = true;
            state.isInvisibleToPlayer = false;
        }
    }
}
