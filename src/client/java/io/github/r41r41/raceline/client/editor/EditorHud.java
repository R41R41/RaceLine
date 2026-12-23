package io.github.r41r41.raceline.client.editor;

import io.github.r41r41.raceline.Cheats;
import io.github.r41r41.raceline.core.motion.Validator;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.editor.model.Draft;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;
*///?}
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 画面の端の案内。今の操作で何ができるかを数行で出す（キーの名前は設定の今の割り当てから引く）。 */
final class EditorHud {
    private EditorHud() {}

    private record Line(Component text, int color) {}

    static void register() {
        Identifier id = Identifier.fromNamespaceAndPath("raceline", "editor_hud");
        //? if >=26.1 {
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, id, g -> draw(g));
        //?} else {
        /*HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, id, (g, tick) -> draw(g));
        *///?}
    }

    private static String k(net.minecraft.client.KeyMapping m) { return EditorKeys.name(m); }

    private static String f1(double v) { return String.format(Locale.ROOT, "%.1f", v); }

    private static final int C_TITLE = 0xFFFFE066, C_TEXT = 0xFFFFFFFF, C_DIM = 0xFFB0B0B0, C_OK = 0xFF80FF80, C_BAD = 0xFFFF9090;

    /** 確かめの結果を 1 つの短い言葉にする（見出しの行の後ろへ付ける）。無ければ null。 */
    private static Component checkSummary(EditorState s) {
        EditorState.ValResult vr = s.validation;
        if (!s.validate || vr == null) return null;
        Validator.Report r = vr.report();
        int lost = 0, air = 0, fast = 0;
        double stalled = -1;
        for (Validator.Issue is : r.issues()) {
            switch (is.kind()) {
                case LOST -> lost++;
                case AIRBORNE -> air++;
                case TOO_FAST -> fast++;
                case STALLED -> stalled = is.s0();
            }
        }
        if (r.completed() && lost == 0 && fast == 0) {
            return Component.translatable(vr.fullThrottle() ? "raceline.editor.hud.check_ok_full" : "raceline.editor.hud.check_ok", f1(r.exitSpeed() * 20), air).withStyle(s2 -> s2.withColor(C_OK & 0xFFFFFF));
        }
        if (stalled >= 0 && lost == 0) {
            return Component.translatable("raceline.editor.hud.check_stalled", Math.round(stalled)).withStyle(s2 -> s2.withColor(C_BAD & 0xFFFFFF));
        }
        return Component.translatable("raceline.editor.hud.check_bad", lost, fast, air).withStyle(s2 -> s2.withColor(C_BAD & 0xFFFFFF));
    }

    /**
     * 案内の行（上から）。普段は 2〜3 行: 道の見出し（と確かめの結果）、今の操作の 1 行、部品の値（部品を置く時だけ）。
     * 詳しい操作は、案内キー（既定 F6）で開く。
     */
    static List<Line> lines(Minecraft mc) {
        EditorState s = EditorState.I;
        List<Line> out = new ArrayList<>();
        Draft d = s.draft;
        // 置いても保存できない世界では、始める前に、開け方を一番上に出す
        if (mc.player != null && !Cheats.allowed(mc.player)) {
            out.add(new Line(Cheats.title(), 0xFFFF6060));
            out.add(new Line(Cheats.how(mc.hasSingleplayerServer(), mc.player.getPlainTextName()), C_TITLE));
        }
        if (s.trial) {
            out.add(new Line(Component.translatable("raceline.editor.hud.title_trial"), C_TITLE));
            out.add(new Line(Component.translatable("raceline.editor.hud.trial", k(EditorKeys.TRIAL)), C_TEXT));
            return out;
        }
        // 1 行目: 今の道（確かめの結果を後ろに付ける）
        Component title;
        if (d == null || d.size() == 0) {
            title = Component.translatable("raceline.editor.hud.title_none");
        } else {
            Track t = d.build();
            title = Component.translatable("raceline.editor.hud.title", d.id(), t == null ? "-" : f1(t.length()), d.size(),
                    Component.translatable(d.closed() ? "raceline.world.closed" : "raceline.world.open"));
        }
        Component check = checkSummary(s);
        MutableComponent first = title.copy().withStyle(st -> st.withColor(C_TITLE & 0xFFFFFF));
        if (check != null) first.append(Component.literal("   ")).append(check);
        out.add(new Line(first, C_TITLE));
        if (s.helpOpen) { help(out, s); return out; }
        // 2 行目: 今の操作を 1 行で
        Component hint;
        if (s.recording) {
            hint = Component.translatable("raceline.editor.hud.rec", k(EditorKeys.RECORD), s.recPts.size());
        } else switch (s.mode) {
            case GRAB -> hint = Component.translatable("raceline.editor.hud.hint_grab", k(EditorKeys.GRAB));
            case PART -> hint = Component.translatable("raceline.editor.hud.hint_part",
                    Component.translatable("raceline.editor.part." + s.part.key()), k(EditorKeys.PART_PREV), k(EditorKeys.PART_NEXT));
            default -> {
                if (d == null || d.size() == 0) hint = Component.translatable("raceline.editor.hud.hint_start", k(EditorKeys.PART_NEXT), k(EditorKeys.PALETTE));
                else if (s.sel < 0) hint = Component.translatable("raceline.editor.hud.hint_add", k(EditorKeys.PART_NEXT), k(EditorKeys.PALETTE));
                else hint = Component.translatable("raceline.editor.hud.hint_sel", k(EditorKeys.GRAB), k(EditorKeys.BANK_LEFT),
                        k(EditorKeys.BANK_RIGHT), k(EditorKeys.DELETE));
            }
        }
        MutableComponent second = hint.copy().withStyle(st -> st.withColor(C_TEXT & 0xFFFFFF));
        second.append(Component.literal("   ")).append(Component.translatable("raceline.editor.hud.help_hint", k(EditorKeys.HELP))
                .withStyle(st -> st.withColor(0x808890)));
        out.add(new Line(second, C_TEXT));
        // 3 行目: 部品の値
        if (s.mode == EditorState.Mode.PART && !s.recording) out.add(new Line(partValuesLine(s), 0xFF9AD0FF));
        return out;
    }

    /** 詳しい案内（案内キーで開いた時だけ）。 */
    private static void help(List<Line> out, EditorState s) {
        out.add(new Line(Component.translatable("raceline.editor.hud.help_title", k(EditorKeys.HELP)), C_TITLE));
        out.add(new Line(Component.translatable("raceline.editor.hud.add1", f1(s.placeDist)), C_TEXT));
        out.add(new Line(Component.translatable("raceline.editor.hud.add2", k(EditorKeys.PALETTE), k(EditorKeys.TRIAL)), C_DIM));
        out.add(new Line(Component.translatable("raceline.editor.hud.help_part", k(EditorKeys.PART_PREV), k(EditorKeys.PART_NEXT)), C_TEXT));
        out.add(new Line(Component.translatable("raceline.editor.hud.part2", k(EditorKeys.PALETTE)), C_DIM));
        out.add(new Line(Component.translatable("raceline.editor.hud.sel1", k(EditorKeys.GRAB)), C_TEXT));
        out.add(new Line(Component.translatable("raceline.editor.hud.sel2", k(EditorKeys.BANK_LEFT), k(EditorKeys.BANK_RIGHT),
                k(EditorKeys.INSERT), k(EditorKeys.DELETE)), C_DIM));
        out.add(new Line(Component.translatable("raceline.editor.hud.help_fold"), C_DIM));
        out.add(new Line(Component.translatable("raceline.editor.hud.keys", k(EditorKeys.UNDO), k(EditorKeys.REDO), k(EditorKeys.NEW),
                k(EditorKeys.CLOSE), k(EditorKeys.SAVE)), 0xFF909090));
    }

    private static Component partValuesLine(EditorState s) {
        var ps = s.part.params();
        double[] v = s.values(s.part);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ps.length; i++) {
            if (i > 0) sb.append("   ");
            sb.append(Component.translatable("raceline.editor.param." + ps[i].key()).getString()).append(' ')
                    .append(f1(v[i])).append(ps[i].unit());
        }
        return Component.literal(sb.toString());
    }

    private record Wrapped(net.minecraft.util.FormattedCharSequence text, int color) {}

    /** 案内を窓の幅に収める（収まらない行は折り返して次の行へ回す）。 */
    private static List<Wrapped> wrapped(Minecraft mc, int guiWidth) {
        List<Line> ls = Ui.screen(mc) instanceof PaletteScreen ? List.of() : lines(mc);
        int maxW = Math.max(60, guiWidth - 20);
        List<Wrapped> out = new java.util.ArrayList<>();
        for (Line l : ls) for (var part : mc.font.split(l.text(), maxW)) out.add(new Wrapped(part, l.color()));
        return out;
    }

    private static boolean hidden() { return !EditorClient.active() || EditorState.I.trial; }

    //? if >=26.1 {
    private static void draw(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (hidden()) return;
        Font font = mc.font;
        List<Wrapped> ls = wrapped(mc, g.guiWidth());
        int w = 0;
        for (Wrapped l : ls) w = Math.max(w, font.width(l.text()));
        int x = 6, y = 6;
        if (!ls.isEmpty()) g.fill(x - 3, y - 3, x + w + 4, y + ls.size() * 11 + 2, 0x90000000);
        for (Wrapped l : ls) {
            g.text(font, l.text(), x, y, l.color());
            y += 11;
        }
        EditorState s = EditorState.I;
        if (s.toastTicks > 0 && s.toast != null) {
            int tw = font.width(s.toast);
            int tx = g.guiWidth() / 2 - tw / 2, ty = g.guiHeight() - 62;
            g.fill(tx - 4, ty - 3, tx + tw + 4, ty + 11, 0xA0000000);
            g.text(font, s.toast, tx, ty, 0xFFFFFFFF);
        }
    }
    //?} else {
    /*private static void draw(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (hidden()) return;
        Font font = mc.font;
        List<Wrapped> ls = wrapped(mc, g.guiWidth());
        int w = 0;
        for (Wrapped l : ls) w = Math.max(w, font.width(l.text()));
        int x = 6, y = 6;
        if (!ls.isEmpty()) g.fill(x - 3, y - 3, x + w + 4, y + ls.size() * 11 + 2, 0x90000000);
        for (Wrapped l : ls) {
            g.drawString(font, l.text(), x, y, l.color());
            y += 11;
        }
        EditorState s = EditorState.I;
        if (s.toastTicks > 0 && s.toast != null) {
            int tw = font.width(s.toast);
            int tx = g.guiWidth() / 2 - tw / 2, ty = g.guiHeight() - 62;
            g.fill(tx - 4, ty - 3, tx + tw + 4, ty + 11, 0xA0000000);
            g.drawString(font, s.toast, tx, ty, 0xFFFFFFFF);
        }
    }
    *///?}
}
