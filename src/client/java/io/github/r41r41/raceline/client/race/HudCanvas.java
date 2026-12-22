package io.github.r41r41.raceline.client.race;

//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;
*///?}
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** The few drawing calls the HUD needs. The graphics class has a different name and different method names in 26.x. */
final class HudCanvas {
    //? if >=26.1 {
    private final GuiGraphicsExtractor g;

    HudCanvas(GuiGraphicsExtractor g) { this.g = g; }
    //?} else {
    /*private final GuiGraphics g;

    HudCanvas(GuiGraphics g) { this.g = g; }
    *///?}

    int width() { return g.guiWidth(); }

    int height() { return g.guiHeight(); }

    void fill(int x1, int y1, int x2, int y2, int argb) { g.fill(x1, y1, x2, y2, argb); }

    void text(Component c, int x, int y, int color) {
        //? if >=26.1 {
        g.text(Minecraft.getInstance().font, c, x, y, color, true);
        //?} else {
        /*g.drawString(Minecraft.getInstance().font, c, x, y, color, true);
        *///?}
    }

    void text(String s, int x, int y, int color) { text(Component.literal(s), x, y, color); }

    int textWidth(Component c) { return Minecraft.getInstance().font.width(c); }

    int textWidth(String s) { return Minecraft.getInstance().font.width(s); }

    /** Text with its top-left at (x, y) of the unscaled screen, scaled by k. */
    void scaledText(String s, int x, int y, float k, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(k, k);
        text(s, 0, 0, color);
        g.pose().popMatrix();
    }
}
