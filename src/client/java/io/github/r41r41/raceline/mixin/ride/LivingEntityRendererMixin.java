package io.github.r41r41.raceline.mixin.ride;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.r41r41.raceline.client.ride.RideRender;
import io.github.r41r41.raceline.client.ride.RideRenderState;
import io.github.r41r41.raceline.ride.RideRuntime;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
//? if >=26.1 {
import net.minecraft.client.renderer.state.level.CameraRenderState;
//?} else {
/*import net.minecraft.client.renderer.state.CameraRenderState;
*///?}
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws players and mounts tilted with the road: the whole body is multiplied by (vehicle orientation * Ry(bodyYaw)) before
 * vanilla applies its own Ry(180 - bodyYaw), so the net rotation is exactly the vehicle orientation whatever the yaw numbers
 * are. Heading and head yaw are replaced by road-relative values so heads do not spin on observers' screens.
 */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin {
    //? if >=26.1 {
    private static final String SUBMIT = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V";
    //?} else {
    /*private static final String SUBMIT = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V";
    *///?}

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V", at = @At("TAIL"))
    private void raceline$extract(LivingEntity entity, LivingEntityRenderState state, float partial, CallbackInfo ci) {
        RideRenderState rs = (RideRenderState) state;
        Quaternionf q = RideRender.vehicleQuat(entity, partial);
        if (q == null) {
            rs.raceline$set(false, 0);
            return;
        }
        float body = (float) RideRender.headingDeg(entity, partial);
        float head = Mth.rotLerp(partial, entity.yHeadRotO, entity.yHeadRot);
        if (io.github.r41r41.raceline.portal.PortalCompat.poseRotation(entity) != null) {
            // posed behind a portal: the portal mod turned the look as if it were a world yaw, but on the road it is a number relative to the road
            boolean own = entity instanceof net.minecraft.client.player.LocalPlayer && io.github.r41r41.raceline.client.ride.RideLook.local();
            head = own ? io.github.r41r41.raceline.client.ride.RideLook.roadYaw() : body;
            if (own) state.xRot = io.github.r41r41.raceline.client.ride.RideLook.roadPitch();
        }
        state.bodyRot = body;
        state.yRot = Mth.wrapDegrees(head - body);
        rs.raceline$tilt().set(q);
        rs.raceline$set(true, body);
    }

    @Inject(method = SUBMIT, at = @At("HEAD"))
    private void raceline$tilt(LivingEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        RideRenderState rs = (RideRenderState) state;
        if (!rs.raceline$tilted()) return;
        poseStack.pushPose();
        RideRender.rotate(poseStack, new Quaternionf(rs.raceline$tilt()).rotateY(rs.raceline$bodyYaw() * (float) (Math.PI / 180.0)));
    }

    /** The inner pose is popped just before the name tag is queued; pop ours there so the tag is not tilted. */
    @Inject(method = SUBMIT,
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V", shift = At.Shift.AFTER))
    private void raceline$untilt(LivingEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        if (((RideRenderState) state).raceline$tilted()) poseStack.popPose();
    }
}
