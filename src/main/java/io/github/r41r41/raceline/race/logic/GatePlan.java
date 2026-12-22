package io.github.r41r41.raceline.race.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The sequence of gates one race goes through (pure arithmetic, no Minecraft types).
 *
 * <p>Distances are measured from the start line along the road ("race progress"; negative while still on the grid behind
 * the line). One lap is {@link #lapLen} long. Every lap has {@link #itemsPerLap()} gates: gate 0 is the start/finish line,
 * then path gates at equal spacing, and any free rings merged in by their lap position. Gate numbers run on across laps:
 * gate {@code i} is item {@code i % n} of lap {@code i / n}, and gate {@link #total()} (the line again at the end of the
 * last lap) is the finish.
 *
 * <ul>
 *   <li>Closed road: the line is at arc length 0, a lap is the road's length, the grid is behind it (arc length near the
 *       end; the ride layer's lap counter is still 0 there, so race progress = ride progress - road length).</li>
 *   <li>Open road: the line is at {@code lineS}, the finish is one block before the end, there is one lap.</li>
 * </ul>
 */
public final class GatePlan {
    /** A free gate: a disk (position, radius, facing) that has to be flown/driven through in the facing direction. */
    public record Ring(double x, double y, double z, double radius, double nx, double ny, double nz, double lapPos) {}

    /** One gate of a lap. {@code ring} is null for a path gate (passed by distance along the road). */
    public record Item(double lapPos, Ring ring) {
        public boolean isRing() { return ring != null; }
    }

    public final boolean closed;
    /** 複数の道をポータルでつないだ輪（chain）か。この時 closed = true で、trackLength は 1 周の長さ、lineS は輪の中の線の位置。 */
    public final boolean chainRing;
    public final double trackLength;
    public final double lineS;
    public final double lapLen;
    public final int laps;
    public final int gateCount;
    private final List<Item> lap = new ArrayList<>();

    public GatePlan(boolean closed, double trackLength, double lineS, int laps, int gateCount, List<Ring> rings) {
        this(closed, false, trackLength, lineS, laps, gateCount, rings);
    }

    /**
     * ポータルでつないだ輪。lap は続いた距離で 1 周 {@code ringLength}。線は、続いた距離（始まりの道の s = 0 が 0）で {@code lineS} の所。
     * 続いた距離は周回をまたいで増え続ける（道の側で巻き戻さない）ので、レースの進みは「続いた距離 - lineS」。
     */
    public static GatePlan chainRing(double ringLength, double lineS, int laps, int gateCount, List<Ring> rings) {
        return new GatePlan(true, true, ringLength, lineS, laps, gateCount, rings);
    }

    private GatePlan(boolean closed, boolean chainRing, double trackLength, double lineS, int laps, int gateCount, List<Ring> rings) {
        this.closed = closed;
        this.chainRing = chainRing;
        this.trackLength = trackLength;
        this.lineS = closed && !chainRing ? 0 : lineS;
        this.laps = closed ? Math.max(1, laps) : 1;
        this.lapLen = closed ? trackLength : Math.max(10, trackLength - lineS - 1.0);
        this.gateCount = Math.max(1, gateCount);
        for (int k = 0; k < this.gateCount; k++) lap.add(new Item(k * lapLen / this.gateCount, null));
        if (rings != null) {
            for (Ring r : rings) {
                double p = Math.max(0.5, Math.min(lapLen - 0.5, r.lapPos()));
                lap.add(new Item(p, new Ring(r.x(), r.y(), r.z(), r.radius(), r.nx(), r.ny(), r.nz(), p)));
            }
        }
        lap.sort(Comparator.comparingDouble(Item::lapPos));
    }

    /** "Every 50 m", at least 2 and at most 40 gates per lap. */
    public static int defaultGateCount(double lapLen) {
        return (int) Math.max(2, Math.min(40, Math.floor(lapLen / 50.0)));
    }

    public int itemsPerLap() { return lap.size(); }

    /** Index of the finish gate. */
    public int total() { return laps * lap.size(); }

    public Item item(int i) { return lap.get(i % lap.size()); }

    /** Race progress at which gate i sits (path gates), or where a ring is attached along the road. */
    public double absPos(int i) { return (double) (i / lap.size()) * lapLen + item(i).lapPos(); }

    /** The ride layer's progress value that is race progress 0. */
    public double base() { return closed && !chainRing ? trackLength : lineS; }

    public double raceProgress(double rideProgress) { return rideProgress - base(); }

    /** Arc length on the road of a gate at lap position p. */
    public double arcOf(double lapPos) {
        double s = lineS + lapPos;
        if (!closed || chainRing) return s;
        return s - trackLength * Math.floor(s / trackLength);
    }

    public int lapOf(int gateIndex) { return gateIndex / lap.size(); }

    public boolean isLine(int gateIndex) { return gateIndex % lap.size() == 0; }

    // ---------------------------------------------------------------- crossing tests

    /** Did race progress go from before to after across {@code pos} (forward only)? Returns the fraction in (0,1], or -1. */
    public static double crossFraction(double before, double after, double pos) {
        if (Double.isNaN(before) || Double.isNaN(after) || !(after > before)) return -1;
        if (before < pos && pos <= after) return (pos - before) / (after - before);
        return -1;
    }

    /** Did the segment p0 to p1 pass through the ring's disk in its facing direction? Returns the fraction, or -1. */
    public static double ringFraction(Ring r, double[] p0, double[] p1) {
        if (p0 == null || p1 == null) return -1;
        double d0 = (p0[0] - r.x()) * r.nx() + (p0[1] - r.y()) * r.ny() + (p0[2] - r.z()) * r.nz();
        double d1 = (p1[0] - r.x()) * r.nx() + (p1[1] - r.y()) * r.ny() + (p1[2] - r.z()) * r.nz();
        if (!(d0 < 0 && d1 >= 0)) return -1;
        double f = -d0 / (d1 - d0);
        double qx = p0[0] + (p1[0] - p0[0]) * f - r.x();
        double qy = p0[1] + (p1[1] - p0[1]) * f - r.y();
        double qz = p0[2] + (p1[2] - p0[2]) * f - r.z();
        return Math.sqrt(qx * qx + qy * qy + qz * qz) <= r.radius() ? f : -1;
    }
}
