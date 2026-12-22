package io.github.r41r41.raceline.mixin.ride;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.r41r41.raceline.ride.RideRuntime;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Relaxes the server's movement checks for players who are being carried by the road (their client decides the motion):
 * "moved too quickly", "moved wrongly" (block collision on a path through terrain) and "floating". The checks stay on for
 * everyone else. The relaxation holds only while the server has a fresh ride report for the player or what they ride.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    @Shadow public ServerPlayer player;

    private boolean raceline$relaxed() {
        return RideRuntime.serverRelaxed(this.player);
    }

    /** Player on foot: skip the speed check. */
    @WrapOperation(method = RideMixinTargets.PLAYER_MOVE,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
                    target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;shouldCheckPlayerMovement(Z)Z"))
    private boolean raceline$noSpeedCheck(ServerGamePacketListenerImpl self, boolean fallFlying, Operation<Boolean> original) {
        return !raceline$relaxed() && original.call(self, fallFlying);
    }

    /** Vehicle: the speed check is skipped for the "singleplayer owner". */
    @WrapOperation(method = RideMixinTargets.VEHICLE_MOVE,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
                    target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;isSingleplayerOwner()Z"))
    private boolean raceline$noVehicleSpeedCheck(ServerGamePacketListenerImpl self, Operation<Boolean> original) {
        return raceline$relaxed() || original.call(self);
    }

    /** Player on foot: take the reported position without sliding along blocks. */
    @WrapOperation(method = RideMixinTargets.PLAYER_MOVE,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"))
    private void raceline$playerMove(ServerPlayer p, MoverType type, Vec3 delta, Operation<Void> original) {
        if (raceline$relaxed()) p.setPos(p.getX() + delta.x, p.getY() + delta.y, p.getZ() + delta.z);
        else original.call(p, type, delta);
    }

    /** Vehicle: same. */
    @WrapOperation(method = RideMixinTargets.VEHICLE_MOVE,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Entity;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"))
    private void raceline$vehicleMove(Entity vehicle, MoverType type, Vec3 delta, Operation<Void> original) {
        if (raceline$relaxed()) vehicle.setPos(vehicle.getX() + delta.x, vehicle.getY() + delta.y, vehicle.getZ() + delta.z);
        else original.call(vehicle, type, delta);
    }

    /** Never bounce the player or vehicle back for newly colliding with blocks while on the road. */
    @WrapOperation(method = {RideMixinTargets.PLAYER_MOVE, RideMixinTargets.VEHICLE_MOVE},
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
                    target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;isEntityCollidingWithAnythingNew(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;DDD)Z"))
    private boolean raceline$noNewCollisionBounce(ServerGamePacketListenerImpl self, LevelReader level, Entity e, AABB box,
                                                  double x, double y, double z, Operation<Boolean> original) {
        return !raceline$relaxed() && original.call(self, level, e, box, x, y, z);
    }

    /** No "floating too long" kick (the road is not made of blocks). */
    @WrapOperation(method = {RideMixinTargets.PLAYER_MOVE, RideMixinTargets.VEHICLE_MOVE},
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
                    target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;noBlocksAround(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean raceline$noFloatingFlag(ServerGamePacketListenerImpl self, Entity e, Operation<Boolean> original) {
        return !raceline$relaxed() && original.call(self, e);
    }
}
