package io.github.r41r41.raceline.client.race;

import io.github.r41r41.raceline.race.RacePayloads;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * The race panel (right edge, below the effect icons) and the result board (centre). Position and lap are big, the times
 * are small. Draws nothing outside a race.
 */
final class RaceHud {
    private RaceHud() {}

    private static final int PANEL_W = 132;
    private static final int GOLD = 0xFFFFD54F, SILVER = 0xFFD9E2EC, BRONZE = 0xFFE0A070, WHITE = 0xFFFFFFFF, GRAY = 0xFFB0B8C0,
            RED = 0xFFFF6B6B, GREEN = 0xFF7DFF9A, CYAN = 0xFF7FE9FF;

    static void render(HudCanvas c) {
        if (!RaceClientConfig.hud()) return;
        RacePayloads.Hud h = RaceClientState.hud;
        if (h == null || h.phase() == RacePayloads.PHASE_NONE) return;
        // the result board replaces the panel (the two overlap on a small window)
        if (h.phase() == RacePayloads.PHASE_FINISHED && RaceClientState.result != null) result(c, h);
        else panel(c, h);
    }

    private static int placeColor(int pos) { return pos == 1 ? GOLD : pos == 2 ? SILVER : pos == 3 ? BRONZE : WHITE; }

    static String time(double ms) {
        if (ms < 0 || Double.isNaN(ms)) return "-:--.--";
        long total = Math.round(ms / 10.0);
        long cs = total % 100, s = (total / 100) % 60, m = total / 6000;
        return String.format(Locale.ROOT, "%d:%02d.%02d", m, s, cs);
    }

    private static String seconds(double ms) {
        if (ms < 0 || Double.isNaN(ms)) return "--.--";
        return String.format(Locale.ROOT, "%.2f", ms / 1000.0);
    }

    private static void row(HudCanvas c, int x, int y, int w, String labelKey, String value, int color) {
        Component label = Component.translatable(labelKey);
        c.text(label, x, y, GRAY);
        c.text(value, x + w - c.textWidth(value), y, color);
    }

    private static void panel(HudCanvas c, RacePayloads.Hud h) {
        int x = c.width() - PANEL_W - 6;
        int y = 34;
        boolean racing = h.phase() == RacePayloads.PHASE_RUNNING || h.phase() == RacePayloads.PHASE_FINISHED;
        int rows = racing ? 6 : 1;
        int height = 44 + rows * 11 + 6;
        c.fill(x - 4, y - 4, x + PANEL_W + 4, y + height, 0x78000000);
        // position: big
        String pos = h.pos() + "/" + h.total();
        c.scaledText(pos, x, y, 2.4f, placeColor(h.pos()));
        String lap = Component.translatable("raceline.race.hud.lap").getString() + " " + h.lap() + "/" + h.laps();
        c.text(lap, x + PANEL_W - c.textWidth(lap), y + 2, WHITE);
        if (h.invalid()) c.text(Component.translatable("raceline.race.hud.void_race"), x + PANEL_W - c.textWidth(Component.translatable("raceline.race.hud.void_race")), y + 14, RED);
        else if (h.lapInvalid() && racing) c.text(Component.translatable("raceline.race.hud.void_lap"), x + PANEL_W - c.textWidth(Component.translatable("raceline.race.hud.void_lap")), y + 14, RED);
        int ty = y + 26;
        if (!racing) {
            c.text(Component.translatable("raceline.race.hud.waiting"), x, ty + 6, GRAY);
            return;
        }
        double now = RaceClientState.raceMsNow();
        double lapMs = h.lapStartMs() >= 0 ? now - h.lapStartMs() : -1;
        if (h.finished()) lapMs = -1;
        row(c, x, ty, PANEL_W, "raceline.race.hud.time", time(h.finished() ? h.finishMs() : now), h.finished() ? GOLD : WHITE);
        ty += 11;
        row(c, x, ty, PANEL_W, "raceline.race.hud.lap_time", lapMs >= 0 ? time(lapMs) : "-:--.--", h.lapInvalid() ? RED : WHITE);
        ty += 11;
        double secNow = now - h.sectionStartMs();
        String sec = seconds(h.finished() ? h.lastSectionMs() : secNow) + (h.lastSectionMs() >= 0 && !h.finished() ? " (" + seconds(h.lastSectionMs()) + ")" : "");
        row(c, x, ty, PANEL_W, "raceline.race.hud.section", sec, WHITE);
        ty += 11;
        String ahead = h.ahead().length() > 9 ? h.ahead().substring(0, 9) : h.ahead();
        // gapMs: >= 0 behind the racer ahead; <= -2 leading by (-2 - gapMs) over the racer behind; -1 nothing to show
        boolean lead = h.gapMs() <= -2;
        String gap = h.gapMs() >= 0 ? "+" + seconds(h.gapMs()) + (ahead.isEmpty() ? "" : " " + ahead)
                : lead ? "-" + seconds(-2 - h.gapMs()) + (ahead.isEmpty() ? "" : " " + ahead) : "--";
        row(c, x, ty, PANEL_W, "raceline.race.hud.gap", gap, h.gapMs() >= 0 ? RED : lead ? GREEN : GRAY);
        ty += 11;
        row(c, x, ty, PANEL_W, "raceline.race.hud.best", time(h.bestLapMs()), h.bestLapMs() >= 0 ? CYAN : GRAY);
        ty += 11;
        row(c, x, ty, PANEL_W, "raceline.race.hud.last_lap", time(h.lastLapMs()), WHITE);
    }

    private static void result(HudCanvas c, RacePayloads.Hud h) {
        RacePayloads.ResultS2C r = RaceClientState.result;
        if (r == null || h.phase() != RacePayloads.PHASE_FINISHED) return;
        int n = r.entries().size();
        int w = 280;
        int rowH = 12;
        int height = 30 + n * rowH + 8;
        int x = (c.width() - w) / 2;
        int y = Math.max(20, (c.height() - height) / 2 - 20);
        c.fill(x - 6, y - 6, x + w + 6, y + height, 0xB0000000);
        c.fill(x - 6, y - 6, x + w + 6, y - 4, 0xFFFFD54F);
        Component title = Component.translatable("raceline.race.result.title", r.trackId(), r.laps());
        c.text(title, x + (w - c.textWidth(title)) / 2, y + 2, GOLD);
        int ry = y + 22;
        for (RacePayloads.ResultEntry e : r.entries()) {
            int col = e.bot() ? GRAY : placeColor(e.rank());
            String t = e.status() == 0 ? time(e.timeMs()) : e.status() == 1 ? Component.translatable("raceline.race.result.dnf").getString()
                    : Component.translatable("raceline.race.result.dq").getString();
            c.text(e.rank() + ".", x, ry, col);
            c.text(e.name(), x + 22, ry, col);
            c.text(t, x + 150, ry, e.status() == 0 ? col : RED);
            String best = e.bestLapMs() > 0 ? Component.translatable("raceline.race.result.best", time(e.bestLapMs())).getString() : "";
            c.text(best, x + w - c.textWidth(best) - (e.record() > 0 ? 14 : 0), ry, CYAN);
            if (e.record() > 0) c.text("*" + e.record(), x + w - 12, ry, GREEN);
            ry += rowH;
        }
    }
}
