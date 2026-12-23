package io.github.r41r41.raceline.hoop.logic;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A named set of hoops and how it is played. Never changed in place.
 *
 * @param mode    {@link Mode#TIME}: the time until all hoops are passed. {@link Mode#SCORE}: the points collected before the time is up.
 * @param ordered only the next hoop (by number) counts; otherwise any hoop that was not passed yet
 * @param seconds the time limit of a score course; 0 = none (it ends when every hoop was passed once)
 */
public record HoopCourse(String id, Mode mode, boolean ordered, int seconds, List<Hoop> hoops) {
    public enum Mode { TIME, SCORE }

    public static final int MAX_HOOPS = 256, MAX_SECONDS = 3600, DEFAULT_SECONDS = 60;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_\\-]{0,47}");

    public HoopCourse {
        hoops = List.copyOf(hoops);
        seconds = Math.max(0, Math.min(MAX_SECONDS, seconds));
    }

    public static boolean validId(String id) { return id != null && ID.matcher(id).matches(); }

    public static HoopCourse empty(String id) { return new HoopCourse(id, Mode.TIME, false, DEFAULT_SECONDS, List.of()); }

    public int size() { return hoops.size(); }

    /** Can it be played? A time needs a first and a last hoop. */
    public boolean playable() { return hoops.size() >= (mode == Mode.TIME ? 2 : 1); }

    /**
     * What the records belong to: two courses with the same revision are the same challenge. Moving, resizing or adding a hoop, or changing the
     * rules, starts a new table (the old one is found again when the change is undone). The name does not matter.
     */
    public String revision() {
        long h = 1125899906842597L;
        h = 31 * h + mode.ordinal();
        h = 31 * h + (ordered ? 1 : 0);
        h = 31 * h + (mode == Mode.SCORE ? seconds : 0);
        for (Hoop p : hoops) {
            h = 31 * h + p.dimension().hashCode();
            h = 31 * h + Math.round(p.pos().x() * 100);
            h = 31 * h + Math.round(p.pos().y() * 100);
            h = 31 * h + Math.round(p.pos().z() * 100);
            h = 31 * h + Math.round(p.radius() * 100);
            h = 31 * h + Math.round(p.normal().x() * 1000);
            h = 31 * h + Math.round(p.normal().y() * 1000);
            h = 31 * h + Math.round(p.normal().z() * 1000);
            if (mode == Mode.SCORE) h = 31 * h + p.points();
        }
        return Long.toHexString(h);
    }

    public HoopCourse withId(String v) { return new HoopCourse(v, mode, ordered, seconds, hoops); }

    public HoopCourse withMode(Mode v) { return new HoopCourse(id, v, ordered, seconds, hoops); }

    public HoopCourse withOrdered(boolean v) { return new HoopCourse(id, mode, v, seconds, hoops); }

    public HoopCourse withSeconds(int v) { return new HoopCourse(id, mode, ordered, v, hoops); }

    public HoopCourse withHoops(List<Hoop> v) { return new HoopCourse(id, mode, ordered, seconds, v); }

    /** A hoop put in at this place of the order (the end if out of range). */
    public HoopCourse insert(int at, Hoop h) {
        List<Hoop> l = new ArrayList<>(hoops);
        l.add(at < 0 || at > l.size() ? l.size() : at, h);
        return withHoops(l);
    }

    public HoopCourse set(int i, Hoop h) {
        List<Hoop> l = new ArrayList<>(hoops);
        l.set(i, h);
        return withHoops(l);
    }

    public HoopCourse remove(int i) {
        List<Hoop> l = new ArrayList<>(hoops);
        l.remove(i);
        return withHoops(l);
    }
}
