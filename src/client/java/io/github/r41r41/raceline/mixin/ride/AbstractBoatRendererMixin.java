package io.github.r41r41.raceline.mixin.ride;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.r41r41.raceline.client.ride.RideRender;
import io.github.r41r41.raceline.client.ride.RideRenderState;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.AbstractBoatRenderer;
import net.minecraft.client.renderer.entity.state.BoatRenderState;
//? if >=26.1 {
import net.minecraft.client.renderer.state.level.CameraRenderState;
//?} else {
/*import net.minecraft.client.renderer.state.CameraRenderState;
*///?}
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Boats on the road are drawn with the road orientation (loops, walls, banks). See {@link LivingEntityRendererMixin}. */
@Mixin(AbstractBoatRenderer.class)
public abstract class AbstractBoatRendererMixin {
    //? if >=26.1 {
    private static final String SUBMIT = "submit(Lnet/minecraft/client/renderer/entity/state/BoatRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V";
    //?} else {
    /*private static final String SUBMIT = "submit(Lnet/minecraft/client/renderer/entity/state/BoatRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V";
    *///?}

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/vehicle/boat/AbstractBoat;Lnet/minecraft/client/renderer/entity/state/BoatRenderState;F)V", at = @At("TAIL"))
    private void raceline$extract(AbstractBoat boat, BoatRenderState state, float partial, CallbackInfo ci) {
        RideRenderState rs = (RideRenderState) state;
        Quaternionf q = RideRender.vehicleQuat(boat, partial);
        if (q == null) {
            rs.raceline$set(false, 0);
            return;
        }
        float yaw = (float) RideRender.headingDeg(boat, partial);
        state.yRot = yaw;
        rs.raceline$tilt().set(q);
        rs.raceline$set(true, yaw);
    }

    @Inject(method = SUBMIT, at = @At("HEAD"))
    private void raceline$tilt(BoatRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        RideRenderState rs = (RideRenderState) state;
        if (!rs.raceline$tilted()) return;
        poseStack.pushPose();
        RideRender.rotate(poseStack, new Quaternionf(rs.raceline$tilt()).rotateY(rs.raceline$bodyYaw() * (float) (Math.PI / 180.0)));
    }

    @Inject(method = SUBMIT,
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V", shift = At.Shift.AFTER))
    private void raceline$untilt(BoatRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        if (((RideRenderState) state).raceline$tilted()) poseStack.popPose();
    }
}
