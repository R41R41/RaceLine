package io.github.r41r41.raceline.client.race;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.resources.Identifier;

/** Registers the HUD element. The lambda's first argument is the (version dependent) graphics object. */
final class HudHook {
    private HudHook() {}

    static void register() {
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier.fromNamespaceAndPath("raceline", "race_hud"),
                //? if >=26.1 {
                graphics -> RaceHud.render(new HudCanvas(graphics)));
        //?} else {
        /*(graphics, tickCounter) -> RaceHud.render(new HudCanvas(graphics)));
        *///?}
    }
}
