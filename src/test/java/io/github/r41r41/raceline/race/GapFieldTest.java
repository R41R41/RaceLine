package io.github.r41r41.raceline.race;

import io.github.r41r41.raceline.race.logic.GatePlan;
import io.github.r41r41.raceline.race.logic.RacerProgress;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** What the two racers actually see: the value sent to the one behind and the one sent to the one in front. */
class GapFieldTest {
    private static final double[] ORIGIN = {0, 0, 0};

    @Test
    void followerAndLeaderSeeTheSameNumberWithOppositeMeaning() {
        GatePlan plan = new GatePlan(true, 658, 0, 2, 13, List.of());
        Racer lead = new Racer(UUID.randomUUID(), "Lead", false), back = new Racer(UUID.randomUUID(), "Back", false);
        lead.prog = new RacerProgress(plan);
        back.prog = new RacerProgress(plan);
        // both start behind the line; the leader reaches every point 3 s (60 ticks) earlier
        double speed = 1.0; // blocks per tick
        for (int t = 0; t <= 700; t++) {
            lead.prog.update(t, -3 + speed * t, ORIGIN, null);
            back.prog.update(t, -3 + speed * (t - 60), ORIGIN, null);
        }
        List<Racer> order = List.of(lead, back);
        GapField follower = GapField.of(order, back), leader = GapField.of(order, lead);
        assertEquals("Lead", follower.ahead());
        assertEquals("Back", leader.ahead());
        assertTrue(follower.gap() >= 0);
        assertTrue(leader.gap() <= -2, "leading is sent as -2 - ms: " + leader.gap());
        assertEquals(follower.gap(), -2 - leader.gap());          // the same number, seen from both sides
        assertEquals(3000, follower.gap(), 100);                   // and it is the real 3 s, not 3 s plus the time since the last gate
        // the same checked later, in the middle of a gate spacing: still the same 3 s
        back.prog.update(701, -3 + speed * (701 - 60), ORIGIN, null);
        lead.prog.update(701, -3 + speed * 701, ORIGIN, null);
        assertEquals(3000, GapField.of(order, back).gap(), 100);
    }
}
