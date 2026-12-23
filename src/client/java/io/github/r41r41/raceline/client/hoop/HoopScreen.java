package io.github.r41r41.raceline.client.hoop;

import io.github.r41r41.raceline.client.editor.PaletteScreen;
import io.github.r41r41.raceline.hoop.logic.Hoop;
import io.github.r41r41.raceline.hoop.logic.HoopCourse;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;
*///?}
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;

/** The settings of the hoop wand: which course, how it is played, how large and what worth the hoops are. The game goes on behind it. */
final class HoopScreen extends Screen {
    private EditBox name;
    private boolean sure;
    private int px, py, pw, ph;

    /** Where the panel is, for the labels in the world. */
    int[] covers() { return new int[]{px - 9, py - 9, px + pw + 9, py + ph + 9}; }
    /** The colours of the points, under their buttons: x0, x1, y, points. Or the edge around a button: x0, x1, y, colour (always below 0). */
    private final List<int[]> stripes = new ArrayList<>();

    /** On the side away from the selected hoop, so that it stays in view while it changes. */
    private final boolean atRight;

    HoopScreen() {
        super(Component.translatable("raceline.hoop.screen.title"));
        HoopCourse c = HoopEditor.current();
        HoopClient.View v = HoopClient.view(net.minecraft.client.Minecraft.getInstance());
        atRight = c != null && HoopEditor.sel >= 0 && HoopEditor.sel < c.size() && c.hoops().get(HoopEditor.sel).pos().sub(v.pos()).dot(v.right()) < 0;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    //? if >=26.1 {
    @Override
    public void extractBackground(GuiGraphicsExtractor g) {
        panel(g);
    }
    //?} else {
    /*@Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        panel(g);
    }
    *///?}

    /** A dark ground, so that the hoops and clouds behind do not disturb. */
    //? if >=26.1 {
    private void panel(GuiGraphicsExtractor g) {
    //?} else {
    /*private void panel(GuiGraphics g) {
    *///?}
        g.fill(px - 9, py - 9, px + pw + 9, py + ph + 9, 0xFF3A4A5A);
        g.fill(px - 8, py - 8, px + pw + 8, py + ph + 8, 0xE6101A24);
        for (int[] s : stripes) {
            if (s[3] < 0) {
                g.fill(s[0] - 1, s[2] - 1, s[1] + 1, s[2] + 21, s[3]);
                continue;
            }
            int n = s[3] > 50 ? 16 : 1; // the ones that are worth the most have all colours
            for (int i = 0; i < n; i++) g.fill(s[0] + (s[1] - s[0]) * i / n, s[2], s[0] + (s[1] - s[0]) * (i + 1) / n, s[2] + 3, 0xFF000000 | (n > 1 ? HoopRender.rainbow(Math.PI * i / n) : HoopRender.pointColor(s[3])));
        }
    }

    private static MutableComponent t(String key, Object... a) { return Component.translatable(key, a); }

    private Button button(Component label, int x, int y, int w, Runnable r) {
        return addRenderableWidget(Button.builder(label, b -> r.run()).bounds(x, y, w, 20).build());
    }

    private void change(java.util.function.UnaryOperator<HoopCourse> f) {
        HoopCourse c = HoopEditor.current();
        if (c == null) HoopEditor.change(null, f.apply(HoopCourse.empty(HoopEditor.course)), null);
        else HoopEditor.change(c, f.apply(c), null);
        rebuildWidgets();
    }

    private void step(int dir) {
        List<String> ids = new ArrayList<>(HoopClientState.COURSES.keySet());
        if (ids.isEmpty()) return;
        int i = ids.indexOf(HoopEditor.course);
        HoopEditor.pick(ids.get(i < 0 ? 0 : Math.floorMod(i + dir, ids.size())), -1);
        rebuildWidgets();
    }

    @Override
    protected void init() {
        HoopCourse c = HoopEditor.current();
        boolean beside = width >= 480;
        int w = Math.min(beside ? 230 : 300, width - 16), left = !beside ? width / 2 - w / 2 : atRight ? width - 14 - w : 14, half = w / 2 - 1, right = left + half + 2;
        boolean scoring = c != null && c.mode() == HoopCourse.Mode.SCORE, ordered = c != null && c.ordered();
        ph = scoring ? 201 : 153;
        stripes.clear();
        int y = Math.max(10, (height - ph) / 2);
        px = left;
        py = y;
        pw = w;
        // the course
        List<String> ids = new ArrayList<>(HoopClientState.COURSES.keySet());
        int at = ids.indexOf(HoopEditor.course);
        addRenderableWidget(new StringWidget(left, y, w, 10, (at < 0 ? t("raceline.hoop.screen.course_new") : t("raceline.hoop.screen.course", at + 1, ids.size())).withStyle(s -> s.withColor(0xFFD54F)), font));
        y += 13;
        button(Component.literal("\u25C0"), left, y, 20, () -> step(-1)).active = ids.size() > (at < 0 ? 0 : 1);
        button(Component.literal("\u25B6"), left + 21, y, 20, () -> step(1)).active = ids.size() > (at < 0 ? 0 : 1);
        name = new EditBox(font, left + 45, y, w - 45 - 74, 20, t("raceline.hoop.screen.name"));
        name.setMaxLength(48);
        name.setValue(HoopEditor.course);
        addRenderableWidget(name);
        button(t("raceline.hoop.screen.rename"), left + w - 72, y, 72, this::rename);
        y += 26;
        // the rules
        button(t(scoring ? "raceline.hoop.screen.mode_score" : "raceline.hoop.screen.mode_time"), left, y, half,
                () -> change(x -> x.withMode(x.mode() == HoopCourse.Mode.TIME ? HoopCourse.Mode.SCORE : HoopCourse.Mode.TIME)));
        button(t(ordered ? "raceline.hoop.screen.ordered" : "raceline.hoop.screen.any_order"), right, y, half, () -> change(x -> x.withOrdered(!x.ordered())));
        y += 22;
        if (scoring) {
            addRenderableWidget(new PaletteScreen.ValueSlider(left, y, w, 20, 0, 300, 5, c.seconds(), t("raceline.hoop.screen.seconds").getString(), t("raceline.hoop.screen.sec").getString(), t("raceline.hoop.screen.no_limit").getString(), v -> {
                HoopCourse x = HoopEditor.current();
                if (x != null) HoopEditor.change(x, x.withSeconds((int) Math.round(v)), "seconds");
            }));
            y += 22;
        }
        y += 4;
        // the hoops
        addRenderableWidget(new StringWidget(left, y, w, 10, HoopEditor.sel >= 0 ? t("raceline.hoop.screen.this_hoop", HoopEditor.sel + 1) : t("raceline.hoop.screen.next_hoop"), font));
        y += 12;
        addRenderableWidget(new PaletteScreen.ValueSlider(left, y, w, 20, Hoop.MIN_RADIUS * 2, 32, 0.5, HoopEditor.radius * 2, t("raceline.hoop.screen.size").getString(), "m", v -> HoopEditor.setRadius(v / 2, true)));
        y += 22;
        if (scoring) {
            int n = HoopEditor.POINTS.length;
            for (int i = 0; i < n; i++) {
                int p = HoopEditor.POINTS[i], x0 = left + i * (w + 2) / n, x1 = left + (i + 1) * (w + 2) / n - 2;
                MutableComponent label = t("raceline.hoop.points", p);
                stripes.add(new int[]{x0 + 1, x1 - 1, y + 21, p});
                if (p == HoopEditor.points) stripes.add(new int[]{x0, x1, y, 0xFFFFFFFF});
                button(label, x0, y, x1 - x0, () -> {
                    HoopEditor.setPoints(p, true);
                    rebuildWidgets();
                });
            }
            y += 26;
        }
        y += 6;
        stripes.add(new int[]{left, left + half, y, 0xFF57C46B});
        button(t("raceline.hoop.screen.try"), left, y, half, () -> {
            onClose();
            HoopEditor.trial();
        });
        button(t("raceline.hoop.screen.new"), right, y, half, () -> {
            HoopEditor.newCourse();
            rebuildWidgets();
        });
        y += 27; // not right under the one that is pressed the most
        stripes.add(new int[]{left, left + half, y, 0xFFB8443A});
        button(t(sure ? "raceline.hoop.screen.delete_sure" : "raceline.hoop.screen.delete").withStyle(s -> s.withColor(0xFFD2CC)), left, y, half, () -> {
            if (sure) HoopEditor.deleteCourse();
            sure = !sure && HoopEditor.current() != null;
            rebuildWidgets();
        });
        button(t("raceline.hoop.screen.close"), right, y, half, this::onClose);
    }

    private void rename() {
        String id = name.getValue().strip();
        HoopCourse c = HoopEditor.current();
        if (!HoopCourse.validId(id)) HoopClientState.toast("raceline.hoop.msg.bad_name", id);
        else if (id.equals(HoopEditor.course)) onClose();
        else if (HoopClientState.COURSES.containsKey(id)) HoopClientState.toast("raceline.hoop.msg.name_taken", id);
        else {
            if (c == null) HoopEditor.course = id;
            else HoopEditor.change(c, c.withId(id), null);
            HoopClientState.toast("raceline.hoop.msg.renamed", id);
            rebuildWidgets();
        }
    }
}
