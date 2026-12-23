package io.github.r41r41.raceline.client.editor;

import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.editor.model.Draft;
import io.github.r41r41.raceline.editor.model.PartKind;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;
*///?}
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * 部品パレット（と路面・幅・道の操作）。ワールドを暗くせず、後ろの道を見ながら選べる。ゲームは止めない。
 * 3 つの札: 部品 / 路面と幅 / 道と確かめ。
 */
public final class PaletteScreen extends Screen {
    private static int lastTab;
    private int tab = lastTab;
    private EditBox nameBox;
    /** 「この道を消す」を 1 回押した。 */
    private boolean sureDelete;

    PaletteScreen() {
        super(Component.translatable("raceline.editor.palette.title"));
    }

    @Override
    public boolean isPauseScreen() { return false; }

    //? if >=26.1 {
    @Override
    public void extractBackground(GuiGraphicsExtractor g) {
        // 後ろの景色を見せるため、背景は描かない
    }
    //?} else {
    /*@Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        // 後ろの景色を見せるため、背景は描かない
    }
    *///?}

    private static MutableComponent t(String key, Object... a) { return Component.translatable(key, a); }

    private static String f1(double v) { return String.format(Locale.ROOT, "%.1f", v); }

    @Override
    protected void init() {
        EditorState s = EditorState.I;
        int w = Math.min(320, width - 16);
        int left = width / 2 - w / 2;
        int top = Math.max(4, Math.min(24, (height - 222) / 2));
        int y = top;

        addRenderableWidget(new StringWidget(left, y, w, 10, title.copy().withStyle(ChatFormatting.YELLOW), font));
        y += 14;
        String[] tabKeys = {"raceline.editor.palette.tab_parts", "raceline.editor.palette.tab_surface", "raceline.editor.palette.tab_track"};
        int tw = (w - 4) / 3;
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            MutableComponent label = t(tabKeys[i]);
            if (i == tab) label = label.withStyle(ChatFormatting.YELLOW, ChatFormatting.UNDERLINE);
            addRenderableWidget(Button.builder(label, b -> {
                tab = idx;
                lastTab = idx;
                sureDelete = false;
                rebuildWidgets();
            }).bounds(left + i * (tw + 2), y, tw, 18).build());
        }
        y += 24;
        switch (tab) {
            case 0 -> partsTab(s, left, y, w);
            case 1 -> surfaceTab(s, left, y, w);
            default -> trackTab(s, left, y, w);
        }
    }

    // ---------------------------------------------------------------- 部品

    private void partsTab(EditorState s, int left, int y, int w) {
        PartKind[] kinds = PartKind.values();
        int cols = 4, bw = (w - 3 * 2) / cols;
        for (int i = 0; i < kinds.length; i++) {
            PartKind k = kinds[i];
            MutableComponent label = t("raceline.editor.part." + k.key());
            boolean on = s.mode == EditorState.Mode.PART && s.part == k;
            if (on) label = label.withStyle(ChatFormatting.YELLOW);
            addRenderableWidget(Button.builder(label, b -> {
                s.startPart(k);
                if (s.mode == EditorState.Mode.PART) onClose(); // 選んだらすぐ世界へ戻る（あとは右クリックで置くだけ）
                else rebuildWidgets();
            }).bounds(left + (i % cols) * (bw + 2), y + (i / cols) * 22, bw, 20).build());
        }
        y += ((kinds.length + cols - 1) / cols) * 22 + 4;
        PartKind.Param[] ps = s.part.params();
        double[] v = s.values(s.part);
        for (int i = 0; i < ps.length; i++) {
            final int idx = i;
            PartKind.Param p = ps[i];
            addRenderableWidget(new ValueSlider(left, y, w, 20, p.min(), p.max(), p.step(), v[i],
                    t("raceline.editor.param." + p.key()).getString(), p.unit(), val -> {
                        s.values(s.part)[idx] = val;
                        s.updateGhost();
                    }));
            y += 22;
        }
        y += 2;
        addRenderableWidget(new StringWidget(left, y, w, 10, t("raceline.editor.palette.parts_hint1"), font));
        addRenderableWidget(new StringWidget(left, y + 11, w, 10, t("raceline.editor.palette.parts_hint2"), font));
        // まだ道が無い時は、まず走ってみられるように見本を勧める
        boolean first = !s.hasTrack();
        if (first) addRenderableWidget(sampleButton(s, left, y + 26, w * 2 / 3 - 1));
        addRenderableWidget(Button.builder(t("raceline.editor.palette.done"), b -> onClose())
                .bounds(first ? left + w * 2 / 3 + 1 : left, y + 26, first ? w - w * 2 / 3 - 1 : w, 20).build());
    }

    /** 見本のコースを、立っている所から出すボタン。 */
    private Button sampleButton(EditorState s, int x, int y, int w) {
        return Button.builder(t("raceline.editor.palette.sample"), b -> {
            onClose();
            s.placeSample(Minecraft.getInstance());
        }).bounds(x, y, w, 20).build();
    }

    // ---------------------------------------------------------------- 路面・幅

    private void surfaceTab(EditorState s, int left, int y, int w) {
        addRenderableWidget(new StringWidget(left, y, w, 10, t("raceline.editor.palette.surface"), font));
        y += 12;
        SurfaceType[] types = SurfaceType.values();
        int bw = (w - 2 * (types.length - 1)) / types.length;
        for (int i = 0; i < types.length; i++) {
            SurfaceType st = types[i];
            MutableComponent label = t("raceline.editor.surface." + st.name().toLowerCase(Locale.ROOT));
            if (s.penSurface == st) label = label.withStyle(ChatFormatting.YELLOW, ChatFormatting.UNDERLINE);
            addRenderableWidget(Button.builder(label, b -> {
                s.setPenSurface(st);
                rebuildWidgets();
            }).bounds(left + i * (bw + 2), y, bw, 20).build());
        }
        y += 24;
        addRenderableWidget(Button.builder(t("raceline.editor.palette.apply_sel"), b -> s.applySurfaceToSelected())
                .bounds(left, y, w / 2 - 1, 20).build());
        addRenderableWidget(Button.builder(t("raceline.editor.palette.apply_all"), b -> s.applySurfaceToAll())
                .bounds(left + w / 2 + 1, y, w / 2 - 1, 20).build());
        y += 30;
        addRenderableWidget(new ValueSlider(left, y, w, 20, 1, 40, 1, s.penWidth,
                t("raceline.editor.palette.width").getString(), "m", val -> s.penWidth = val));
        y += 24;
        addRenderableWidget(Button.builder(t("raceline.editor.palette.apply_sel"), b -> s.applyWidthToSelected())
                .bounds(left, y, w / 2 - 1, 20).build());
        addRenderableWidget(Button.builder(t("raceline.editor.palette.apply_all"), b -> s.applyWidthToAll())
                .bounds(left + w / 2 + 1, y, w / 2 - 1, 20).build());
        y += 28;
        // 縁の壁（左・右）。壁のある側は縁に当たって沿う、無い側は縁を越えると道から離れる
        for (int k = 0; k < 2; k++) {
            final boolean leftSide = k == 0;
            boolean on = leftSide ? s.penRails.left : s.penRails.right;
            MutableComponent label = t(leftSide ? "raceline.editor.palette.rail_left" : "raceline.editor.palette.rail_right",
                    t(on ? "raceline.editor.palette.rail_on" : "raceline.editor.palette.rail_off"));
            if (on) label = label.withStyle(ChatFormatting.YELLOW);
            addRenderableWidget(Button.builder(label, b -> {
                s.toggleRail(leftSide);
                rebuildWidgets();
            }).bounds(left + k * (w / 2 + 1), y, w / 2 - 1, 20).build());
        }
        y += 24;
        addRenderableWidget(Button.builder(t("raceline.editor.palette.apply_sel"), b -> s.applyRailsToSelected())
                .bounds(left, y, w / 2 - 1, 20).build());
        addRenderableWidget(Button.builder(t("raceline.editor.palette.apply_all"), b -> s.applyRailsToAll())
                .bounds(left + w / 2 + 1, y, w / 2 - 1, 20).build());
        y += 28;
        addRenderableWidget(new StringWidget(left, y, w, 10, t("raceline.editor.palette.surface_hint1"), font));
        addRenderableWidget(new StringWidget(left, y + 11, w, 10, t("raceline.editor.palette.surface_hint2"), font));
    }

    // ---------------------------------------------------------------- 道と確かめ

    private void trackTab(EditorState s, int left, int y, int w) {
        Draft d = s.draft;
        nameBox = new EditBox(font, left, y, w - 62, 20, t("raceline.editor.palette.name"));
        nameBox.setMaxLength(48);
        nameBox.setValue(d == null ? "" : d.id());
        addRenderableWidget(nameBox);
        addRenderableWidget(Button.builder(t("raceline.editor.palette.save"), b -> s.save(nameBox.getValue()))
                .bounds(left + w - 60, y, 60, 20).build());
        y += 24;
        boolean closed = d != null && d.closed();
        addRenderableWidget(Button.builder(t(closed ? "raceline.editor.palette.open" : "raceline.editor.palette.close"), b -> {
            if (s.draft != null) s.setClosed(!s.draft.closed());
            rebuildWidgets();
        }).bounds(left, y, w / 2 - 1, 20).build());
        addRenderableWidget(Button.builder(t(s.validate ? "raceline.editor.palette.check_on" : "raceline.editor.palette.check_off"), b -> {
            s.setValidate(!s.validate);
            rebuildWidgets();
        }).bounds(left + w / 2 + 1, y, w / 2 - 1, 20).build());
        y += 24;
        addRenderableWidget(new ValueSlider(left, y, w, 20, 0, 80, 1, s.entrySpeedMps,
                t("raceline.editor.palette.entry").getString(), "m/s", val -> {
                    s.entrySpeedMps = val;
                    s.requestValidation();
                }));
        y += 22;
        addRenderableWidget(new ValueSlider(left, y, w, 20, 20, 140, 5, s.speedLimitMps,
                t("raceline.editor.palette.limit").getString(), "m/s", val -> {
                    s.speedLimitMps = val;
                    s.requestValidation();
                }));
        y += 26;
        int hw = w / 2 - 1;
        addRenderableWidget(Button.builder(t("raceline.editor.palette.trial"), b -> {
            onClose();
            s.startTrial();
        }).bounds(left, y, hw, 20).build());
        addRenderableWidget(Button.builder(t(s.recording ? "raceline.editor.palette.rec_stop" : "raceline.editor.palette.rec_start"), b -> {
            s.toggleRecording(Minecraft.getInstance());
            rebuildWidgets();
        }).bounds(left + hw + 2, y, hw, 20).build());
        y += 22;
        addRenderableWidget(Button.builder(t("raceline.editor.palette.undo"), b -> {
            s.undo();
            sureDelete = false;
            rebuildWidgets();
        }).bounds(left, y, hw, 20).build());
        addRenderableWidget(Button.builder(t("raceline.editor.palette.redo"), b -> {
            s.redo();
            sureDelete = false;
            rebuildWidgets();
        }).bounds(left + hw + 2, y, hw, 20).build());
        y += 22;
        addRenderableWidget(Button.builder(t("raceline.editor.palette.new"), b -> {
            s.newTrack();
            sureDelete = false;
            rebuildWidgets();
        }).bounds(left, y, hw, 20).build());
        addRenderableWidget(Button.builder(t(sureDelete ? "raceline.editor.palette.delete_sure" : "raceline.editor.palette.delete").withStyle(ChatFormatting.RED), b -> {
            if (sureDelete) s.deleteTrack();
            sureDelete = !sureDelete && s.draft != null;
            rebuildWidgets();
        }).bounds(left + hw + 2, y, hw, 20).build());
        y += 22;
        addRenderableWidget(sampleButton(s, left, y, w));
    }

    // ---------------------------------------------------------------- 部品

    /** 数を動かす棒。表示は「名前: 値 単位」。 */
    public static final class ValueSlider extends AbstractSliderButton {
        private final double min, max, step;
        private final String label, unit, zero;
        private final Consumer<Double> onSet;

        public ValueSlider(int x, int y, int w, int h, double min, double max, double step, double val, String label, String unit,
                    Consumer<Double> onSet) {
            this(x, y, w, h, min, max, step, val, label, unit, null, onSet);
        }

        /** zero: what stands there instead of the number 0, or null. */
        public ValueSlider(int x, int y, int w, int h, double min, double max, double step, double val, String label, String unit,
                    String zero, Consumer<Double> onSet) {
            super(x, y, w, h, Component.empty(), (Math.max(min, Math.min(max, val)) - min) / (max - min));
            this.min = min;
            this.max = max;
            this.step = step;
            this.label = label;
            this.unit = unit;
            this.zero = zero;
            this.onSet = onSet;
            updateMessage();
        }

        private double current() {
            double v = min + value * (max - min);
            return Math.max(min, Math.min(max, Math.round(v / step) * step));
        }

        @Override
        protected void updateMessage() {
            if (label == null) return;
            double v = current();
            setMessage(Component.literal(label + ": " + (zero != null && v == 0 ? zero : (step % 1 == 0 && v % 1 == 0 ? String.valueOf((int) v) : f1(v)) + (unit.isEmpty() ? "" : " " + unit))));
        }

        @Override
        protected void applyValue() {
            if (onSet != null) onSet.accept(current());
        }
    }
}
