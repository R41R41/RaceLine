package io.github.r41r41.raceline.race.logic;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.Autopilot;
import io.github.r41r41.raceline.core.motion.Input;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.TrackMotion;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.track.Chain;
import io.github.r41r41.raceline.core.track.Track;

import java.util.function.BiPredicate;

/**
 * Where a racer who left the road is put back, and how their progress goes on from there. Knows the road and the gates only (no Minecraft).
 *
 * <p>The place is the last gate they passed, moved back to where the road is level enough to stand on and where a vehicle that starts
 * from standstill stays on the road (not at the foot of a loop, not right before a jump).
 */
public final class BackOnRoad {
    /** A place on the road: which road of the chain, the arc length on it, and the race progress there. */
    public record Spot(int link, String dimension, Track track, double s, double raceProgress) {}

    /** The road's normal must point up at least this much (about 25 degrees of tilt). (provisional) */
    static final double MIN_UP = 0.9;
    /** The search goes back in steps of this many blocks, this far at most. */
    static final double STEP = 4, LOOK_BACK = 400;
    /** From a good place the road is passable for this many blocks. (provisional) */
    static final double RUN = 120;
    /** At most this many places are tried out by driving. */
    static final int MAX_RUNS = 12;
    /** Same as the ride layer: an air phase lasts at most this long (counted in substeps). */
    static final int MAX_AIR = 300;
    /** Behind the line, for those who fell before they crossed it. */
    static final double GRID = 3;
    /** Keep this far from the ends of a road and from the portals between two roads. */
    static final double END_GAP = 2;

    private final Chain chain;
    private final GatePlan plan;

    public BackOnRoad(Chain chain, GatePlan plan) {
        this.chain = chain;
        this.plan = plan;
    }

    /** The place on the road at a race progress. */
    public Spot at(double raceProgress) {
        if (chain.multi()) {
            double[] l = chain.locate(plan.lineS + raceProgress);
            Chain.Link link = chain.links().get((int) l[0]);
            return new Spot((int) l[0], link.dimension(), link.track(), l[1], raceProgress);
        }
        Chain.Link only = chain.links().get(0);
        return new Spot(0, only.dimension(), only.track(), plan.arcOf(raceProgress), raceProgress);
    }

    /**
     * @param next   the gate the racer has to pass next
     * @param before how many gates further back than the last one passed (for those who fall again and again)
     */
    public Spot find(int next, int before, VehicleProfile profile) {
        double from = start(next, before);
        Spot level = null;
        int runs = 0;
        for (double p = from; p >= Math.max(0, from - LOOK_BACK) && runs < MAX_RUNS; p -= STEP) {
            Spot sp = at(p);
            if (!standable(sp)) continue;
            if (level == null) level = sp;
            if (drive(sp, profile, true) || drive(sp, profile, false)) return sp;
            runs++;
        }
        return level != null ? level : at(-GRID);
    }

    private double start(int next, int before) {
        int i = next - 1;
        while (i >= 0) {
            if (!plan.item(i).isRing() && before-- <= 0) return plan.absPos(i); // a ring may hang in the air
            i--;
        }
        return next <= 0 ? -GRID : 0;
    }

    private boolean standable(Spot sp) {
        Chain.Link l = chain.links().get(sp.link());
        if (!sp.track().closed()) {
            if (sp.s() < END_GAP || sp.s() > sp.track().length() - END_GAP) return false;
            if (chain.multi() && (sp.link() > 0 && sp.s() < l.entryS() + END_GAP || sp.s() > l.exitS() - END_GAP)) return false;
        }
        return sp.track().frameAt(sp.s()).n().y() >= MIN_UP;
    }

    /** Does a vehicle that starts here from standstill get on? {@code steady}: at the speed of the bots, else at full throttle. */
    private boolean drive(Spot sp, VehicleProfile profile, boolean steady) {
        MotionState st = MotionState.onTrack(sp.track(), sp.s(), 0, 0, 0, 0);
        double goal = sp.track().closed() ? RUN : Math.min(RUN, chain.links().get(sp.link()).exitS() - sp.s());
        for (int t = 0; t < 600; t++) {
            Input in = steady ? Pilot.drive(st, profile, Pilot.DEFAULT_SPEED) : new Input(1, Autopilot.steer(st, profile));
            TrackMotion.Event ev = TrackMotion.step(st, in, profile);
            if (ev == TrackMotion.Event.EXITED_END) return true;
            if (ev == TrackMotion.Event.EXITED_START || !st.onTrack && st.airTicks > MAX_AIR) return false;
            if (st.onTrack && st.progress() - sp.s() >= goal) return true;
        }
        return st.onTrack && st.progress() - sp.s() > 20; // a walker is slow
    }

    /**
     * Someone in the air: do they come down on their road, or go through a portal on the way?
     *
     * @param portal does the way from one point to the next lead through a portal?
     */
    public static boolean lands(MotionState now, VehicleProfile profile, BiPredicate<Vec3, Vec3> portal) {
        MotionState st = now.copy();
        while (!st.onTrack && st.airTicks <= MAX_AIR) {
            Vec3 from = st.pos;
            TrackMotion.step(st, Input.NONE, profile);
            if (!st.onTrack && portal.test(from, st.pos)) return true;
        }
        return st.onTrack;
    }

    /** Is this point on (or just above) one of the roads of the race? */
    public boolean onRoad(String dimension, Vec3 at) {
        for (Chain.Link l : chain.links()) {
            if (!l.dimension().equals(dimension)) continue;
            Track.Projection pr = l.track().nearest(at, 3);
            if (pr != null && Math.abs(pr.h()) <= 1 && Math.abs(pr.u()) <= l.track().frameAt(pr.s()).width() / 2 + 0.5) return true;
        }
        return false;
    }

    /**
     * The ride layer counts the distance from the start of the road whenever it takes somebody up again: the laps and the roads they have
     * behind them are lost. This is what has to be added to {@code raceProgress} (as the ride layer has it now) so that it goes on from {@code last}.
     */
    public double offset(double raceProgress, String trackId, double s, double last) {
        if (Double.isNaN(last) || Double.isNaN(raceProgress)) return 0;
        double there = raceProgress;
        if (chain.multi()) {
            double base = chain.origin();
            for (Chain.Link l : chain.links()) {
                if (l.track().id().equals(trackId)) {
                    there = base + s - l.entryS() - plan.lineS;
                    break;
                }
                base += l.span();
            }
        }
        if (plan.closed) there += Math.rint((last - there) / plan.lapLen) * plan.lapLen;
        return Math.abs(raceProgress - last) <= Math.abs(there - last) + 5 ? 0 : there - raceProgress;
    }
}
