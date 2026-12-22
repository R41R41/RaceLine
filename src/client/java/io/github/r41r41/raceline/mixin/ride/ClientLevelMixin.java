package io.github.r41r41.raceline.mixin.ride;

import io.github.r41r41.raceline.client.ride.CrossCam;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/** For the first frames after a portal into another dimension (the new world has no boat for the player yet) the old boat is drawn in its place. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Inject(method = "entitiesForRendering", at = @At("RETURN"), cancellable = true)
    private void raceline$ghostBoat(CallbackInfoReturnable<Iterable<Entity>> cir) {
        net.minecraft.client.player.LocalPlayer p = net.minecraft.client.Minecraft.getInstance().player;
        if (p != null && io.github.r41r41.raceline.portal.PortalCompat.poseRotation(p) != null) return; // the portal mod draws the old boat itself
        Entity g = CrossCam.ghost();
        if (g == null) return;
        List<Entity> l = new ArrayList<>();
        for (Entity e : cir.getReturnValue()) l.add(e);
        l.add(g);
        cir.setReturnValue(l);
    }
}
