package io.github.r41r41.raceline.race;

import java.util.List;

/**
 * The "gap" and "ahead" fields of the HUD for one racer, from the room's order. Behind someone: the time behind the one ahead (ms, &ge; 0).
 * Leading: how far ahead of the one behind, sent as {@code -2 - ms} (so that -1 stays "nothing to show"). Both come from the pass times
 * at the same gate, so the leader's lead equals the follower's deficit.
 */
record GapField(int gap, String ahead) {
    static final GapField NONE = new GapField(-1, "");

    static GapField of(List<Racer> order, Racer r) {
        int idx = order.indexOf(r);
        if (r.prog.finished) return NONE;
        if (idx > 0) {
            Racer a = order.get(idx - 1);
            return new GapField(ms(r.prog.gapBehind(a.prog)), a.name);
        }
        if (idx == 0 && order.size() > 1) {
            Racer b = order.get(1);
            int lead = ms(b.prog.gapBehind(r.prog));
            if (lead >= 0) return new GapField(-2 - lead, b.name);
        }
        return NONE;
    }

    private static int ms(double ticks) { return Double.isNaN(ticks) ? -1 : (int) Math.round(ticks * 50); }
}
