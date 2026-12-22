package io.github.r41r41.raceline.mixin.ride;

import io.github.r41r41.raceline.client.ride.DevFrames;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Dev only (-Draceline.frameShots): lets {@link DevFrames} take the picture of the frame drawn just before, at the start of each loop. */
@Mixin(Minecraft.class)
public abstract class MinecraftDevMixin {
    @Inject(method = "runTick", at = @At("HEAD"), require = 0)
    private void raceline$frameShot(boolean tick, CallbackInfo ci) {
        DevFrames.captureQueued();
    }
}
