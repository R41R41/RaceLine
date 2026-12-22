package io.github.r41r41.raceline.client.editor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** 画面（GUI）まわりの、版で場所が違う所。26.x は Minecraft.gui に移った。 */
final class Ui {
    private Ui() {}

    static Screen screen(Minecraft mc) {
        //? if >=26.1 {
        return mc.gui.screen();
        //?} else {
        /*return mc.screen;
        *///?}
    }

    static void setScreen(Minecraft mc, Screen s) {
        //? if >=26.1 {
        mc.gui.setScreen(s);
        //?} else {
        /*mc.setScreen(s);
        *///?}
    }
}
