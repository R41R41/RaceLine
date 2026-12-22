package io.github.r41r41.raceline.client.race;

//? if >=26.1 {
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
//?} else {
/*import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
*///?}

/** The render event names differ by version (same split as the world layer's track renderer). */
final class RaceRenderHook {
    private RaceRenderHook() {}

    static void register() {
        //? if >=26.1 {
        LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            var cam = ctx.levelState().cameraRenderState;
            RaceWorldRender.collect(ctx.submitNodeCollector(), ctx.poseStack(), cam.pos, cam.orientation);
        });
        //?} else {
        /*WorldRenderEvents.BEFORE_ENTITIES.register(ctx -> {
            var cam = ctx.worldState().cameraRenderState;
            RaceWorldRender.collect(ctx.commandQueue(), ctx.matrices(), cam.pos, cam.orientation);
        });
        *///?}
    }
}
