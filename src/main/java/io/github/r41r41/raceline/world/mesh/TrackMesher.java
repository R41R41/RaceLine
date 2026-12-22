package io.github.r41r41.raceline.world.mesh;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * {@link Track} から {@link TrackMesh} を作る（Minecraft に頼らない。どのスレッドでもよい）。
 *
 * <ul>
 *   <li>断面は、曲がり・ひねりが大きいほど細かく（0.4〜1.0 ブロック）。点（node）の位置には必ず断面を置く（路面が点で切り替わるため）。</li>
 *   <li>帯は厚み {@link #THICKNESS} の板。表（上）と裏（下）の両面を張るので、逆さでも下から見える。</li>
 *   <li>両端に低い縁（高さ {@link #KERB_H}、幅 {@link #KERB_W}）を付ける。</li>
 *   <li>横は約 1 ブロックごとに分ける（貼る絵が 1 ブロック = 1 枚の大きさになる）。</li>
 * </ul>
 */
public final class TrackMesher {
    public static final double THICKNESS = 0.12;
    public static final double KERB_H = 0.30;
    public static final double KERB_W = 0.25;
    /** 壁のある側の縁の高さ（core の当たりの高さと同じ）。 */
    public static final double WALL_H = io.github.r41r41.raceline.core.motion.TrackMotion.WALL_HEIGHT;
    /** 壁のある側の縁の幅。 */
    public static final double WALL_W = 0.4;
    static final double MIN_DS = 0.4, MAX_DS = 1.0;
    /** 1 つの区間の長さの目安。 */
    static final double SECTION_LEN = 20.0;
    private static final int COLOR_TOP = 0xFFFFFFFF;
    private static final int COLOR_BOTTOM = 0xFFC8C8C8;
    /** 縁の赤白の縞（絵は白いコンクリートで、色は頂点の色）。1 本の長さ。 */
    static final double STRIPE_LEN = 1.5;
    static final int STRIPE_RED = 0xFFD8403A, STRIPE_WHITE = 0xFFF2F2F2;
    private static final int COLOR_WALL = 0xFFFFFFFF;
    /** 支柱の間隔の目安（弧長）。 */
    static final double SUPPORT_SPACING = 6.0;
    static final double SUPPORT_HALF = 0.28;

    private TrackMesher() {}

    public static TrackMesh build(Track track) {
        // 1. 断面の弧長を決める
        List<Double> arcs = new ArrayList<>();
        int segs = track.segmentCount();
        int nextNode = 1;
        double L = track.length();
        double s = 0;
        arcs.add(0.0);
        while (s < L - 1e-9) {
            Frame f = track.frameAt(s);
            double ds = MAX_DS;
            double c = f.curvature();
            if (c > 1e-6) ds = Math.min(ds, 0.14 / c);
            double tw = Math.abs(f.tau());
            if (tw > 1e-6) ds = Math.min(ds, 0.12 / tw);
            ds = Math.max(MIN_DS, ds);
            double next = s + ds;
            while (nextNode <= segs && track.nodeArc(nextNode) <= s + 1e-9) nextNode++;
            if (nextNode <= segs) {
                double nb = track.nodeArc(nextNode);
                if (next >= nb - 0.3 * ds) next = nb; // 点の位置へ寄せる（路面の切り替え位置を正確にする）
            }
            if (next > L - 0.3 * MIN_DS) next = L;
            arcs.add(next);
            s = next;
        }
        int n = arcs.size();
        Frame[] fr = new Frame[n];
        double[] stX = new double[n], stY = new double[n], stZ = new double[n];
        double[] nx = new double[n], ny = new double[n], nz = new double[n];
        for (int i = 0; i < n; i++) {
            // 端（弧長 L）は閉じた道だと wrap で 0 に戻るので、直前から少し戻した所を使う
            double a = arcs.get(i);
            Frame f = (track.closed() && i == n - 1) ? track.frameAt(L - 1e-7) : track.frameAt(a);
            fr[i] = f;
            stX[i] = f.pos().x(); stY[i] = f.pos().y(); stZ[i] = f.pos().z();
            nx[i] = f.n().x(); ny[i] = f.n().y(); nz[i] = f.n().z();
        }

        // 2. 区間に分ける
        List<TrackMesh.Section> sections = new ArrayList<>();
        int a = 0;
        while (a < n - 1) {
            int b = a + 1;
            while (b < n - 1 && arcs.get(b) - arcs.get(a) < SECTION_LEN) b++;
            sections.add(buildSection(track, fr, arcs, a, b));
            a = b;
        }
        return new TrackMesh(track, stX, stY, stZ, nx, ny, nz, sections.toArray(new TrackMesh.Section[0]),
                planSupports(track, arcs, fr));
    }

    private static int stripeColor(double s) {
        return ((int) Math.floor(s / STRIPE_LEN) & 1) == 0 ? STRIPE_RED : STRIPE_WHITE;
    }

    private static TrackMesh.Section buildSection(Track track, Frame[] fr, List<Double> arcs, int a, int b) {
        Vec3 o = fr[a].pos();
        MeshBuilder mb = new MeshBuilder(o);
        for (int i = a; i < b; i++) {
            Frame f0 = fr[i], f1 = fr[i + 1];
            double s0 = arcs.get(i), s1 = arcs.get(i + 1);
            double len = s1 - s0;
            if (len < 1e-9) continue;
            // 路面はこの区間の中央の点で決める（路面は点ごとに一定）
            double mid = 0.5 * (s0 + s1);
            Frame fm = track.frameAt(mid);
            SurfaceType surface = fm.surface();
            int[] stn = {i, i, i + 1, i + 1};
            Vec3 nTop = f0.n().add(f1.n());

            double w0 = f0.width() / 2, w1 = f1.width() / 2;
            int cols = Math.max(1, (int) Math.round(Math.max(w0, w1) * 2));
            for (int c = 0; c < cols; c++) {
                double t0 = (double) c / cols, t1 = (double) (c + 1) / cols;
                double ua0 = -w0 + 2 * w0 * t0, ua1 = -w0 + 2 * w0 * t1; // 断面 i
                double ub0 = -w1 + 2 * w1 * t0, ub1 = -w1 + 2 * w1 * t1; // 断面 i+1
                // 絵は道の横の位置（u）と弧長（s）にそのまま合わせる: 1 ブロック = 絵 1 枚で、面の継ぎ目に関係なく続く
                float[] uvTop = {(float) ua0, (float) s0, (float) ua1, (float) s0, (float) ub1, (float) s1, (float) ub0, (float) s1};
                mb.quad(surface, TrackMesh.Part.ROAD,
                        new Vec3[]{f0.at(ua0, 0), f0.at(ua1, 0), f1.at(ub1, 0), f1.at(ub0, 0)}, stn, uvTop, nTop, COLOR_TOP);
                // 裏（下）: 厚みの分だけ下がった面を逆向きに
                mb.quad(surface, TrackMesh.Part.ROAD,
                        new Vec3[]{f0.at(ua0, -THICKNESS), f0.at(ua1, -THICKNESS), f1.at(ub1, -THICKNESS), f1.at(ub0, -THICKNESS)},
                        stn, uvTop, nTop.neg(), COLOR_BOTTOM);
            }
            // 縁: 外側の面・上面・内側の面。左（-）と右（+）。壁のある側は高い石レンガの壁（上は赤白の縞）、無い側は低い赤白の縁石
            io.github.r41r41.raceline.core.track.Rails rl = fm.rails();
            int stripe = stripeColor(mid);
            for (int side = -1; side <= 1; side += 2) {
                boolean wall = side < 0 ? rl.left : rl.right;
                double kh = wall ? WALL_H : KERB_H, kw = wall ? WALL_W : KERB_W;
                TrackMesh.Part facePart = wall ? TrackMesh.Part.WALL : TrackMesh.Part.STRIPE;
                int faceColor = wall ? COLOR_WALL : stripe;
                double o0 = side * w0, o1 = side * w1;
                double i0 = side * Math.max(0, w0 - kw), i1 = side * Math.max(0, w1 - kw);
                Vec3 outN = f0.b().add(f1.b()).scale(side);
                // 外側（法線は外向き）: 下 → 上へ。絵は（弧長, 高さ）
                mb.quad(SurfaceType.NORMAL, facePart,
                        new Vec3[]{f0.at(o0, -THICKNESS), f0.at(o0, kh), f1.at(o1, kh), f1.at(o1, -THICKNESS)}, stn,
                        new float[]{(float) s0, (float) -THICKNESS, (float) s0, (float) kh, (float) s1, (float) kh, (float) s1, (float) -THICKNESS},
                        outN, faceColor);
                // 上面（赤白の縞）。絵は（横, 弧長）
                mb.quad(SurfaceType.NORMAL, TrackMesh.Part.STRIPE,
                        new Vec3[]{f0.at(i0, kh), f0.at(o0, kh), f1.at(o1, kh), f1.at(i1, kh)}, stn,
                        new float[]{(float) i0, (float) s0, (float) o0, (float) s0, (float) o1, (float) s1, (float) i1, (float) s1},
                        nTop, stripe);
                // 内側（法線は中心向き）: 上 → 下
                mb.quad(SurfaceType.NORMAL, facePart,
                        new Vec3[]{f0.at(i0, kh), f0.at(i0, 0), f1.at(i1, 0), f1.at(i1, kh)}, stn,
                        new float[]{(float) s0, (float) kh, (float) s0, 0f, (float) s1, 0f, (float) s1, (float) kh},
                        outN.neg(), faceColor);
            }
        }
        return mb.finish(a, b);
    }

    // ---------------------------------------------------------------- 支柱

    /**
     * 道の下の支柱の候補を決める（地面の高さは描く側が知っているので、ここでは柱の上の位置だけ）。
     * <ul>
     *   <li>面が上向き（法線の上成分 0.5 以上）: 道の裏の中央から真下へ 1 本。</li>
     *   <li>横向き（壁走りなど）: 裏側の少し外から真下へ。</li>
     *   <li>逆さ（ループの上など）: 道の縁の外側へ柱を立て、短い腕で縁に渡す（左右交互）。</li>
     *   <li>柱の線の下に別の部分の道がある場所は立てない（螺旋の下の周を貫かない）。</li>
     * </ul>
     */
    static TrackMesh.Support[] planSupports(Track track, List<Double> arcs, Frame[] fr) {
        List<TrackMesh.Support> out = new ArrayList<>();
        double L = track.length();
        int n = arcs.size();
        double minY = Double.MAX_VALUE;
        for (Frame q : fr) minY = Math.min(minY, q.pos().y());
        int k = 0;
        double pos = 4.0;
        while (pos < L - 2.0) {
            k++;
            final double s = pos;
            Frame f = track.frameAt(s);
            double w = f.width();
            double ny = f.n().y();
            // 間隔は曲がり方で変える（直線は 12 m、きつい曲がりは 7 m）。高い所は柱を太くして本数を減らす
            Frame f2 = track.frameAt(Math.min(L, s + 4.0));
            double turn = Math.acos(Math.max(-1, Math.min(1, f.t().x() * f2.t().x() + f.t().y() * f2.t().y() + f.t().z() * f2.t().z()))) / 4.0;
            double high = f.pos().y() - minY;
            double spacing = Math.max(7.0, Math.min(12.0, 12.0 - 60.0 * turn));
            if (high > 14) spacing = Math.min(16.0, spacing * 1.3);
            pos += spacing;
            double half = high > 14 ? 0.42 : SUPPORT_HALF;
            double sx = f.pos().x(), sz = f.pos().z();
            boolean near = false;
            for (TrackMesh.Support o : out) {
                double ddx = o.cx() - sx, ddz = o.cz() - sz;
                if (ddx * ddx + ddz * ddz < 4.5 * 4.5) { near = true; break; }
            }
            if (near) continue;
            if (ny >= 0.5 || ny > -0.5) {
                double cx, cy, cz;
                if (ny >= 0.5) {
                    Vec3 p = f.at(0, -THICKNESS);
                    cx = p.x(); cz = p.z();
                    // 柱の上は道の裏の一番低い縁の高さまで（傾いた道でも柱が面に刺さって見えない）
                    cy = Math.min(p.y(), Math.min(f.at(-w / 2, -THICKNESS).y(), f.at(w / 2, -THICKNESS).y())) + 0.05;
                } else {
                    Vec3 p = f.at(0, -THICKNESS - 0.4);
                    cx = p.x(); cz = p.z();
                    cy = Math.max(f.at(-w / 2, 0).y(), f.at(w / 2, 0).y()) - 0.2;
                }
                if (blocked(track, arcs, fr, s, cx, cz, cy, 0.8, 0.4)) continue;
                out.add(new TrackMesh.Support(nearestStation(arcs, s, n), cx, cy, cz, half, false, cx, cy, cz));
            }
            // 逆さ（ループの上の 3 分の 1 など）は、柱を立てない。輪の外から支えるのは、輪の下と、縦に立つ両脇の柱だけ
        }
        return out.toArray(new TrackMesh.Support[0]);
    }

    private static int nearestStation(List<Double> arcs, double s, int n) {
        int lo = 0, hi = n - 1;
        while (lo < hi) {
            int m = (lo + hi) / 2;
            if (arcs.get(m) < s) lo = m + 1; else hi = m;
        }
        return Math.min(n - 1, lo);
    }

    /**
     * 柱の線（cx,cz の真下）が、柱の上より低い所にある別の部分の道を貫くか。
     * 道の足跡は、断面ごとの「横 ±幅/2 × 前後 ±半区間」の平行四辺形（上から見た形）。
     */
    private static boolean blocked(Track track, List<Double> arcs, Frame[] fr,
                                   double s, double cx, double cz, double topY, double margin, double side) {
        double L = track.length();
        int n = fr.length;
        for (int j = 0; j < n; j++) {
            double d = Math.abs(arcs.get(j) - s);
            if (track.closed()) d = Math.min(d, L - d);
            if (d < 5.0) continue;
            Frame f = fr[j];
            if (f.pos().y() >= topY - margin) continue;
            double dx = cx - f.pos().x(), dz = cz - f.pos().z();
            double bx = f.b().x(), bz = f.b().z(), tx = f.t().x(), tz = f.t().z();
            double det = bx * tz - bz * tx;
            double ds = 0.5 * ((j + 1 < n ? arcs.get(j + 1) : arcs.get(j)) - (j > 0 ? arcs.get(j - 1) : arcs.get(j))) + 0.4;
            if (Math.abs(det) < 1e-3) {
                if (dx * dx + dz * dz < 0.7 * 0.7) return true;
                continue;
            }
            double alpha = (dx * tz - dz * tx) / det, beta = (bx * dz - bz * dx) / det;
            if (Math.abs(alpha) < f.width() / 2 + side && Math.abs(beta) < ds) return true;
        }
        return false;
    }
}
