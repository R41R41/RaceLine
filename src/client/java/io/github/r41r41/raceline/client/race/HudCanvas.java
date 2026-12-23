package io.github.r41r41.raceline.client.race;

//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;
*///?}
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/** The few drawing calls the HUD needs. The graphics class has a different name and different method names in 26.x. */
public final class HudCanvas {
    //? if >=26.1 {
    private final GuiGraphicsExtractor g;

    public HudCanvas(GuiGraphicsExtractor g) { this.g = g; }
    //?} else {
    /*private final GuiGraphics g;

    public HudCanvas(GuiGraphics g) { this.g = g; }
    *///?}

    public int width() { return g.guiWidth(); }

    public int height() { return g.guiHeight(); }

    public void fill(int x1, int y1, int x2, int y2, int argb) { g.fill(x1, y1, x2, y2, argb); }

    public void text(Component c, int x, int y, int color) {
        //? if >=26.1 {
        g.text(Minecraft.getInstance().font, c, x, y, color, true);
        //?} else {
        /*g.drawString(Minecraft.getInstance().font, c, x, y, color, true);
        *///?}
    }

    public void text(FormattedCharSequence s, int x, int y, int color) {
        //? if >=26.1 {
        g.text(Minecraft.getInstance().font, s, x, y, color, true);
        //?} else {
        /*g.drawString(Minecraft.getInstance().font, s, x, y, color, true);
        *///?}
    }

    /** The text in lines that are not wider than this. */
    public List<FormattedCharSequence> wrap(Component c, int width) { return Minecraft.getInstance().font.split(c, width); }

    public int textWidth(FormattedCharSequence s) { return Minecraft.getInstance().font.width(s); }

    public void text(String s, int x, int y, int color) { text(Component.literal(s), x, y, color); }

    public int textWidth(Component c) { return Minecraft.getInstance().font.width(c); }

    public int textWidth(String s) { return Minecraft.getInstance().font.width(s); }

    /** Text with its top-left at (x, y) of the unscaled screen, scaled by k. */
    public void scaledText(String s, int x, int y, float k, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(k, k);
        text(s, 0, 0, color);
        g.pose().popMatrix();
    }

    /** Text with its centre at (cx, cy), scaled by k. */
    public void centredText(String s, float cx, float cy, float k, int color) {
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        g.pose().scale(k, k);
        g.pose().translate(-textWidth(s) / 2f, -4);
        text(s, 0, 0, color);
        g.pose().popMatrix();
    }

    private void plain(Component s, int x, int y, int color) {
        //? if >=26.1 {
        g.text(Minecraft.getInstance().font, s, x, y, color, false);
        //?} else {
        /*g.drawString(Minecraft.getInstance().font, s, x, y, color, false);
        *///?}
    }

    /** Large text with its top-left at (x, y), without a shadow: scaled up, the shadow would fill the gaps of the digits. */
    public void plainText(String s, float x, float y, float k, int color) { plainText(Component.literal(s), x, y, k, color); }

    public void plainText(Component s, float x, float y, float k, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(k, k);
        plain(s, 0, 0, color);
        g.pose().popMatrix();
    }

    /**
     * Large text with its centre at (cx, cy) that stands on the world: digits and Latin letters with a thin dark line around them. The strokes of
     * Japanese letters are half as wide, and such a line would fill the gaps between them, so these stand on a dark plate.
     */
    public void outlinedText(String s, float cx, float cy, float k, int color) {
        float w = textWidth(s) * k, x = cx - w / 2, y = cy - 4 * k;
        double a = (color >>> 24) / 255.0;
        if (s.chars().anyMatch(ch -> ch >= 0x2E80)) {
            int pad = Math.round(1 + 1.6f * k);
            fill(Math.round(x) - pad - 1, Math.round(y - 1.2f * k), Math.round(x + w) + pad, Math.round(y + 9.2f * k), (int) (0xC4 * a) << 24 | 0x0A1626);
        } else {
            edge(Component.literal(s), x, y, k, a);
        }
        plainText(s, x, y, k, color);
    }

    private void edge(Component s, float x, float y, float k, double a) {
        // eight layers lie on each other: they have to fade sooner than the text, or it would turn dark
        int edge = (int) (255 * 0.85 * a * a * a) << 24 | 0x0A1626;
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) if (dx != 0 || dy != 0) plainText(s, x + dx, y + dy, k, edge);
    }

    /** Letters for the few large words, drawn as thick as the digits. The usual Japanese ones are half as thick. */
    public static Component title(Component c) { return c.copy().withStyle(s -> s.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("raceline", "title")))); }

    /** Large words in the letters of {@link #title}, with their centre at (cx, cy) and a thin dark line around them. */
    public void titleText(Component c, float cx, float cy, float k, int color) {
        Component t = title(c);
        float x = cx - (textWidth(t) - 1) * k / 2, y = cy - 4 * k;
        edge(t, x, y, k, (color >>> 24) / 255.0);
        plainText(t, x, y, k, color);
    }

    /** The name of a key or a mouse button in a small frame. Returns how wide it is. */
    public int keycap(String s, int x, int y) {
        int w = textWidth(s) + 7;
        fill(x, y - 2, x + w, y + 10, 0xFFD5DEE6);
        fill(x + 1, y - 1, x + w - 1, y + 9, 0xFF25303B);
        plain(Component.literal(s), x + 4, y, 0xFFFFFFFF);
        return w;
    }

    /** The arrow of a compass with a dark edge, long and with a notch behind, so that its tip is clear. It points up when the angle is 0, clockwise. */
    public void arrow(float cx, float cy, float angle, int size, int color) {
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        g.pose().rotate(angle);
        g.pose().scale(0.5f, 0.5f); // finer steps
        int len = size * 7 / 2, top = -len * 3 / 5;
        for (int pass = 0; pass < 2; pass++) {
            double edge = pass == 0 ? 3 : 0;
            int c = pass == 0 ? 0xFF000000 & color | 0x0A1626 : color;
            for (int i = (int) (-1.4 * edge); i < len + edge; i++) {
                int half = (int) Math.round(0.38 * i + 1.07 * edge), gap = (int) Math.round(1.2 * (i - 0.76 * len) - 1.56 * edge);
                if (half < 1) half = 1;
                if (gap <= 0) g.fill(-half, top + i, half, top + i + 1, c);
                else if (gap < half) {
                    g.fill(-half, top + i, -gap, top + i + 1, c);
                    g.fill(gap, top + i, half, top + i + 1, c);
                }
            }
        }
        g.pose().popMatrix();
    }
}
