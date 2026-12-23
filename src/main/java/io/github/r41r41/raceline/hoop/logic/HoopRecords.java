package io.github.r41r41.raceline.hoop.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The table of the best runs of one course: one entry per player, best first (pure, no files). */
public final class HoopRecords {
    private HoopRecords() {}

    public static final int TOP = 10;
    /** Entries of earlier revisions that are kept, in case a change to the course is undone. */
    static final int KEEP_OLD = 60;

    /**
     * @param revision {@link HoopCourse#revision()} at the time of the run
     * @param value    milliseconds (time course) or points (score course)
     * @param ms       time from the first to the last hoop (breaks ties of points: faster is better)
     * @param how      what the player moved with: elytra, walk, boat, ...
     */
    public record Entry(String revision, String name, String uuid, int value, int ms, String how, String date, List<Integer> splits) {
        public Entry { splits = List.copyOf(splits); }
    }

    /** The new list and the 1-based place of the entry (0: not better than the player's own best, or not among the first {@link #TOP}). */
    public record Added(List<Entry> entries, int place) {}

    public static Comparator<Entry> order(HoopCourse.Mode mode) {
        return mode == HoopCourse.Mode.TIME ? Comparator.comparingInt(Entry::value)
                : Comparator.comparingInt((Entry e) -> -e.value()).thenComparingInt(Entry::ms);
    }

    /** The table of the course as it is now. */
    public static List<Entry> table(List<Entry> all, HoopCourse c) {
        String rev = c.revision();
        List<Entry> out = new ArrayList<>();
        for (Entry e : all) if (e.revision().equals(rev)) out.add(e);
        out.sort(order(c.mode()));
        Set<String> seen = new HashSet<>();
        out.removeIf(e -> !seen.add(e.uuid()));
        return out;
    }

    /** Both lists in one, without what is in both (a course that gets a name back finds its earlier records there). */
    public static List<Entry> merge(List<Entry> a, List<Entry> b) {
        Set<Entry> all = new LinkedHashSet<>(a);
        all.addAll(b);
        return new ArrayList<>(all);
    }

    public static Entry best(List<Entry> all, HoopCourse c, String uuid) {
        for (Entry e : table(all, c)) if (e.uuid().equals(uuid)) return e;
        return null;
    }

    public static Added add(List<Entry> all, HoopCourse c, Entry e) {
        Entry own = best(all, c, e.uuid());
        if (own != null && order(c.mode()).compare(own, e) <= 0) return new Added(all, 0);
        List<Entry> table = new ArrayList<>(table(all, c));
        table.remove(own);
        table.add(e);
        table.sort(order(c.mode()));
        while (table.size() > TOP) table.remove(table.size() - 1);
        int place = table.indexOf(e) + 1;
        if (place == 0) return new Added(all, 0);
        List<Entry> old = new ArrayList<>();
        for (Entry x : all) if (!x.revision().equals(e.revision())) old.add(x);
        if (old.size() > KEEP_OLD) old = old.subList(old.size() - KEEP_OLD, old.size());
        List<Entry> out = new ArrayList<>(old);
        out.addAll(table);
        return new Added(out, place);
    }
}
