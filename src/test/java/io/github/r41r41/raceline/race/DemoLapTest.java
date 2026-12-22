package io.github.r41r41.raceline.race;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.Input;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.TrackMotion;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.race.logic.GatePlan;
import io.github.r41r41.raceline.race.logic.Pilot;
import io.github.r41r41.raceline.race.logic.RacerProgress;
import io.github.r41r41.raceline.race.logic.SpeedGuard;
import io.github.r41r41.raceline.world.DemoTracks;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The real world-layer demo track, driven by the autopilot through the race logic (no Minecraft): a full race, no voided lap. */
class DemoLapTest {
    @Test
    void autopilotRacesTwoLapsOnTheDemoTrackWithoutBeingVoided() {
        Track tr = DemoTracks.build("t1", new Vec3(100.5, 64.4, -20.5), Vec3.Z);
        int rows = 2;
        double lineS = 0;
        GatePlan plan = new GatePlan(tr.closed(), tr.length(), lineS, 2, GatePlan.defaultGateCount(tr.length()), java.util.List.of());
        VehicleProfile prof = VehicleProfile.ICE_BOAT;
        // grid slot: 3 m behind the line, as the race room places it
        double s0 = plan.arcOf(-3.0);
        MotionState st = MotionState.fromWorld(tr, tr.frameAt(s0).at(0, 0.15), Vec3.ZERO, tr.frameAt(s0).t(), 0.5);
        assertNotNull(st);
        assertEquals(0, st.laps);
        RacerProgress rp = new RacerProgress(plan);
        double maxSpeed = 0;
        int voided = 0;
        double lastProg = Double.NaN;
        int t = 0;
        rp.update(0, plan.raceProgress(tr.closed() ? st.laps * tr.length() + st.s : st.s), new double[]{0, 0, 0}, null);
        for (; t < 12000 && !rp.finished; t++) {
            Input in = Pilot.drive(st, prof, Pilot.DEFAULT_SPEED);
            TrackMotion.step(st, in, prof);
            double prog = st.laps * tr.length() + st.s;
            double sp = st.speed();
            maxSpeed = Math.max(maxSpeed, sp);
            if (SpeedGuard.tooFast(sp, prof.maxSpeed(), 1.6)) voided++;
            double rprog = plan.raceProgress(prog);
            if (!Double.isNaN(lastProg) && SpeedGuard.tooFar(Math.abs(rprog - lastProg), 1, prof.maxSpeed(), 1.6)) voided++;
            lastProg = rprog;
            rp.update(t + 1, rprog, new double[]{0, 0, 0}, null);
        }
        assertTrue(rp.finished, "finished after " + t + " ticks, next=" + rp.next + "/" + plan.total() + " s=" + st.s + " laps=" + st.laps);
        assertFalse(rp.invalid);
        assertEquals(0, voided, "max speed " + maxSpeed);
        assertEquals(2, rp.lapTicks.size());
        System.out.printf("demo race: %d ticks (%.1f s), laps %.1f / %.1f s, max speed %.2f b/tick%n", t, t / 20.0, rp.lapTicks.get(0) / 20, rp.lapTicks.get(1) / 20, maxSpeed);
    }
}
