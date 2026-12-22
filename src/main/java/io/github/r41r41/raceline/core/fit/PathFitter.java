package io.github.r41r41.raceline.core.fit;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;

import java.util.ArrayList;
import java.util.List;

/**
 * 走った線（座標の列）から道を作る。Douglas–Peucker で間引き、残った点を自動ハンドル（Catmull-Rom 相当）でつなぐ。
 * 間引いた後、点の間が maxSegment を超える所は、元の点から真ん中あたりを足し戻す（長い直線でハンドルが伸びすぎない）。
 */
public final class PathFitter {
    private PathFitter() {}

    /** 間引いた後に残す元の点の番号（先頭と末尾は必ず残る）。 */
    public static List<Integer> simplify(List<Vec3> pts, double tolerance) {
        int n = pts.size();
        boolean[] keep = new boolean[n];
        if (n == 0) return List.of();
        keep[0] = true;
        keep[n - 1] = true;
        int[] stack = new int[2 * n + 2];
        int sp = 0;
        stack[sp++] = 0;
        stack[sp++] = n - 1;
        while (sp > 0) {
            int b = stack[--sp], a = stack[--sp];
            double best = -1;
            int bi = -1;
            for (int i = a + 1; i < b; i++) {
                double d = distToSegment(pts.get(i), pts.get(a), pts.get(b));
                if (d > best) { best = d; bi = i; }
            }
            if (bi >= 0 && best > tolerance) {
                keep[bi] = true;
                stack[sp++] = a;
                stack[sp++] = bi;
                stack[sp++] = bi;
                stack[sp++] = b;
            }
        }
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < n; i++) if (keep[i]) out.add(i);
        return out;
    }

    /**
     * @param ups 各点の「上」（null なら世界の上）。走った時の乗り物の上向きなどを渡せる。
     * @param closed 閉じた周回にするなら、最後の点を最初の点につなぐ（最後が最初と同じ位置なら重ねて 1 つにする）。
     */
    public static Track fromPath(String id, List<Vec3> pts, List<Vec3> ups, double tolerance, double maxSegment,
                                 double width, SurfaceType surface, boolean closed) {
        if (pts.size() < 2) throw new IllegalArgumentException("点が 2 つ以上いる");
        List<Vec3> work = new ArrayList<>(pts);
        List<Vec3> wupMaybe = ups == null ? null : new ArrayList<>(ups);
        if (closed && work.get(0).distance(work.get(work.size() - 1)) < 1e-6) {
            work.remove(work.size() - 1);
            if (wupMaybe != null) wupMaybe.remove(wupMaybe.size() - 1);
        }
        List<Vec3> loopPts = new ArrayList<>(work);
        if (closed) loopPts.add(work.get(0)); // 閉じる区間も間引きの対象に入れる
        List<Integer> kept = simplify(loopPts, tolerance);
        // 長い区間を割る
        double[] cum = new double[loopPts.size()];
        for (int i = 1; i < cum.length; i++) cum[i] = cum[i - 1] + loopPts.get(i).distance(loopPts.get(i - 1));
        List<Integer> idx = new ArrayList<>();
        for (int k = 0; k < kept.size(); k++) {
            idx.add(kept.get(k));
            if (k + 1 < kept.size()) split(cum, kept.get(k), kept.get(k + 1), maxSegment, idx);
        }
        if (closed) idx.remove(idx.size() - 1); // 最後は最初と同じ点
        List<Track.Node> nodes = new ArrayList<>();
        Vec3 last = null;
        for (int i : idx) {
            Vec3 p = loopPts.get(i);
            if (last != null && p.distance(last) < 1e-3) continue;
            Vec3 up = (wupMaybe != null && i < wupMaybe.size()) ? wupMaybe.get(i) : Vec3.Y;
            nodes.add(Track.Node.auto(p, up, width, surface));
            last = p;
        }
        return new Track(id, closed, nodes, List.of());
    }

    private static void split(double[] cum, int a, int b, double maxSegment, List<Integer> out) {
        if (b - a < 2 || cum[b] - cum[a] <= maxSegment) return;
        double mid = 0.5 * (cum[a] + cum[b]);
        int m = a + 1;
        for (int i = a + 1; i < b; i++) if (Math.abs(cum[i] - mid) < Math.abs(cum[m] - mid)) m = i;
        split(cum, a, m, maxSegment, out);
        out.add(m);
        split(cum, m, b, maxSegment, out);
    }

    private static double distToSegment(Vec3 p, Vec3 a, Vec3 b) {
        Vec3 ab = b.sub(a);
        double l2 = ab.lengthSq();
        if (l2 < 1e-18) return p.distance(a);
        double t = Math.max(0, Math.min(1, p.sub(a).dot(ab) / l2));
        return p.distance(a.add(ab.scale(t)));
    }
}
