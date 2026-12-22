package io.github.r41r41.raceline.race;

import io.github.r41r41.raceline.race.logic.GatePlan;
import io.github.r41r41.raceline.race.logic.RacerProgress;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** ポータルでつないだ輪のレース: 道の側の進みは途切れず増え続け、周回と通過の数がそのまま数えられる。 */
class ChainRaceTest {
    @Test
    void ringChainCountsLapsAndGates() {
        double ring = 230, lineS = 12;
        GatePlan plan = GatePlan.chainRing(ring, lineS, 3, 4, List.of());
        assertEquals(lineS, plan.base(), 0);
        assertEquals(lineS - 7, plan.arcOf(-7), 1e-9, "グリッドはスタートの道の線の手前（巻かない）");
        RacerProgress rp = new RacerProgress(plan);
        List<Integer> gates = new ArrayList<>();
        List<Integer> laps = new ArrayList<>();
        boolean[] done = {false};
        RacerProgress.Events ev = new RacerProgress.Events() {
            @Override public void gatePassed(int i, double t) { gates.add(i); }
            @Override public void lapDone(int lap, double t, boolean valid) { laps.add(lap); assertTrue(valid); }
            @Override public void finished(double t) { done[0] = true; }
        };
        double progress = lineS - 6; // グリッドから
        for (int tick = 1; tick < 5000 && !done[0]; tick++) {
            progress += 1.5; // ポータルを抜けても道の進みは連続
            rp.update(tick, plan.raceProgress(progress), new double[]{0, 0, 0}, ev);
            if (tick % 40 == 0) rp.resetPosition(); // ポータルの通り抜け（位置が飛ぶ）
        }
        assertTrue(done[0]);
        assertFalse(rp.invalid);
        assertEquals(List.of(1, 2, 3), laps);
        assertEquals(plan.total() + 1, gates.size());
        for (int i = 0; i < gates.size(); i++) assertEquals(i, gates.get(i), "順番どおりに通る");
    }

    @Test
    void openChainFinishesAtTheEnd() {
        GatePlan plan = new GatePlan(false, 300, 10, 1, 5, List.of());
        assertEquals(289, plan.lapLen, 1e-9);
        RacerProgress rp = new RacerProgress(plan);
        double progress = 4;
        for (int tick = 1; tick < 1000 && !rp.finished; tick++) {
            progress += 2;
            rp.update(tick, plan.raceProgress(progress), null, null);
        }
        assertTrue(rp.finished);
    }
}
