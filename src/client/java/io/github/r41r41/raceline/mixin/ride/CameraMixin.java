package io.github.r41r41.raceline.mixin.ride;

import io.github.r41r41.raceline.client.ride.RideCamera;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * After vanilla has placed the camera, rebuild it on the road: orientation = road frame * look rotation, position = eye in the
 * road's up direction (+ a pull-back that stops before the band's surface and before blocks). Only when the camera entity
 * is on the road (or still relaxing the roll after leaving it).
 *
 * <p>The vanilla method that does the placing is {@code setup} on 1.21.11 and {@code alignWithEntity} on 26.x.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow private Entity entity;
    @Shadow private Level level;
    @Shadow private boolean detached;
    @Shadow private float eyeHeight;
    @Shadow private float eyeHeightOld;
    @Shadow @Final private Quaternionf rotation;
    @Shadow @Final private Vector3f forwards;
    @Shadow @Final private Vector3f up;
    @Shadow @Final private Vector3f left;
    @Unique private static final Vector3f raceline$FWD = new Vector3f(0, 0, -1);
    @Unique private static final Vector3f raceline$UP = new Vector3f(0, 1, 0);
    @Unique private static final Vector3f raceline$LEFT = new Vector3f(-1, 0, 0);

    @Shadow private Vec3 position;

    /** Right after a portal into another dimension the player's yaw can still be the server's (turned) world yaw: put the road-frame numbers back before the frame is drawn. */
    @Inject(method = {"setup", "alignWithEntity"}, at = @At("HEAD"))
    private void raceline$portalLook(CallbackInfo ci) {
        net.minecraft.client.player.LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) io.github.r41r41.raceline.client.ride.RideLook.afterServerLook(p);
    }

    @Unique private Level raceline$lastLevel;

    /**
     * The sky / fog colours are read from a probe that lags a tick or two behind the camera. After a portal into another dimension it would
     * show the old world's colours for the first frames: reset it to the new world at once.
     */
    @Inject(method = {"setup", "alignWithEntity"}, at = @At("TAIL"), order = 500)
    private void raceline$freshAtmosphere(CallbackInfo ci) {
        if (level == null || entity == null) return;
        Level prev = raceline$lastLevel;
        raceline$lastLevel = level;
        if (prev == null || prev == level || io.github.r41r41.raceline.portal.PortalTransit.LEGACY
                || !io.github.r41r41.raceline.portal.PortalTransit.active()) return;
        Camera self = (Camera) (Object) this;
        self.attributeProbe().reset();
        self.attributeProbe().tick(level, entity.getEyePosition());
    }

    /** The first moments after a portal into another dimension: the camera follows the road by real time, then blends back to the entity. */
    @Inject(method = {"setup", "alignWithEntity"}, at = @At("TAIL"), order = 1500)
    private void raceline$crossCam(CallbackInfo ci) {
        if (entity == null || level == null) return;
        float partial = level.tickRateManager().isEntityFrozen(entity) ? 1.0F : Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
        Vec3 adj = io.github.r41r41.raceline.client.ride.CrossCam.adjust(level, position, partial);
        if (adj != position) setPosition(adj);
    }

    @Inject(method = {"setup", "alignWithEntity"}, at = @At("TAIL"), order = 2000)
    private void raceline$devFrames(CallbackInfo ci) {
        if (!io.github.r41r41.raceline.client.ride.DevFrames.enabled() || entity == null || level == null) return;
        float partial = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
        io.github.r41r41.raceline.client.ride.DevFrames.log(entity, partial, position, forwards, up);
    }

    @Shadow protected abstract void setPosition(Vec3 position);
    @Shadow protected abstract void setRotation(float yRot, float xRot);

    @Inject(method = {"setup", "alignWithEntity"}, at = @At("TAIL"))
    private void raceline$rideCamera(CallbackInfo ci) {
        if (entity == null || level == null) return;
        Minecraft mc = Minecraft.getInstance();
        float partial = level.tickRateManager().isEntityFrozen(entity) ? 1.0F : mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        double eye = Mth.lerp(partial, eyeHeightOld, eyeHeight);
        boolean mirror = mc.options.getCameraType().isMirrored();
        RideCamera.View v = RideCamera.compute(entity, level, partial, eye, detached, mirror);
        if (v == null) return;
        // setRotation also marks cached matrices dirty on 26.x; then overwrite the quaternion and the direction vectors
        setRotation(entity.getViewYRot(partial), entity.getViewXRot(partial));
        rotation.set(v.rotation());
        rotation.transform(raceline$FWD, forwards);
        rotation.transform(raceline$UP, up);
        rotation.transform(raceline$LEFT, left);
        setPosition(v.pos());
        RideCamera.lastUpY = up.y();
        RideCamera.lastFwdY = forwards.y();
        RideCamera.frameLog(entity, partial);
    }
}
