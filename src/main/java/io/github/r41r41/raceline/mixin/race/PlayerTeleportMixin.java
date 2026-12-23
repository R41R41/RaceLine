package io.github.r41r41.raceline.mixin.race;

import io.github.r41r41.raceline.hoop.Hoops;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

/** A teleport (/tp, an ender pearl, a correction) does not go through the hoops on the way. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class PlayerTeleportMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "teleport(Lnet/minecraft/world/entity/PositionMoveRotation;Ljava/util/Set;)V", at = @At("HEAD"))
    private void raceline$jumped(PositionMoveRotation to, Set<Relative> relatives, CallbackInfo ci) {
        Hoops.jumped(this.player);
    }
}
