package io.github.r41r41.raceline.mixin.ride;

import io.github.r41r41.raceline.ride.RideRuntime;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Bodies on the road are drawn tilted, but their hit boxes are not; do not frustum-cull them by the (wrong) box. */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    @Inject(method = "affectedByCulling", at = @At("HEAD"), cancellable = true)
    private void raceline$noCullOnRoad(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (RideRuntime.carrier(entity) != null) cir.setReturnValue(false);
    }

    /**
     * Right after a portal into another dimension the camera is moved along the road by real time (see CrossCam). The player's own vehicle and
     * the player are drawn moved by the same amount, so the boat stays where it belongs on screen. The real position of the entities is not changed.
     */
    @Inject(method = "createRenderState(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;", at = @At("RETURN"))
    private void raceline$followCamera(Entity entity, float partial, CallbackInfoReturnable<net.minecraft.client.renderer.entity.state.EntityRenderState> cir) {
        net.minecraft.client.player.LocalPlayer p = net.minecraft.client.Minecraft.getInstance().player;
        if (p == null || entity != p && entity != p.getVehicle()) return;
        // posed behind a portal by the portal mod: already where it belongs in that picture
        if (io.github.r41r41.raceline.portal.PortalCompat.poseRotation(entity) != null) return;
        net.minecraft.client.renderer.entity.state.EntityRenderState st = cir.getReturnValue();
        st.lightCoords = io.github.r41r41.raceline.client.ride.CrossCam.light(entity != p, st.lightCoords);
        net.minecraft.world.phys.Vec3 off = io.github.r41r41.raceline.client.ride.CrossCam.offset();
        if (off.lengthSqr() == 0) return;
        if (entity == p.getVehicle()) {
            net.minecraft.world.phys.Vec3 n = io.github.r41r41.raceline.client.ride.CrossCam.boat(new net.minecraft.world.phys.Vec3(st.x, st.y, st.z));
            st.x = n.x;
            st.y = n.y;
            st.z = n.z;
        } else {
            st.x += off.x;
            st.y += off.y;
            st.z += off.z;
        }
    }
}
