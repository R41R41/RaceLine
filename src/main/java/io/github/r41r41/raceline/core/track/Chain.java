package io.github.r41r41.raceline.core.track;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * ポータル経由の接合でつながった、道の連なり（Minecraft に頼らない）。レースの 1 周が、複数の道にまたがる時に使う。
 *
 * <p>始まりの道から、ポータル経由の接合（{@link Track.Junction#viaPortal()}）を順にたどる。始まりの道へ戻れば輪（ring）、
 * 向こうの道が無い・たどった道へ戻れば開いた連なり。各道に「入る s」と「出る s」を持つ。
 * 続いた距離（{@link io.github.r41r41.raceline.core.motion.MotionState#progress()}）は、始まりの道の s = 0 を 0 として数える。
 *
 * <p>開いた道だけをつなぐ（閉じた周回の道は、つないでも 1 本の連なりとして扱う）。
 */
public final class Chain {

    /** 連なりの 1 本。dimension はその道があるディメンション。 */
    public record Link(String dimension, Track track, double entryS, double exitS) {
        public double span() { return exitS - entryS; }
    }

    private final List<Link> links;
    private final boolean ring;

    private Chain(List<Link> links, boolean ring) {
        this.links = List.copyOf(links);
        this.ring = ring;
    }

    public List<Link> links() { return links; }

    /** 始まりの道へ戻る輪か。 */
    public boolean ring() { return ring; }

    /** 2 本以上つながっているか。 */
    public boolean multi() { return links.size() > 1 || ring; }

    public boolean contains(String trackId) {
        for (Link l : links) if (l.track().id().equals(trackId)) return true;
        return false;
    }

    /**
     * 続いた距離で、連なりを 1 周（輪）する長さ。開いた連なりでは、最後の道の終わりまでの距離（始まりの道の s = 0 から）。
     */
    public double length() {
        double sum = 0;
        for (Link l : links) sum += l.span();
        return sum;
    }

    /** 連なりの入口（輪なら始まりの道に戻って入る s、開いた連なりなら 0）。続いた距離はここから 1 周する。 */
    public double origin() { return links.get(0).entryS(); }

    /**
     * 続いた距離 p（始まりの道の s = 0 が 0）が、連なりの中のどの道のどの s か。{道の番号, s}。
     * 輪は 1 周ごとに巻く。開いた連なりは両端へ丸める。
     */
    public double[] locate(double p) {
        double len = length();
        double q = p - origin();
        q = ring ? q - len * Math.floor(q / len) : Math.max(0, Math.min(len, q));
        double base = 0;
        for (int i = 0; i < links.size(); i++) {
            Link l = links.get(i);
            if (q <= base + l.span() + 1e-9 || i == links.size() - 1) {
                return new double[]{i, l.entryS() + Math.max(0, Math.min(l.span(), q - base))};
            }
            base += l.span();
        }
        return new double[]{0, 0};
    }

    /**
     * 始まりの道から連なりを作る。lookup(dimension, trackId) は道を返す（無ければ null）。
     * 開いた道だけをたどる。ポータル経由の接合が無ければ 1 本だけの連なり。
     */
    public static Chain resolve(String dimension, Track start, BiFunction<String, String, Track> lookup) {
        List<Link> out = new ArrayList<>();
        if (start.closed()) {
            out.add(new Link(dimension, start, 0, start.length()));
            return new Chain(out, false);
        }
        Set<String> seen = new HashSet<>();
        String dim = dimension;
        Track cur = start;
        double entry = 0;
        boolean ring = false;
        double ringEntry = 0;
        while (true) {
            seen.add(dim + "|" + cur.id());
            Track.Junction next = firstPortalJunction(cur, entry);
            Track nt = next == null ? null : lookup.apply(next.targetDimension() != null ? next.targetDimension() : dim, next.targetTrack());
            if (nt == null || nt.closed()) {
                out.add(new Link(dim, cur, entry, cur.length()));
                break;
            }
            String ndim = next.targetDimension() != null ? next.targetDimension() : dim;
            out.add(new Link(dim, cur, entry, next.s()));
            if (ndim.equals(dimension) && nt.id().equals(start.id())) {
                ring = true;
                ringEntry = next.targetS();
                break;
            }
            if (seen.contains(ndim + "|" + nt.id())) break; // 始まりに戻らない輪は作らない
            dim = ndim;
            cur = nt;
            entry = next.targetS();
        }
        if (ring) {
            Link first = out.get(0);
            out.set(0, new Link(first.dimension(), first.track(), ringEntry, first.exitS()));
        }
        return new Chain(out, ring);
    }

    /** entry より先（s がより大きい）にある、いちばん手前のポータル経由の接合。 */
    private static Track.Junction firstPortalJunction(Track t, double entry) {
        Track.Junction best = null;
        for (Track.Junction j : t.junctions()) {
            if (!j.viaPortal() || j.s() <= entry) continue;
            if (best == null || j.s() < best.s()) best = j;
        }
        return best;
    }
}
