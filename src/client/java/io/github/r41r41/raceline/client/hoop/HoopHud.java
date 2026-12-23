package io.github.r41r41.raceline.client.hoop;

import io.github.r41r41.raceline.Cheats;
import io.github.r41r41.raceline.client.race.HudCanvas;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.hoop.HoopPayloads;
import io.github.r41r41.raceline.hoop.Hoops;
import io.github.r41r41.raceline.hoop.logic.Hoop;
import io.github.r41r41.raceline.hoop.logic.HoopCourse;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The hoops on the screen: the run (right edge), what the last hoop brought (top), where the next one is, and the result. */
final class HoopHud {
    private HoopHud() {}

    private static final int W = 128;
    private static final int GOLD = 0xFFFFD54F, WHITE = 0xFFFFFFFF, GRAY = 0xFFC6CED6, RED = 0xFFFF7B7B, GREEN = 0xFF7DFF9A, CYAN = 0xFF7FE9FF, AMBER = 0xFFFFB02E;

    /** What the panels cover on this frame (x0, y0, x1, y1): the labels in the world keep out of it. */
    static final List<int[]> COVERED = new ArrayList<>();
    static int width = 1, height = 1;

    /** Half of what is seen up and down, as a tangent: flying and speed make the view wider. */
    static double tangent(Minecraft mc) {
        double wider = mc.player == null ? 1 : mc.player.getFieldOfViewModifier(mc.options.getCameraType().isFirstPerson(), mc.options.fovEffectScale().get().floatValue());
        return Math.tan(Math.toRadians(Math.min(170, mc.options.fov().get() * Math.max(0.1, Math.min(1.5, wider)))) / 2);
    }

    static void render(HudCanvas c) {
        Minecraft mc = Minecraft.getInstance();
        COVERED.clear();
        width = c.width();
        height = c.height();
        if (mc.level == null) return;
        COVERED.add(new int[]{width / 2 - 92, height - 42, width / 2 + 92, height}); // the hotbar and the hearts
        COVERED.add(new int[]{width / 2 - 7, height / 2 - 7, width / 2 + 7, height / 2 + 7}); // the crosshair
        if (io.github.r41r41.raceline.client.editor.Ui.screen(mc) instanceof HoopScreen s) COVERED.add(s.covers());
        HoopCourse run = HoopClientState.runCourse();
        if (run != null) {
            panel(c, run);
            popup(c, run);
            pointer(c, mc, run, HoopClientState.hud.next(), 0xFFFFC93C, "raceline.hoop.distance");
            countdown(c);
        } else if (HoopEditor.active) HoopEditor.guide(c, mc);
        if (run == null && HoopClientState.resultCourse() != null) {
            result(c, mc);
            if (!HoopEditor.active) pointer(c, mc, HoopClientState.resultCourse(), 0, GREEN, "raceline.hoop.to_start"); // the way back to the start
        }
        toast(c);
    }

    private static int fade(int argb, double a) { return (int) Math.round((argb >>> 24) * Math.max(0.02, Math.min(1, a))) << 24 | argb & 0xFFFFFF; }

    /** A difference of times with its sign: ahead is negative. */
    static String delta(int ms) { return String.format(Locale.ROOT, "%s%.2f", ms <= 0 ? "-" : "+", Math.abs(ms) / 1000.0); }

    private static void row(HudCanvas c, int x, int y, String key, String value, int color) {
        c.text(Component.translatable(key), x, y, GRAY);
        c.text(value, x + W - c.textWidth(value), y, color);
    }

    private static void panel(HudCanvas c, HoopCourse k) {
        HoopPayloads.HudS2C h = HoopClientState.hud;
        HoopPayloads.PassS2C p = HoopClientState.pass;
        double ms = HoopClientState.clock();
        boolean scoring = k.mode() == HoopCourse.Mode.SCORE, limited = scoring && k.seconds() > 0;
        boolean compared = !scoring && p != null && p.counted() && p.total() == h.count() && p.delta() != HoopPayloads.NO_DELTA;
        int x = c.width() - W - 8, y = 34, rows = scoring && !limited || compared ? 3 : 2;
        int height = 40 + 8 + rows * 11 + 3;
        c.fill(x - 5, y - 5, x + W + 5, y + height, 0xD40A1420);
        COVERED.add(new int[]{x - 5, y - 5, x + W + 5, y + height});
        c.fill(x - 5, y - 5, x - 3, y + height, GOLD);
        c.text(k.id(), x, y, GRAY);
        double left = k.seconds() * 1000.0 - ms;
        String big = scoring ? String.valueOf(h.score()) : Hoops.time((int) ms);
        float size = scoring && big.length() > 4 ? 1.8f : 2.4f;
        c.plainText(big, x, y + 12, size, WHITE);
        if (scoring) c.text(Component.translatable("raceline.hoop.hud.points"), x + (int) (c.textWidth(big) * size) + 2, y + 24, GRAY);
        if (limited) {
            // the time that is left matters as much as the points
            Component unit = Component.translatable("raceline.hoop.hud.seconds");
            String t = String.format(Locale.ROOT, "%.1f", Math.max(0, left) / 1000);
            int col = left < 10_000 ? RED : CYAN, ux = x + W - c.textWidth(unit);
            c.text(unit, ux, y + 24, GRAY);
            c.plainText(t, ux - 2 - c.textWidth(t) * 1.8f, y + 17, 1.8f, col);
            Component word = Component.translatable("raceline.hoop.hud.left");
            c.text(word, x + W - c.textWidth(word), y, GRAY);
        }
        int by = y + 37;
        // the time that is left, or how much is done
        double share = limited ? Math.max(0, left / (k.seconds() * 1000.0)) : k.size() == 0 ? 0 : h.count() / (double) k.size();
        c.fill(x, by, x + W, by + 4, 0x60FFFFFF);
        c.fill(x, by, x + (int) Math.round(W * share), by + 4, limited ? left < 10_000 ? RED : CYAN : GREEN);
        int ty = by + 9;
        if (scoring && !limited) {
            row(c, x, ty, "raceline.hoop.hud.time", Hoops.time((int) ms), WHITE);
            ty += 11;
        }
        row(c, x, ty, "raceline.hoop.hud.hoops", h.count() + " / " + k.size() + (h.rounds() > 0 ? "  (" + Component.translatable("raceline.hoop.hud.round", h.rounds() + 1).getString() + ")" : ""), WHITE);
        ty += 11;
        row(c, x, ty, "raceline.hoop.hud.best", h.best() < 0 ? "-" : HoopRender.value(k, h.best()), h.best() < 0 ? GRAY : WHITE);
        if (compared) row(c, x, ty + 11, "raceline.hoop.hud.delta", delta(p.delta()), p.delta() <= 0 ? GREEN : RED);
    }

    /** Above the crosshair, so that the hoops ahead stay in view. Amber: wait. Green: go. */
    private static void countdown(HudCanvas c) {
        double ms = HoopClientState.ms();
        if (!HoopClientState.go || ms >= HoopClientState.GO_MS) return;
        boolean wait = ms < 0;
        double part = wait ? 1 - (-ms / 1000 - Math.floor(-ms / 1000)) : ms / HoopClientState.GO_MS;
        float k = (float) ((wait ? 4.4 : 3.4) + 1.2 * Math.max(0, 1 - part * 4)), cx = c.width() / 2f, y = c.height() * 0.15f;
        if (wait) {
            c.titleText(Component.translatable("raceline.hoop.pop.ready"), cx, y - 31, 1.6f, WHITE);
            c.outlinedText(String.valueOf((int) Math.ceil(-ms / 1000)), cx, y, k, AMBER);
        } else c.titleText(Component.translatable("raceline.hoop.pop.go"), cx, y, k, fade(GREEN, 6 * (1 - part)));
    }

    /** What the last hoop brought, in the upper part of the screen: the middle belongs to the hoops ahead. */
    private static void popup(HudCanvas c, HoopCourse run) {
        HoopPayloads.PassS2C p = HoopClientState.pass;
        double age = HoopClientState.since(HoopClientState.passNano);
        if (p == null || age > HoopClientState.POPUP_MS || HoopClientState.go && HoopClientState.ms() < HoopClientState.GO_MS) return;
        double t = age / HoopClientState.POPUP_MS, a = Math.min(1, 2.2 * (1 - t));
        float cx = c.width() / 2f, y = (float) (c.height() * 0.15 - 6 * (1 - Math.pow(1 - t, 3)));
        float k = (float) (3 + 1.2 * Math.max(0, 1 - age / 140));
        int below = !p.counted() ? 11 : p.points() > 0 ? p.bullseye() ? 34 : 14 : p.delta() == HoopPayloads.NO_DELTA ? 13 : 34;
        COVERED.add(new int[]{Math.round(cx) - 66, Math.round(y) - 16, Math.round(cx) + 66, Math.round(y) + below});
        if (!p.counted()) {
            c.outlinedText(Component.translatable("raceline.hoop.pop.wrong", p.index() + 1).getString(), cx, y, 2, fade(0xFFFFB3AB, a));
        } else if (p.points() > 0) {
            c.outlinedText("+" + p.points(), cx, y, k, fade(WHITE, a));
            if (p.bullseye()) c.outlinedText(Component.translatable("raceline.hoop.pop.bullseye").getString(), cx, y + 25, 1.4f, fade(GREEN, a));
        } else {
            if (p.delta() == HoopPayloads.NO_DELTA) c.outlinedText(p.total() + " / " + run.size(), cx, y, k * 0.85f, fade(WHITE, a));
            else {
                int col = p.delta() <= 0 ? GREEN : RED;
                c.outlinedText(delta(p.delta()), cx, y, k * 0.9f, fade(col, a));
                c.outlinedText(Component.translatable(p.delta() <= 0 ? "raceline.hoop.pop.ahead" : "raceline.hoop.pop.behind").getString(), cx, y + 23, 1.3f, fade(col, a));
            }
        }
    }

    /** The side to turn to when a hoop is right behind: it does not change with every small move. */
    private static double turn = 1;

    /** An arrow towards a hoop when it is not on the screen: the way to move the view, so to the side and not down when the hoop is behind. */
    private static void pointer(HudCanvas c, Minecraft mc, HoopCourse run, int next, int color, String key) {
        if (next < 0 || next >= run.size()) return;
        Hoop h = run.hoops().get(next);
        if (!h.dimension().equals(mc.level.dimension().identifier().toString())) return;
        HoopClient.View v = HoopClient.view(mc);
        Vec3 d = h.pos().sub(v.pos());
        double x = d.dot(v.right()), y = d.dot(v.up()), z = d.dot(v.forward());
        double ty = tangent(mc), tx = ty * c.width() / Math.max(1, c.height());
        if (z > 0 && Math.abs(x) < z * tx * 0.94 && Math.abs(y) < z * ty * 0.9 || d.length() < h.radius() * 1.5) return;
        // the view turns around the axis that points up, and up and down only as far as straight up and down (on a track that leans, everything leans with it)
        Vec3 up = v.up().y() > 0 && Math.abs(v.right().y()) < 0.2 ? Vec3.Y : v.up();
        double side = Math.atan2(x, d.dot(up.cross(v.right()))), high = Math.asin(Math.max(-1, Math.min(1, d.dot(up) / d.length()))), look = Math.asin(Math.max(-1, Math.min(1, v.forward().dot(up))));
        if (Math.abs(side) < 2.8) turn = side < 0 ? -1 : 1;
        else side = turn * Math.abs(side);
        double ux = side * Math.cos(high), uy = high - look, len = Math.max(1e-6, Math.hypot(ux, uy));
        boolean behind = Math.abs(ux) > 1.9;
        ux /= len;
        uy /= len;
        float px = (float) (c.width() / 2.0 + ux * Math.min(c.width() * 0.30, c.height() * 0.42)), py = (float) (c.height() / 2.0 - uy * c.height() * (uy < 0 ? 0.17 : 0.30)); // below are the hearts
        for (int[] r : COVERED) if (r[1] < c.height() / 2 && px > r[0] - 24 && px < r[2] + 24 && py > r[1] - 32 && py < r[3] + 14) py = r[3] + 14;
        c.arrow(px, py, (float) Math.atan2(ux, uy), 9, color);
        String m = Component.translatable(key, Math.round(d.length())).getString();
        if (behind) m = Component.translatable("raceline.hoop.turn").getString() + "\u3000" + m;
        float half = c.textWidth(m) * 0.75f + 6;
        c.outlinedText(m, Math.max(half, Math.min(c.width() - half, px)), py + 25, 1.5f, WHITE);
    }

    /** The result: large at first, then small in the corner, so that the way to the next try is free. */
    private static void result(HudCanvas c, Minecraft mc) {
        HoopPayloads.ResultS2C r = HoopClientState.result;
        double age = HoopClientState.since(HoopClientState.resultNano);
        double a = Math.min(1, Math.min(age / 150, (HoopClientState.RESULT_MS - age) / 500));
        HoopCourse k = HoopClientState.resultCourse();
        boolean best = r.place() > 0, timeUp = r.scoring() && k.seconds() > 0;
        int accent = best ? GOLD : 0xFF9FB4C6;
        Component word = Component.translatable(timeUp ? "raceline.hoop.result.time_up" : "raceline.hoop.result.goal"), title = HudCanvas.title(word);
        String small = word.getString();
        String first = best ? Component.translatable(r.place() == 1 ? "raceline.hoop.result.first" : "raceline.hoop.result.best", r.place()).getString() : "", before = "";
        if (r.previous() >= 0) {
            // the difference of what is shown, not of the thousandths behind it
            String d = r.scoring() ? String.format(Locale.ROOT, "%+d", r.value() - r.previous()) : delta((int) (Math.round(r.value() / 10.0) - Math.round(r.previous() / 10.0)) * 10);
            before = Component.translatable(best ? "raceline.hoop.result.before" : "raceline.hoop.result.behind", value(r, r.previous()), d).getString();
        }
        Hoop start = k.size() > 0 ? k.hoops().get(0) : null;
        boolean near = start != null && start.dimension().equals(mc.level.dimension().identifier().toString()) && start.pos().distance(HoopClient.view(mc).pos()) < 24 + 2 * start.radius();
        if (age > HoopClientState.RESULT_BIG_MS || near && age > 1500) {
            String v = value(r, r.value()), note = best ? first : before;
            Component again = Component.translatable("raceline.hoop.result.again");
            int w = Math.max(Math.max(W, c.textWidth(again)), Math.max(c.textWidth(note), c.textWidth(small) + 12 + c.textWidth(r.course()))), x = c.width() - w - 8, y = 34, h = (note.isEmpty() ? 36 : 48) + 12;
            c.fill(x - 5, y - 5, x + w + 5, y + h, fade(0xD40A1420, a));
            c.fill(x - 5, y - 5, x - 3, y + h, fade(accent, a));
            c.text(small, x, y, fade(accent, a));
            c.text(r.course(), x + w - c.textWidth(r.course()), y, fade(GRAY, a));
            c.plainText(v, x, y + 13, 2.2f, fade(WHITE, a));
            if (!note.isEmpty()) c.text(note, x, y + 36, fade(best ? GOLD : WHITE, a));
            c.text(again, x, y + h - 12, fade(GREEN, a));
            COVERED.add(new int[]{x - 5, y - 5, x + w + 5, y + h});
            return;
        }
        boolean group = r.fromGo() >= 0;
        List<String> lines = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        if (!before.isEmpty()) {
            lines.add(before);
            colors.add(WHITE);
        }
        if (group) {
            lines.add(Component.translatable("raceline.hoop.result.from_go", Hoops.time(r.fromGo())).getString());
            colors.add(WHITE);
        }
        lines.add(Component.translatable(r.scoring() ? "raceline.hoop.result.score_hoops" : "raceline.hoop.result.hoops", r.total(), r.bullseyes()).getString());
        colors.add(GRAY);
        int w = Math.max(208, c.textWidth(first) * 2 + 16), top = best ? 91 : 69, h = top - 1 + 12 * lines.size() + 16;
        for (String l : lines) w = Math.max(w, c.textWidth(l) + 16);
        int x = (c.width() - w) / 2, y = Math.max(4, Math.min(Math.round(c.height() * 0.06f), c.height() / 2 - 14 - h)); // above the crosshair
        float cx = c.width() / 2f;
        if (best) confetti(c, cx, y + h / 2f, w / 2f, age);
        c.fill(x, y, x + w, y + h, fade(0xD00A1420, a));
        c.fill(x, y, x + w, y + 2, fade(accent, a));
        COVERED.add(new int[]{x, y, x + w, y + h});
        c.plainText(title, cx - c.textWidth(title), y + 6, 2, fade(accent, a));
        c.centredText(r.course(), cx, y + 31, 1, fade(GRAY, a));
        String v = value(r, r.value());
        c.plainText(v, cx - c.textWidth(v) * 1.5f, y + 38, 3, fade(WHITE, a));
        if (best) c.plainText(first, cx - c.textWidth(first), y + 68, 2, fade(GOLD, a));
        for (int i = 0; i < lines.size(); i++) c.centredText(lines.get(i), cx, y + top + 12 * i, 1, fade(colors.get(i), a));
        c.centredText(Component.translatable("raceline.hoop.result.again").getString(), cx, y + h - 9, 1, fade(GREEN, a));
    }

    /** For a record: small squares in the colours of the hoops, that fly out from behind the panel and fall. */
    private static void confetti(HudCanvas c, float cx, float cy, float half, double age) {
        double t = age / 1000, floor = c.height() / 2.0 - 16; // the view ahead and the arrow stay free
        if (t > 2.6) return;
        int[] colors = {GOLD, GREEN, CYAN, 0xFFFF8AD0, 0xFFB79BFF, WHITE};
        for (int i = 0; i < 110; i++) {
            // the same every time: no need for anything random here
            double a = i * 2.399963, r = 0.25 + 0.75 * Math.abs(Math.sin(i * 12.9898)), side = i % 2 == 0 ? 1 : -1;
            double vx = side * (20 + 210 * Math.abs(Math.cos(a)) * r), vy = -(20 + 210 * Math.abs(Math.sin(a)) * r), drag = (1 - Math.exp(-1.6 * t)) / 1.6;
            double x = cx + side * half * 0.8 + vx * drag, y = cy + vy * drag + 60 * t * t;
            if (y >= floor) continue;
            int s = 3 + i / 2 % 3, flat = Math.sin(t * (7 + i % 5) + i) > 0 ? s : 1; // it turns while it falls
            c.fill((int) x, (int) y, (int) x + s, (int) y + flat, fade(colors[i / 2 % colors.length], Math.min(1, (2.6 - t) / 0.8) * Math.min(1, (floor - y) / 24)));
        }
    }

    private static String value(HoopPayloads.ResultS2C r, int v) { return r.scoring() ? Component.translatable("raceline.hoop.points", v).getString() : Hoops.time(v); }

    private static void toast(HudCanvas c) {
        double age = HoopClientState.since(HoopClientState.toastNano);
        if (HoopClientState.toast == null || age > HoopClientState.TOAST_MS) return;
        int w = c.textWidth(HoopClientState.toast), x = (c.width() - w) / 2, y = c.height() - 62;
        c.fill(x - 4, y - 3, x + w + 4, y + 11, 0xA0000000);
        c.text(HoopClientState.toast, x, y, WHITE);
    }

    /** A piece of the guide: a key (or null) and what it does. */
    record Piece(String key, Component text) {}

    /** The guide in the top left corner: a title, and lines of keys with what they do. A piece that does not fit goes on below. */
    static void guide(HudCanvas c, Component title, List<List<Piece>> lines) {
        // where hoops cannot be saved, how to change that comes first
        var me = Minecraft.getInstance().player;
        List<FormattedCharSequence> how = new ArrayList<>();
        int max = Math.max(120, c.width() - 16), w = c.textWidth(title);
        if (me != null && !Cheats.allowed(me)) {
            how.addAll(c.wrap(Cheats.title().withStyle(ChatFormatting.RED), max));
            how.addAll(c.wrap(Cheats.how(Minecraft.getInstance().hasSingleplayerServer(), me.getPlainTextName()).withStyle(ChatFormatting.YELLOW), max));
        }
        for (FormattedCharSequence s : how) w = Math.max(w, c.textWidth(s));
        int ty = 8 + how.size() * 11, y = ty + 15;
        List<int[]> at = new ArrayList<>();
        List<Piece> pieces = new ArrayList<>();
        for (List<Piece> line : lines) {
            int x = 0;
            for (Piece p : line) {
                int pw = (p.key() == null ? 0 : c.textWidth(p.key()) + 7 + 4) + c.textWidth(p.text());
                if (x > 0 && x + pw > max) {
                    x = 0;
                    y += 14;
                }
                at.add(new int[]{8 + x, y});
                pieces.add(p);
                w = Math.max(w, x + pw);
                x += pw + 12;
            }
            y += 14;
        }
        c.fill(3, 3, 13 + w, y, 0xD00A1420);
        COVERED.add(new int[]{3, 3, 13 + w, y});
        for (int i = 0; i < how.size(); i++) c.text(how.get(i), 8, 8 + i * 11, WHITE);
        c.text(title, 8, ty, GOLD);
        for (int i = 0; i < pieces.size(); i++) {
            int x = at.get(i)[0], py = at.get(i)[1];
            if (pieces.get(i).key() != null) x += c.keycap(pieces.get(i).key(), x, py) + 4;
            c.text(pieces.get(i).text(), x, py, WHITE);
        }
    }
}
