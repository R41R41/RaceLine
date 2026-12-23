package io.github.r41r41.raceline.client.editor;

//? if >=26.1 {
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
//?} else {
/*import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
*///?}
import io.github.r41r41.raceline.editor.EditorNet;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionResult;

/**
 * Client entry point of the editor layer. Called once from RaceLineClient.
 *
 * <p>Holding the course wand turns the editor on: points and handles are drawn in the world, a guide is drawn on the
 * screen's edge, and left / right clicks and the mouse wheel go to the editor instead of the game.
 */
public final class EditorClient {
    private EditorClient() {}

    /** 杖を持っていてエディタが働いているか。 */
    public static boolean active() { return EditorInput.wasActive; }

    /** ホイール（Mixin から）。エディタが受け取ったら true。 */
    public static boolean onScroll(double dy) {
        return EditorInput.onScroll(Minecraft.getInstance(), dy);
    }

    public static void init() {
        EditorKeys.init();
        ClientTickEvents.START_CLIENT_TICK.register(EditorInput::tick);
        ClientTickEvents.END_CLIENT_TICK.register(EditorDev::tick);

        // 杖を持っている間、バニラの使う・壊すを止める（クリックの処理は tick の先頭で横取り済み。念のための栓）
        AttackBlockCallback.EVENT.register((player, level, hand, pos, dir) ->
                level.isClientSide() && EditorInput.holdingWand(Minecraft.getInstance()) ? InteractionResult.FAIL : InteractionResult.PASS);
        UseBlockCallback.EVENT.register((player, level, hand, hit) ->
                level.isClientSide() && EditorInput.holdingWand(Minecraft.getInstance()) ? InteractionResult.FAIL : InteractionResult.PASS);
        UseItemCallback.EVENT.register((player, level, hand) ->
                level.isClientSide() && EditorInput.holdingWand(Minecraft.getInstance()) ? InteractionResult.FAIL : InteractionResult.PASS);

        ClientPlayNetworking.registerGlobalReceiver(EditorNet.AckS2C.TYPE, (payload, ctx) -> onAck(payload));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            EditorState.I.releaseDraftVisuals();
            EditorState.I.draft = null;
            EditorState.I.forget();
            EditorState.I.history.clear();
            EditorState.I.trial = false;
            EditorState.I.recording = false;
            EditorState.I.validation = null;
            EditorInput.wasActive = false;
        }));

        EditorHud.register();
        registerRender();
        EditorDev.init();
    }

    private static void onAck(EditorNet.AckS2C a) {
        EditorState s = EditorState.I;
        switch (a.kind()) {
            case EditorNet.AckS2C.DENIED -> {
                s.noPermission = true;
                s.toast(a.key());
            }
            case EditorNet.AckS2C.SAVED -> {
                s.noPermission = false;
                s.lastSavedOk = true;
                s.onSaved(a.arg());
                s.toast(a.key(), a.arg());
            }
            case EditorNet.AckS2C.NAME_TAKEN -> {
                s.onNameTaken(a.arg());
                s.toast(a.key(), a.arg());
            }
            case EditorNet.AckS2C.TRIAL_OFF -> {
                s.trial = false;
                s.toast(a.key());
            }
            case EditorNet.AckS2C.TRIAL_ON -> s.toast(a.key(), a.arg());
            default -> s.toast(a.key(), a.arg());
        }
    }

    private static void registerRender() {
        //? if >=26.1 {
        LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            var cam = ctx.levelState().cameraRenderState;
            EditorView.collect(ctx.submitNodeCollector(), ctx.poseStack(), cam.pos, cam.orientation);
        });
        //?} else {
        /*WorldRenderEvents.BEFORE_ENTITIES.register(ctx -> {
            var cam = ctx.worldState().cameraRenderState;
            EditorView.collect(ctx.commandQueue(), ctx.matrices(), cam.pos, cam.orientation);
        });
        *///?}
    }
}
