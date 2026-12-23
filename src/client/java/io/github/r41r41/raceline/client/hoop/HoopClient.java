package io.github.r41r41.raceline.client.hoop;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.r41r41.raceline.client.race.HudCanvas;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.hoop.HoopPayloads;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
//? if >=26.1 {
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
//?} else {
/*import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
*///?}
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionResult;
import org.joml.Vector3fc;

/** Client entry point of the hoops. Called once from RaceLineClient. */
public final class HoopClient {
    private HoopClient() {}

    /** The camera: where it is and its axes. */
    record View(Vec3 pos, Vec3 forward, Vec3 up, Vec3 right) {}

    static View view(Minecraft mc) {
        //? if >=26.1 {
        Camera c = mc.gameRenderer.mainCamera();
        //?} else {
        /*Camera c = mc.gameRenderer.getMainCamera();
        *///?}
        return new View(new Vec3(c.position().x, c.position().y, c.position().z), vec(c.forwardVector()), vec(c.upVector()), vec(c.leftVector()).neg());
    }

    private static Vec3 vec(Vector3fc v) { return new Vec3(v.x(), v.y(), v.z()); }

    static void sound(SoundEvent e, float pitch, float volume) {
        //? if >=26.1 {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(e), pitch, volume));
        //?} else {
        /*Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(e, pitch, volume));
        *///?}
    }

    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(HoopPayloads.CourseS2C.TYPE, (m, ctx) -> HoopClientState.onCourse(m));
        ClientPlayNetworking.registerGlobalReceiver(HoopPayloads.RemoveS2C.TYPE, (m, ctx) -> HoopClientState.onRemove(m.id()));
        ClientPlayNetworking.registerGlobalReceiver(HoopPayloads.HudS2C.TYPE, (m, ctx) -> HoopClientState.onHud(m));
        ClientPlayNetworking.registerGlobalReceiver(HoopPayloads.PassS2C.TYPE, (m, ctx) -> HoopClientState.onPass(m));
        ClientPlayNetworking.registerGlobalReceiver(HoopPayloads.FlashS2C.TYPE, (m, ctx) -> HoopClientState.onFlash(m));
        ClientPlayNetworking.registerGlobalReceiver(HoopPayloads.ResultS2C.TYPE, (m, ctx) -> HoopClientState.onResult(m));
        ClientPlayNetworking.registerGlobalReceiver(HoopPayloads.AckS2C.TYPE, (m, ctx) -> HoopClientState.toast(m.key(), m.arg()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            HoopClientState.clear();
            HoopEditor.reset();
        }));
        ClientTickEvents.START_CLIENT_TICK.register(HoopEditor::tick);
        ClientTickEvents.END_CLIENT_TICK.register(HoopClientState::tick);

        // while the wand is held, using and breaking is off (the clicks were already taken at the start of the tick)
        AttackBlockCallback.EVENT.register((player, level, hand, pos, dir) ->
                level.isClientSide() && HoopEditor.holding(Minecraft.getInstance()) ? InteractionResult.FAIL : InteractionResult.PASS);
        UseBlockCallback.EVENT.register((player, level, hand, hit) ->
                level.isClientSide() && HoopEditor.holding(Minecraft.getInstance()) ? InteractionResult.FAIL : InteractionResult.PASS);
        UseItemCallback.EVENT.register((player, level, hand) ->
                level.isClientSide() && HoopEditor.holding(Minecraft.getInstance()) ? InteractionResult.FAIL : InteractionResult.PASS);

        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier.fromNamespaceAndPath("raceline", "hoop_hud"),
                //? if >=26.1 {
                graphics -> HoopHud.render(new HudCanvas(graphics)));
        //?} else {
        /*(graphics, tickCounter) -> HoopHud.render(new HudCanvas(graphics)));
        *///?}
        //? if >=26.1 {
        LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            var cam = ctx.levelState().cameraRenderState;
            HoopRender.collect(ctx.submitNodeCollector(), ctx.poseStack(), cam.pos, cam.orientation);
        });
        //?} else {
        /*WorldRenderEvents.BEFORE_ENTITIES.register(ctx -> {
            var cam = ctx.worldState().cameraRenderState;
            HoopRender.collect(ctx.commandQueue(), ctx.matrices(), cam.pos, cam.orientation);
        });
        *///?}
    }
}
