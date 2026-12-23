package io.github.r41r41.raceline.core.track;

import io.github.r41r41.raceline.core.math.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 道（点をつないだ帯）。閉じた周回にも開いた道にもできる。作った後は不変（スレッドをまたいで読んでよい）。
 *
 * <h3>モデルの選び方</h3>
 * <ul>
 *   <li>中心線は三次エルミート。内部では同じ曲線の Bezier 形（制御点 = 位置 + ハンドルのずれ）で持つ。
 *       ハンドルが無い（null）の点は、前後の点の向きの二等分線に沿い、長さは隣までの弦の 1/3（一様な間隔なら Catmull-Rom と一致）。</li>
 *   <li>フレームは回転最小フレーム（RMF。二重反射法）で運び、各点の「上」へ合うよう、点どうしの間でひねり α を
 *       smoothstep で補間する。曲がる向きを問わず 1 つの式で、バンク・壁・ループ（頂上で上が下を向く）・螺旋を表せる。
 *       点の上と RMF の法線のずれ角は、前の点から最も近い側へ巻き取る（不要に何周もひねらない）。</li>
 *   <li>弧長 s の表: 各区間を 0.2 ブロック程度に刻み、3 点ガウス求積で s を出す。s から位置を引く時は
 *       表の中で t を 1 回ニュートン法で直し、位置・接線・曲率は Bezier の式でそのまま出す（弦の近似でなく、
 *       位置が曲線の上にぴたりと乗るので、ループの高さとエネルギーが合う）。</li>
 *   <li>幅は点の間を smoothstep、路面の種類は「その点から次の点まで」の区間で一定。</li>
 * </ul>
 */
public final class Track {

    /**
     * 点。hIn / hOut は制御点までのずれ（位置からの差。hIn は後ろ向き、hOut は前向き）。null なら自動。
     * up は面の法線の向き（長さは問わない。進む向きに直交する成分だけを使う）。
     */
    public record Node(Vec3 pos, Vec3 hIn, Vec3 hOut, Vec3 up, double width, SurfaceType surface, Rails rails) {
        /** 壁の指定が無い時は両側に壁（旧の形）。 */
        public Node(Vec3 pos, Vec3 hIn, Vec3 hOut, Vec3 up, double width, SurfaceType surface) {
            this(pos, hIn, hOut, up, width, surface, Rails.BOTH);
        }

        public static Node auto(Vec3 pos, Vec3 up, double width, SurfaceType surface) {
            return new Node(pos, null, null, up, width, surface);
        }

        public Node withHandles(Vec3 hIn, Vec3 hOut) {
            return new Node(pos, hIn, hOut, up, width, surface, rails);
        }

        public Node withSurface(SurfaceType s) {
            return new Node(pos, hIn, hOut, up, width, s, rails);
        }

        public Node withRails(Rails r) {
            return new Node(pos, hIn, hOut, up, width, surface, r);
        }
    }

    /**
     * 道どうしの接合（分岐・合流）。viaPortal ならポータル経由: 道の上の s の所にあるポータル（portalId = ポータルの UUID の文字）を通り抜けると、
     * targetTrack の targetS へ続く。targetDimension は向こうの道があるディメンション（null = 同じディメンション）。
     * 分岐・合流（viaPortal でない）は今はデータとして持つだけ。
     */
    public record Junction(double s, String targetTrack, double targetS, boolean viaPortal, String portalId, String targetDimension) {
        /** 旧の形（同じディメンション）。 */
        public Junction(double s, String targetTrack, double targetS, boolean viaPortal, String portalId) {
            this(s, targetTrack, targetS, viaPortal, portalId, null);
        }
    }

    /** 点 p を道の座標へ写した結果。u 右、h 面からの高さ。 */
    public record Projection(double s, double u, double h) {}

    /** 線分と帯の交差（N 側から入る向きだけ）。tParam は線分上の割合 0..1。 */
    public record Hit(double tParam, double s, double u, Vec3 point) {}

    private static final double TARGET_SPACING = 0.2;
    private static final double[] GX = {-0.7745966692414834, 0.0, 0.7745966692414834};
    private static final double[] GW = {5.0 / 9.0, 8.0 / 9.0, 5.0 / 9.0};

    private final String id;
    private final boolean closed;
    private final List<Node> nodes;
    private final List<Junction> junctions;
    private final int n;
    private final int nSeg;

    // 区間ごとの Bezier 制御点
    private final Vec3[] bp0, bc0, bc1, bp3;
    /** 区間の始まりの s（nSeg + 1 個。最後は全長）。 */
    private final double[] nodeS;
    private final double[] nodeAlpha;
    private final double length;

    // 弧長の表（サンプルごと）
    private final int[] segOf;
    private final double[] tOf;
    private final double[] sOf;
    private final Vec3[] sPos, sT, sN, sB;
    private final double[] sWidth;
    private final double maxSpacing;
    private final double maxHalfWidth;

    // 空間の格子（サンプルの番号）
    private final double cell;
    private final Map<Long, int[]> grid;

    /** 全部の点の壁を r にした同じ形の道（試験・編集用）。 */
    public Track withRails(Rails r) {
        List<Node> out = new java.util.ArrayList<>();
        for (Node nd : nodes) out.add(nd.withRails(r));
        return new Track(id, closed, out, junctions);
    }

    public Track(String id, boolean closed, List<Node> nodes, List<Junction> junctions) {
        this.id = id;
        this.closed = closed;
        this.nodes = List.copyOf(nodes);
        this.junctions = List.copyOf(junctions);
        this.n = nodes.size();
        if (n < 2) throw new IllegalArgumentException("道には点が 2 つ以上いる");
        if (closed && n < 3) throw new IllegalArgumentException("閉じた道には点が 3 つ以上いる");
        this.nSeg = closed ? n : n - 1;

        // 1. ハンドルを決める
        Vec3[] hIn = new Vec3[n], hOut = new Vec3[n];
        for (int i = 0; i < n; i++) {
            Node nd = this.nodes.get(i);
            Vec3 prev = (closed || i > 0) ? this.nodes.get((i + n - 1) % n).pos() : null;
            Vec3 next = (closed || i < n - 1) ? this.nodes.get((i + 1) % n).pos() : null;
            Vec3 dir;
            if (prev != null && next != null) {
                Vec3 a = nd.pos().sub(prev).normalize();
                Vec3 b = next.sub(nd.pos()).normalize();
                dir = a.add(b).normalizeOr(b);
            } else if (next != null) {
                dir = next.sub(nd.pos()).normalize();
            } else {
                dir = nd.pos().sub(prev).normalize();
            }
            double dPrev = prev == null ? 0 : nd.pos().distance(prev);
            double dNext = next == null ? 0 : nd.pos().distance(next);
            hOut[i] = nd.hOut() != null ? nd.hOut() : dir.scale(dNext / 3.0);
            hIn[i] = nd.hIn() != null ? nd.hIn() : dir.scale(-dPrev / 3.0);
        }
        bp0 = new Vec3[nSeg];
        bc0 = new Vec3[nSeg];
        bc1 = new Vec3[nSeg];
        bp3 = new Vec3[nSeg];
        for (int k = 0; k < nSeg; k++) {
            int a = k, b = (k + 1) % n;
            bp0[k] = this.nodes.get(a).pos();
            bc0[k] = bp0[k].add(hOut[a]);
            bp3[k] = this.nodes.get(b).pos();
            bc1[k] = bp3[k].add(hIn[b]);
            if (bp0[k].distance(bp3[k]) < 1e-6) throw new IllegalArgumentException("点 " + a + " と " + b + " が同じ位置");
        }

        // 2. サンプルの数を数えて確保
        int[] m = new int[nSeg];
        int total = 0;
        for (int k = 0; k < nSeg; k++) {
            double poly = bp0[k].distance(bc0[k]) + bc0[k].distance(bc1[k]) + bc1[k].distance(bp3[k]);
            m[k] = Math.max(8, Math.min(4096, (int) Math.ceil(poly / TARGET_SPACING)));
            total += m[k] + 1;
        }
        segOf = new int[total];
        tOf = new double[total];
        sOf = new double[total];
        sPos = new Vec3[total];
        sT = new Vec3[total];
        sN = new Vec3[total];
        sB = new Vec3[total];
        sWidth = new double[total];
        nodeS = new double[nSeg + 1];
        nodeAlpha = new double[nSeg + 1];
        int[] startIdx = new int[nSeg + 1];

        // 3. 位置・接線・弧長
        int idx = 0;
        double s = 0;
        for (int k = 0; k < nSeg; k++) {
            startIdx[k] = idx;
            nodeS[k] = s;
            for (int j = 0; j <= m[k]; j++) {
                double t = (double) j / m[k];
                if (j > 0) s += arc(k, (double) (j - 1) / m[k], t);
                segOf[idx] = k;
                tOf[idx] = t;
                sOf[idx] = s;
                sPos[idx] = pos(k, t);
                sT[idx] = d1(k, t).normalize();
                idx++;
            }
        }
        startIdx[nSeg] = total - 1;
        nodeS[nSeg] = s;
        length = s;

        // 4. 回転最小フレーム（二重反射法）
        Vec3[] rmf = new Vec3[total];
        Vec3 up0 = this.nodes.get(0).up();
        rmf[0] = up0.rejectFrom(sT[0]).normalizeOr(sT[0].anyPerpendicular());
        for (int i = 0; i + 1 < total; i++) {
            if (segOf[i + 1] != segOf[i]) { // 区間の継ぎ目（同じ位置）はそのまま写す
                rmf[i + 1] = rmf[i];
                continue;
            }
            Vec3 v1 = sPos[i + 1].sub(sPos[i]);
            double c1 = v1.dot(v1);
            Vec3 r = rmf[i], t = sT[i];
            Vec3 rL = r.sub(v1.scale(2.0 / c1 * v1.dot(r)));
            Vec3 tL = t.sub(v1.scale(2.0 / c1 * v1.dot(t)));
            Vec3 v2 = sT[i + 1].sub(tL);
            double c2 = v2.dot(v2);
            Vec3 r2 = c2 < 1e-24 ? rL : rL.sub(v2.scale(2.0 / c2 * v2.dot(rL)));
            rmf[i + 1] = r2.rejectFrom(sT[i + 1]).normalizeOr(r2);
        }

        // 5. 点ごとのひねり角（点の「上」へ合わせる）
        double prevAlpha = 0;
        for (int k = 0; k <= nSeg; k++) {
            int si = startIdx[k];
            Vec3 tt = sT[si];
            Vec3 u = this.nodes.get(k % n).up().rejectFrom(tt);
            double alpha;
            if (u.length() < 1e-6) {
                alpha = prevAlpha;
            } else {
                Vec3 bR = tt.cross(rmf[si]);
                double ang = StrictMath.atan2(u.dot(bR), u.dot(rmf[si]));
                alpha = k == 0 ? ang : ang + 2 * Math.PI * Math.rint((prevAlpha - ang) / (2 * Math.PI));
            }
            nodeAlpha[k] = alpha;
            prevAlpha = alpha;
        }

        // 6. サンプルのフレームと幅
        double mw = 0, ms = 0;
        for (int i = 0; i < total; i++) {
            int k = segOf[i];
            double x = (sOf[i] - nodeS[k]) / (nodeS[k + 1] - nodeS[k]);
            double alpha = nodeAlpha[k] + (nodeAlpha[k + 1] - nodeAlpha[k]) * smooth(x);
            Vec3 bR = sT[i].cross(rmf[i]);
            double ca = StrictMath.cos(alpha), sa = StrictMath.sin(alpha);
            sN[i] = rmf[i].scale(ca).add(bR.scale(sa)).normalize();
            sB[i] = sT[i].cross(sN[i]);
            double w0 = this.nodes.get(k).width(), w1 = this.nodes.get((k + 1) % n).width();
            sWidth[i] = w0 + (w1 - w0) * smooth(x);
            mw = Math.max(mw, sWidth[i]);
            if (i + 1 < total) ms = Math.max(ms, sOf[i + 1] - sOf[i]);
        }
        maxHalfWidth = mw / 2;
        maxSpacing = ms;

        // 7. 格子
        cell = Math.max(4.0, maxHalfWidth + maxSpacing + 3.0);
        Map<Long, List<Integer>> tmp = new HashMap<>();
        for (int i = 0; i < total; i++) {
            tmp.computeIfAbsent(key(sPos[i]), kk -> new ArrayList<>()).add(i);
        }
        grid = new HashMap<>();
        for (var e : tmp.entrySet()) {
            int[] a = new int[e.getValue().size()];
            for (int i = 0; i < a.length; i++) a[i] = e.getValue().get(i);
            grid.put(e.getKey(), a);
        }
    }

    // ---------------------------------------------------------------- 基本の問い

    public String id() { return id; }
    public boolean closed() { return closed; }
    public double length() { return length; }
    public List<Node> nodes() { return nodes; }
    public List<Junction> junctions() { return junctions; }

    /** 同じ道を、接合だけ差し替えた物（ポータルをつなぐ・外す操作で使う）。 */
    public Track withJunctions(List<Junction> js) { return new Track(id, closed, nodes, js); }

    /**
     * 次元 dim の道の名前が from から to へ変わった。その道へつながる接合の行き先を直した物を返す。
     *
     * @param own この道がある次元
     * @return つながりが無ければ、この道そのもの
     */
    public Track relinked(String own, String dim, String from, String to) {
        List<Junction> js = new ArrayList<>();
        boolean changed = false;
        for (Junction j : junctions) {
            String there = j.targetDimension() == null ? own : j.targetDimension();
            boolean hit = from.equals(j.targetTrack()) && dim.equals(there);
            js.add(hit ? new Junction(j.s(), to, j.targetS(), j.viaPortal(), j.portalId(), j.targetDimension()) : j);
            changed |= hit;
        }
        return changed ? withJunctions(js) : this;
    }

    /** ポータル（UUID の文字）に対応するポータル経由の接合。無ければ null。 */
    public Junction portalJunction(String portalId) {
        for (Junction j : junctions) if (j.viaPortal() && portalId != null && portalId.equals(j.portalId())) return j;
        return null;
    }

    /** ポータル経由の接合があるか。 */
    public boolean hasPortalJunction() {
        for (Junction j : junctions) if (j.viaPortal()) return true;
        return false;
    }
    public int segmentCount() { return nSeg; }

    /** k 番目の区間の始まりの弧長（k = segmentCount() なら全長）。 */
    public double nodeArc(int k) { return nodeS[k]; }

    /** 閉じた道なら [0, 全長) へ巻き、開いた道なら [0, 全長] へ丸める。 */
    public double wrap(double s) {
        if (closed) {
            double r = s - length * Math.floor(s / length);
            return r >= length ? 0 : r;
        }
        return Math.max(0, Math.min(length, s));
    }

    public Vec3 positionAt(double s) { return frameAt(s).pos(); }

    /** 弧長 s の位置とフレーム（T 前・N 上・B 右）・曲率・ひねり・幅・路面。 */
    public Frame frameAt(double sIn) {
        double s = wrap(sIn);
        int j = locate(s);
        int k = segOf[j];
        double ta = tOf[j], tb = tOf[j + 1];
        double f = (s - sOf[j]) / (sOf[j + 1] - sOf[j]);
        double t = ta + (tb - ta) * f;
        // 表の中の t を 1 回ニュートン法で直す（弧長の誤差を消す）
        double err = arc(k, ta, t) - (s - sOf[j]);
        t -= err / d1(k, t).length();
        t = Math.max(ta, Math.min(tb, t));
        double fn = (t - ta) / (tb - ta);

        Vec3 pos = pos(k, t);
        Vec3 d1 = d1(k, t);
        Vec3 d2 = d2(k, t);
        double sp = d1.length();
        Vec3 tt = d1.scale(1.0 / sp);
        Vec3 kv = d2.sub(tt.scale(d2.dot(tt))).scale(1.0 / (sp * sp)); // dT/ds
        Vec3 nn = sN[j].lerp(sN[j + 1], fn).rejectFrom(tt).normalizeOr(sN[j]);
        Vec3 bb = tt.cross(nn);
        double len = nodeS[k + 1] - nodeS[k];
        double x = (s - nodeS[k]) / len;
        double tau = (nodeAlpha[k + 1] - nodeAlpha[k]) * 6 * x * (1 - x) / len;
        double w0 = nodes.get(k).width(), w1 = nodes.get((k + 1) % n).width();
        return new Frame(s, pos, tt, nn, bb, kv.dot(nn), kv.dot(bb), tau,
                w0 + (w1 - w0) * smooth(x), nodes.get(k).surface(), nodes.get(k).rails());
    }

    /** 最近の点を探す（格子）。見つからなければ null。 */
    public Projection nearest(Vec3 p, double maxDist) {
        int best = -1;
        double bd = maxDist * maxDist;
        int cx = (int) Math.floor(p.x() / cell), cy = (int) Math.floor(p.y() / cell), cz = (int) Math.floor(p.z() / cell);
        int reach = (int) Math.ceil(maxDist / cell);
        for (int ix = cx - reach; ix <= cx + reach; ix++)
            for (int iy = cy - reach; iy <= cy + reach; iy++)
                for (int iz = cz - reach; iz <= cz + reach; iz++) {
                    int[] a = grid.get(key(ix, iy, iz));
                    if (a == null) continue;
                    for (int i : a) {
                        double d = sPos[i].sub(p).lengthSq();
                        if (d < bd) { bd = d; best = i; }
                    }
                }
        if (best < 0) return null;
        return project(p, sOf[best]);
    }

    /** s の近くで点 p を道の座標へ写す（ニュートン法 3 回）。 */
    public Projection project(Vec3 p, double sHint) {
        double s = sHint;
        Frame f = frameAt(s);
        for (int it = 0; it < 4; it++) {
            Vec3 d = p.sub(f.pos());
            double u = d.dot(f.b()), h = d.dot(f.n());
            double den = 1.0 - u * f.kB() - h * f.kN();
            if (den < 0.1) den = 0.1;
            double ds = d.dot(f.t()) / den;
            if (Math.abs(ds) < 1e-9) break;
            s += ds;
            if (!closed) s = Math.max(0, Math.min(length, s));
            f = frameAt(s);
        }
        Vec3 d = p.sub(f.pos());
        return new Projection(f.s(), d.dot(f.b()), d.dot(f.n()));
    }

    /**
     * 線分 p0→p1 が帯（N 側の面）を、N 側から反対側へ横切る最初の所。帯の左右の端の内側だけ。
     * 帯を表の隣り合うサンプルの 2 枚の三角形で近似して判定する（弦の近似。最大 0.2 ブロック刻み）。
     * 逆向き（下から上）には通り抜ける。
     */
    public Hit intersect(Vec3 p0, Vec3 p1) {
        double r = maxHalfWidth + maxSpacing + 0.5;
        double lox = Math.min(p0.x(), p1.x()) - r, hix = Math.max(p0.x(), p1.x()) + r;
        double loy = Math.min(p0.y(), p1.y()) - r, hiy = Math.max(p0.y(), p1.y()) + r;
        double loz = Math.min(p0.z(), p1.z()) - r, hiz = Math.max(p0.z(), p1.z()) + r;
        Vec3 dir = p1.sub(p0);
        double bestT = Double.POSITIVE_INFINITY;
        int bestJ = -1;
        for (int ix = (int) Math.floor(lox / cell); ix <= (int) Math.floor(hix / cell); ix++)
            for (int iy = (int) Math.floor(loy / cell); iy <= (int) Math.floor(hiy / cell); iy++)
                for (int iz = (int) Math.floor(loz / cell); iz <= (int) Math.floor(hiz / cell); iz++) {
                    int[] a = grid.get(key(ix, iy, iz));
                    if (a == null) continue;
                    for (int j : a) {
                        if (j + 1 >= sPos.length || sOf[j + 1] - sOf[j] < 1e-12) continue;
                        double t = hitQuad(j, p0, dir);
                        if (t < bestT) { bestT = t; bestJ = j; }
                    }
                }
        if (bestJ < 0) return null;
        Vec3 q = p0.add(dir.scale(bestT));
        Projection pr = project(q, 0.5 * (sOf[bestJ] + sOf[bestJ + 1]));
        return new Hit(bestT, pr.s(), pr.u(), q);
    }

    // ---------------------------------------------------------------- 内部

    /** 区間 j（サンプル j と j+1）の帯の 2 枚の三角形と線分の交差。当たらなければ +∞。 */
    private double hitQuad(int j, Vec3 p0, Vec3 dir) {
        double w0 = sWidth[j] / 2, w1 = sWidth[j + 1] / 2;
        Vec3 a = sPos[j].sub(sB[j].scale(w0));
        Vec3 b = sPos[j].add(sB[j].scale(w0));
        Vec3 c = sPos[j + 1].sub(sB[j + 1].scale(w1));
        Vec3 d = sPos[j + 1].add(sB[j + 1].scale(w1));
        double t1 = hitTri(a, b, d, p0, dir);
        double t2 = hitTri(a, d, c, p0, dir);
        return Math.min(t1, t2);
    }

    /** Möller–Trumbore。表（N 側）から裏へ向かう線分だけ当てる。 */
    private static double hitTri(Vec3 a, Vec3 b, Vec3 c, Vec3 o, Vec3 dir) {
        Vec3 e1 = b.sub(a), e2 = c.sub(a);
        Vec3 pv = dir.cross(e2);
        double det = e1.dot(pv);
        if (det < 1e-12) return Double.POSITIVE_INFINITY; // 表から裏へ入る向き（dir·N < 0）は det > 0
        double inv = 1.0 / det;
        Vec3 tv = o.sub(a);
        double u = tv.dot(pv) * inv;
        if (u < -1e-9 || u > 1 + 1e-9) return Double.POSITIVE_INFINITY;
        Vec3 qv = tv.cross(e1);
        double v = dir.dot(qv) * inv;
        if (v < -1e-9 || u + v > 1 + 1e-9) return Double.POSITIVE_INFINITY;
        double t = e2.dot(qv) * inv;
        return (t >= 0 && t <= 1) ? t : Double.POSITIVE_INFINITY;
    }

    /** s_j ≤ s < s_{j+1} の j（最後は 1 つ手前）。 */
    private int locate(double s) {
        int lo = 0, hi = sOf.length - 2;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (sOf[mid] <= s) lo = mid; else hi = mid - 1;
        }
        return lo;
    }

    private static double smooth(double x) {
        return x * x * (3 - 2 * x);
    }

    private long key(Vec3 p) {
        return key((int) Math.floor(p.x() / cell), (int) Math.floor(p.y() / cell), (int) Math.floor(p.z() / cell));
    }

    private static long key(int ix, int iy, int iz) {
        return ((long) ix & 0x1FFFFF) | (((long) iy & 0x1FFFFF) << 21) | (((long) iz & 0x1FFFFF) << 42);
    }

    private Vec3 pos(int k, double t) {
        double u = 1 - t;
        return bp0[k].scale(u * u * u).add(bc0[k].scale(3 * u * u * t))
                .add(bc1[k].scale(3 * u * t * t)).add(bp3[k].scale(t * t * t));
    }

    private Vec3 d1(int k, double t) {
        double u = 1 - t;
        return bc0[k].sub(bp0[k]).scale(3 * u * u).add(bc1[k].sub(bc0[k]).scale(6 * u * t))
                .add(bp3[k].sub(bc1[k]).scale(3 * t * t));
    }

    private Vec3 d2(int k, double t) {
        double u = 1 - t;
        Vec3 a = bc1[k].sub(bc0[k].scale(2)).add(bp0[k]);
        Vec3 b = bp3[k].sub(bc1[k].scale(2)).add(bc0[k]);
        return a.scale(6 * u).add(b.scale(6 * t));
    }

    /** 区間 k の t が a から b までの弧長（3 点ガウス）。 */
    private double arc(int k, double a, double b) {
        double h = (b - a) / 2, c = (a + b) / 2, sum = 0;
        for (int i = 0; i < 3; i++) sum += GW[i] * d1(k, c + h * GX[i]).length();
        return sum * h;
    }
}
