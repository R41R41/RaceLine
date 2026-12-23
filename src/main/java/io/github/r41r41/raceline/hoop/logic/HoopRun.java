package io.github.r41r41.raceline.hoop.logic;

import java.util.ArrayList;
import java.util.List;

/**
 * One attempt of one player at one course (pure arithmetic, no Minecraft types). Times are milliseconds on the server's tick clock.
 *
 * <p>The clock starts at the first hoop, or at GO after a countdown. A time course ends with the last hoop. In a score course the hoops come back
 * when all of them were passed, until the time is up.
 */
public final class HoopRun {
    /** Right after the hoops of a score course came back, the hoop just passed has to be left for this long (or it could be farmed by standing in it). */
    static final double AGAIN_MS = 1000;

    public final HoopCourse course;
    /** When the clock started. */
    public final double startMs;
    /** Started by a countdown, not by the first hoop. */
    public final boolean go;

    private final boolean[] passed;
    /** Passed in this round. */
    private int count;
    private int rounds;
    private int total;
    private int bullseyes;
    private int score;
    private int last = -1;
    private double firstMs = -1;
    private double lastMs;
    private boolean over;
    /** Time from the first hoop to each hoop passed after it, in the order they were passed. */
    private final List<Integer> splits = new ArrayList<>();

    public HoopRun(HoopCourse course, double startMs, boolean go) {
        this.course = course;
        this.startMs = startMs;
        this.go = go;
        this.lastMs = startMs;
        this.passed = new boolean[course.size()];
    }

    /** @param points what it brought (0 in a time course) */
    public record Pass(int index, int points, boolean bullseye) {}

    public boolean over() { return over; }

    public int count() { return count; }

    public int rounds() { return rounds; }

    public int total() { return total; }

    public int bullseyes() { return bullseyes; }

    public int score() { return score; }

    public boolean passed(int i) { return passed[i]; }

    /** When the last hoop was passed (the start before the first one). */
    public double lastMs() { return lastMs; }

    public List<Integer> splits() { return List.copyOf(splits); }

    /** From the start (first hoop or GO) to the last hoop passed. */
    public int elapsedMs() { return (int) Math.round(lastMs - startMs); }

    /** From the first hoop to the last hoop passed: what goes into the records, so that a run after a countdown compares with the others. */
    public int recordMs() { return firstMs < 0 ? 0 : (int) Math.round(lastMs - firstMs); }

    /** What the clock on the screen counts from: the first hoop in a time course (GO before that), the start in a score course. */
    public double clockMs() { return course.mode() == HoopCourse.Mode.TIME && firstMs >= 0 ? firstMs : startMs; }

    /** The hoop to go for: the first one not passed yet after the last one passed (starting over from number 1 at the end). -1 when over. */
    public int next() {
        if (over) return -1;
        int n = passed.length;
        for (int k = 1; k <= n; k++) {
            int i = Math.floorMod(last + k, n);
            if (!passed[i]) return i;
        }
        return -1;
    }

    /** Would hoop i count now? */
    public boolean counts(int i, double ms) {
        if (over || ms < startMs || timeUp(ms) || passed[i]) return false;
        if (i == last && ms - lastMs < AGAIN_MS) return false;
        return !course.ordered() || i == next();
    }

    /** The player went through hoop i. Null if it does not count. */
    public Pass pass(int i, double ms, boolean bullseye) {
        if (!counts(i, ms)) return null;
        boolean scoring = course.mode() == HoopCourse.Mode.SCORE;
        int gained = scoring ? course.hoops().get(i).points() * (bullseye ? 2 : 1) : 0;
        passed[i] = true;
        last = i;
        count++;
        total++;
        score += gained;
        if (bullseye) bullseyes++;
        if (firstMs < 0) firstMs = ms;
        lastMs = ms;
        splits.add(recordMs());
        if (count == passed.length) {
            if (!scoring || course.seconds() == 0) over = true;
            else {
                rounds++;
                count = 0;
                java.util.Arrays.fill(passed, false);
            }
        }
        return new Pass(i, gained, bullseye);
    }

    public boolean limited() { return course.mode() == HoopCourse.Mode.SCORE && course.seconds() > 0; }

    public boolean timeUp(double ms) { return limited() && ms >= startMs + course.seconds() * 1000.0; }

    /** Ends a score run whose time is up. True once. */
    public boolean endIfTimeUp(double ms) {
        if (over || !timeUp(ms)) return false;
        over = true;
        return true;
    }

    /** All hoops passed (time course), or the points counted (score course)? Only then the result is worth keeping. */
    public boolean complete() { return over && (course.mode() == HoopCourse.Mode.TIME ? count == passed.length : total > 0); }
}
