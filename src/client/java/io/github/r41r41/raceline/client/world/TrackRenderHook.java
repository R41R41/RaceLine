package io.github.r41r41.raceline.client.world;

//? if >=26.1 {
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
//?} else {
/*import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
*///?}

/**
 * 描画の合流点。Fabric の描画イベントの名前が版で違う（26.x は LevelRenderEvents、1.21.11 は WorldRenderEvents）ので、ここだけ書き分ける。
 * どちらも「エンティティ等の submit を集める時」に、{@link TrackRenderer#collect} を呼ぶ。
 */
final class TrackRenderHook {
    private TrackRenderHook() {}

    static void register() {
        //? if >=26.1 {
        LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            var cam = ctx.levelState().cameraRenderState;
            TrackRenderer.collect(ctx.submitNodeCollector(), ctx.poseStack(), cam.pos, cam.orientation);
        });
        //?} else {
        /*WorldRenderEvents.BEFORE_ENTITIES.register(ctx -> {
            var cam = ctx.worldState().cameraRenderState;
            TrackRenderer.collect(ctx.commandQueue(), ctx.matrices(), cam.pos, cam.orientation);
        });
        *///?}
    }
}
