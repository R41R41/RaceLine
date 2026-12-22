package io.github.r41r41.raceline.race.logic;

import java.util.ArrayList;
import java.util.List;

/**
 * One racer's progress through a {@link GatePlan} (pure logic). Fed once per tick with the racer's race progress and world
 * position; keeps the gate times, lap times, and works out the order.
 *
 * <p>Times are in ticks since GO as doubles (a gate pass is placed inside the tick by interpolation).
 * Rules: gates must be passed in order; passing a later path gate while the next one was missed marks the race invalid
 * ("gate"); going backwards over a gate does not count.
 */
public final class RacerProgress {
    public interface Events {
        default void gatePassed(int index, double tick) {}
        default void lapDone(int lap, double ticks, boolean valid) {}
        default void finished(double tick) {}
    }

    public final GatePlan plan;
    private final double[] passTick;
    private final int total;
    private final int n;

    public int next;
    public boolean finished;
    public double finishTick = Double.NaN;
    /** The race itself is void (gate missed, false start): ranked last and never recorded. */
    public boolean invalid;
    public String invalidReason = "";
    /** The current lap is void (too fast, ...): its time does not count for best lap / records / ghost. */
    public boolean lapInvalid;

    public double lapStartTick = Double.NaN;
    public double lastSectionTicks = Double.NaN;
    public double sectionStartTick = 0;
    public double bestLapTicks = Double.NaN;
    public double lastLapTicks = Double.NaN;
    public final List<Double> lapTicks = new ArrayList<>();
    public final List<Boolean> lapValid = new ArrayList<>();

    private double lastProg = Double.NaN;
    private double[] lastPos;

    public RacerProgress(GatePlan plan) {
        this.plan = plan;
        this.total = plan.total();
        this.n = plan.itemsPerLap();
        this.passTick = new double[total + 1];
        java.util.Arrays.fill(passTick, Double.NaN);
    }

    public double passTick(int i) { return i >= 0 && i <= total ? passTick[i] : Double.NaN; }

    public double lastRaceProgress() { return lastProg; }

    /** The world position jumped on purpose (a portal): do not read the next step as a move from the old place (free rings are tested by the segment). */
    public void resetPosition() { lastPos = null; }

    /** The racer was put back on the road at this race progress: what comes next is counted from here (the gates they have passed stay passed). */
    public void movedTo(double raceProgress) {
        lastProg = raceProgress;
        lastPos = null;
    }

    /** The lap number (1-based) the racer is in; 0 before the first line crossing. */
    public int currentLap() {
        if (finished) return plan.laps;
        if (next == 0) return 0;
        return Math.min(plan.laps, (next - 1) / n + 1);
    }

    /**
     * @param nowTick   ticks since GO at the end of this tick
     * @param raceProg  race progress now, or NaN if the racer is not on the road
     * @param pos       world position now (x, y, z)
     */
    public void update(double nowTick, double raceProg, double[] pos, Events ev) {
        double before = lastProg;
        double[] p0 = lastPos;
        if (!finished) {
            boolean moved = true;
            while (moved && !finished) {
                moved = false;
                // 1. the next gate in order
                if (next <= total) {
                    GatePlan.Item it = plan.item(next);
                    double f = it.isRing() ? GatePlan.ringFraction(it.ring(), p0, pos) : GatePlan.crossFraction(before, raceProg, plan.absPos(next));
                    if (f >= 0) {
                        pass(next, nowTick - 1 + f, ev);
                        moved = true;
                    }
                }
                if (moved) continue;
                // 2. skipped gates: a later path gate got crossed while the next one was not
                int lim = Math.min(total, next + n);
                for (int j = next + 1; j <= lim; j++) {
                    if (plan.item(j).isRing()) continue;
                    double f = GatePlan.crossFraction(before, raceProg, plan.absPos(j));
                    if (f >= 0) {
                        markInvalid("gate");
                        double t = nowTick - 1 + f;
                        while (next <= j && !finished) pass(next, t, ev);
                        moved = true;
                        break;
                    }
                }
            }
        }
        if (!Double.isNaN(raceProg)) lastProg = raceProg;
        lastPos = pos == null ? lastPos : pos.clone();
    }

    private void pass(int i, double t, Events ev) {
        passTick[i] = t;
        lastSectionTicks = t - (i == 0 ? 0 : Double.isNaN(passTick[i - 1]) ? 0 : passTick[i - 1]);
        sectionStartTick = t;
        if (ev != null) ev.gatePassed(i, t);
        if (plan.isLine(i)) {
            if (i > 0) {
                double prev = passTick[i - n];
                double ticks = t - (Double.isNaN(prev) ? t : prev);
                boolean valid = !lapInvalid && !Double.isNaN(prev);
                lapTicks.add(ticks);
                lapValid.add(valid);
                lastLapTicks = ticks;
                if (valid && (Double.isNaN(bestLapTicks) || ticks < bestLapTicks)) bestLapTicks = ticks;
                if (ev != null) ev.lapDone(i / n, ticks, valid);
            }
            lapStartTick = t;
            lapInvalid = false;
        }
        next = i + 1;
        if (i == total) {
            finished = true;
            finishTick = t;
            if (ev != null) ev.finished(t);
        }
    }

    public void markInvalid(String reason) {
        if (!invalid) {
            invalid = true;
            invalidReason = reason;
        }
    }

    /** Distance to the next gate (along the road for a path gate, straight for a ring); 0 if unknown. */
    public double distToNext() {
        if (finished || next > total) return 0;
        GatePlan.Item it = plan.item(next);
        if (it.isRing()) {
            if (lastPos == null) return 0;
            GatePlan.Ring r = it.ring();
            double dx = lastPos[0] - r.x(), dy = lastPos[1] - r.y(), dz = lastPos[2] - r.z();
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
        if (Double.isNaN(lastProg)) return 0;
        return Math.max(0, plan.absPos(next) - lastProg);
    }

    /**
     * Time (ticks) this racer is behind {@code ahead}: at the last gate we passed, how much later we passed it than the one ahead did.
     * (Not "now minus their pass time": that also contains the time since we passed the gate, up to a whole gate spacing, and so
     * was 1-2 s off for two boats side by side; found in the two-player run. Updates at each gate; the same gate for both
     * directions, so the lead of the first over the second equals the deficit of the second behind the first.)
     */
    public double gapBehind(RacerProgress ahead) {
        if (next <= 0) return Double.NaN;
        double t = ahead.passTick(next - 1), mine = passTick(next - 1);
        if (Double.isNaN(t) || Double.isNaN(mine)) return Double.NaN;
        return Math.max(0, mine - t);
    }

    /** Order: finishers by time, then those still racing (more gates, less distance to the next), then the void ones. */
    public static int compare(RacerProgress a, RacerProgress b) {
        int ca = cls(a), cb = cls(b);
        if (ca != cb) return Integer.compare(ca, cb);
        if (a.finished && b.finished) return Double.compare(a.finishTick, b.finishTick);
        if (a.next != b.next) return Integer.compare(b.next, a.next);
        return Double.compare(a.distToNext(), b.distToNext());
    }

    private static int cls(RacerProgress r) {
        if (r.invalid) return 2;
        return r.finished ? 0 : 1;
    }
}
