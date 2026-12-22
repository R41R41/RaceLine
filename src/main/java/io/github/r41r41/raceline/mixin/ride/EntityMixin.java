package io.github.r41r41.raceline.mixin.ride;

import io.github.r41r41.raceline.core.math.Quat;
import io.github.r41r41.raceline.ride.RideHolder;
import io.github.r41r41.raceline.ride.RideMath;
import io.github.r41r41.raceline.ride.RideSession;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Holds the ride session on every entity, and seats riders using the vehicle's full (tilted) orientation. */
@Mixin(Entity.class)
public abstract class EntityMixin implements RideHolder {
    @Unique private RideSession raceline$ride;

    @Shadow public abstract Vec3 position();
    @Shadow public abstract Vec3 getPassengerRidingPosition(Entity passenger);
    @Shadow public abstract float getYRot();

    @Override
    public RideSession raceline$getRide() { return raceline$ride; }

    @Override
    public void raceline$setRide(RideSession session) { raceline$ride = session; }

    /**
     * Vanilla seats a rider at {@code position + attachment rotated by yaw}. On a road the vehicle can be tilted or upside
     * down, so rotate the un-yawed attachment by the vehicle's whole orientation instead.
     */
    @Inject(method = "positionRider(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity$MoveFunction;)V",
            at = @At("HEAD"), cancellable = true)
    private void raceline$positionRider(Entity passenger, Entity.MoveFunction fn, CallbackInfo ci) {
        RideSession s = raceline$ride;
        if (s == null || s.state == null) return;
        Quat q = s.curVeh;
        Quat turn = io.github.r41r41.raceline.portal.PortalCompat.poseRotation((Entity) (Object) this); // drawn behind a portal: the road's frame is that of the entrance
        if (turn != null) q = turn.mul(q);
        Vec3 pos = position();
        // Un-yaw: vanilla rotated the local attachment by -yaw about Y.
        Vec3 a = getPassengerRidingPosition(passenger).subtract(pos).yRot(getYRot() * (float) RideMath.DEG);
        // the rider's own seat point (0.6 up for a player), not the vehicle's: with the vehicle's (0) the rider floats
        Vec3 v = passenger.getVehicleAttachmentPoint((Entity) (Object) this);
        Vec3 a2 = RideMath.mc(q.rotate(RideMath.core(a)));
        Vec3 v2 = RideMath.mc(q.rotate(RideMath.core(v.yRot(passenger.getYRot() * (float) RideMath.DEG))));
        fn.accept(passenger, pos.x + a2.x - v2.x, pos.y + a2.y - v2.y, pos.z + a2.z - v2.z);
        ci.cancel();
    }
}
