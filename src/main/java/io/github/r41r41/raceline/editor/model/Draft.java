package io.github.r41r41.raceline.editor.model;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.piece.Piece;
import io.github.r41r41.raceline.core.piece.Pose;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;

import java.util.ArrayList;
import java.util.List;

/**
 * 編集中の道（下書き）。不変で、変更は新しい下書きを返す（元に戻す・やり直すのため）。
 * Minecraft に頼らないので、サーバー・手元のどちらでも、試験でも使える。
 *
 * <p>点の持ち方は {@link Track.Node} のまま。点を置くだけなら hIn / hOut は null（自動）で、前後の点から滑らかな曲線になる。
 * 部品を足した点は、ハンドルが明示されている（部品の曲線を保つ）。
 */
public final class Draft {
    /** 点どうしがこれより近いと同じ位置とみなす（Track は同じ位置の点を受け付けない）。 */
    public static final double MIN_GAP = 0.25;

    private final String id;
    private final boolean closed;
    private final List<Track.Node> nodes;
    /** 作った道（作れなかった時は null）。不変なので、作ったら使い回す（描画のたびに作り直さない）。 */
    private Track built;
    private boolean builtDone;
    private boolean problem;
    /** 点ごとの「部品の中の点」の印（部品の頭と尾は false。エディタが畳んで見せる。保存しても残らない）。 */
    private final boolean[] interior;

    public Draft(String id, boolean closed, List<Track.Node> nodes) {
        this(id, closed, nodes, null);
    }

    private Draft(String id, boolean closed, List<Track.Node> nodes, boolean[] interior) {
        this.id = id;
        this.closed = closed;
        this.nodes = List.copyOf(nodes);
        this.interior = interior != null && interior.length == nodes.size() ? interior : new boolean[nodes.size()];
    }

    private static boolean[] flags(Draft d, int removeAt, int insertAt, boolean insertVal) {
        List<Boolean> l = new ArrayList<>();
        for (boolean b : d.interior) l.add(b);
        if (removeAt >= 0) l.remove(removeAt);
        if (insertAt >= 0) l.add(insertAt, insertVal);
        boolean[] out = new boolean[l.size()];
        for (int i = 0; i < out.length; i++) out[i] = l.get(i);
        return out;
    }

    /** 点 i が、部品の中の点（頭でも尾でもない）か。 */
    public boolean isInterior(int i) { return i >= 0 && i < interior.length && interior[i]; }

    /**
     * 点 i が部品の中の点なら、その部品の頭と尾の番号 {頭, 尾}（頭・尾も部品の一部として選べる）。中の点でなければ null。
     * 部品が続いて置かれている時は、続きの部品とは頭・尾で区切られる。
     */
    public int[] partRange(int i) {
        if (!isInterior(i)) return null;
        int a = i, b = i;
        while (a - 1 >= 0 && interior[a - 1]) a--;
        while (b + 1 < interior.length && interior[b + 1]) b++;
        return new int[]{Math.max(0, a - 1), Math.min(interior.length - 1, b + 1)};
    }

    public String id() { return id; }

    public boolean closed() { return closed; }

    public List<Track.Node> nodes() { return nodes; }

    public static Draft empty(String id) { return new Draft(id, false, List.of()); }

    public static Draft of(Track t) { return new Draft(t.id(), t.closed(), t.nodes()); }

    public int size() { return nodes.size(); }

    public Track.Node last() { return nodes.get(nodes.size() - 1); }

    public Draft withId(String newId) { return new Draft(newId, closed, nodes, interior); }

    // ------------------------------------------------------------------ 道にする

    /** 道として組み立てられるか（点が足りない・同じ位置などは null）。 */
    public synchronized Track build() {
        if (!builtDone) {
            builtDone = true;
            if (nodes.size() < (closed ? 3 : 2)) {
                problem = true;
            } else {
                try {
                    built = new Track(id, closed, nodes, List.of());
                } catch (IllegalArgumentException e) {
                    problem = true;
                }
            }
        }
        return built;
    }

    /** 点が足りない・同じ位置があるなどで、道にできない。 */
    public boolean broken() {
        build();
        return problem;
    }

    // ------------------------------------------------------------------ 点の足し引き

    /** 末尾に点を足す。最後の点と近すぎれば何もしない（同じ下書きを返す）。 */
    public Draft append(Track.Node n) {
        if (closed) throw new IllegalStateException("周回の道には末尾が無い");
        if (!nodes.isEmpty() && n.pos().distance(last().pos()) < MIN_GAP) return this;
        List<Track.Node> out = new ArrayList<>(nodes);
        if (out.size() == 1 && out.get(0).hOut() != null && out.get(0).hIn() == null) {
            // 最初の点に付けた向きの目安は、2 つ目を置いたら捨てる（置いた方向へ素直に伸びる）
            Track.Node f = out.get(0);
            out.set(0, new Track.Node(f.pos(), null, null, f.up(), f.width(), f.surface(), f.rails()));
        }
        out.add(n);
        return new Draft(id, closed, out, flags(this, -1, out.size() - 1, false));
    }

    public Draft replace(int i, Track.Node n) {
        List<Track.Node> out = new ArrayList<>(nodes);
        out.set(i, n);
        return new Draft(id, closed, out, interior);
    }

    public Draft remove(int i) {
        List<Track.Node> out = new ArrayList<>(nodes);
        out.remove(i);
        boolean c = closed && out.size() >= 3;
        return new Draft(id, c, out, flags(this, i, -1, false));
    }

    public Draft insert(int index, Track.Node n) {
        List<Track.Node> out = new ArrayList<>(nodes);
        out.add(index, n);
        return new Draft(id, closed, out, flags(this, -1, index, false));
    }

    /**
     * 周回にする / 開く。閉じる時、終点が始点とほぼ同じ位置なら 1 つにまとめる。
     * 閉じるには点が 3 つ以上いる（足りなければ同じ下書きを返す）。
     */
    public Draft withClosed(boolean c) {
        if (c == closed) return this;
        if (!c) return new Draft(id, false, nodes, interior);
        List<Track.Node> out = new ArrayList<>(nodes);
        boolean[] fl = interior;
        if (out.size() > 3 && out.get(0).pos().distance(out.get(out.size() - 1).pos()) < 0.5) {
            Track.Node first = out.get(0), lastN = out.remove(out.size() - 1);
            out.set(0, new Track.Node(first.pos(), lastN.hIn(), first.hOut(), first.up(), first.width(), first.surface(), first.rails()));
            fl = flags(this, out.size(), -1, false);
        }
        if (out.size() < 3) return this;
        return new Draft(id, true, out, fl);
    }

    // ------------------------------------------------------------------ 点の変更

    /** 点を動かす（ハンドルはそのまま付いていく）。 */
    public Draft move(int i, Vec3 pos) {
        Track.Node n = nodes.get(i);
        return replace(i, new Track.Node(pos, n.hIn(), n.hOut(), n.up(), n.width(), n.surface(), n.rails()));
    }

    /** 点の向き（ハンドル）を決める。tip は出る側のハンドルの先（点からの差）。入る側は反対向きで同じ長さ。 */
    public Draft setHandle(int i, Vec3 outOffset) {
        Track.Node n = nodes.get(i);
        return replace(i, n.withHandles(outOffset.neg(), outOffset));
    }

    public Draft clearHandles(int i) {
        Track.Node n = nodes.get(i);
        return replace(i, n.withHandles(null, null));
    }

    public Draft setUp(int i, Vec3 up) {
        Track.Node n = nodes.get(i);
        return replace(i, new Track.Node(n.pos(), n.hIn(), n.hOut(), up, n.width(), n.surface(), n.rails()));
    }

    public Draft setWidth(int i, double w) {
        Track.Node n = nodes.get(i);
        return replace(i, new Track.Node(n.pos(), n.hIn(), n.hOut(), n.up(), w, n.surface(), n.rails()));
    }

    public Draft setSurface(int i, SurfaceType s) {
        return replace(i, nodes.get(i).withSurface(s));
    }

    public Draft setRails(int i, io.github.r41r41.raceline.core.track.Rails r) {
        return replace(i, nodes.get(i).withRails(r));
    }

    public Draft setAllRails(io.github.r41r41.raceline.core.track.Rails r) {
        List<Track.Node> out = new ArrayList<>();
        for (Track.Node n : nodes) out.add(n.withRails(r));
        return new Draft(id, closed, out, interior);
    }

    public Draft setAllSurface(SurfaceType s) {
        List<Track.Node> out = new ArrayList<>();
        for (Track.Node n : nodes) out.add(n.withSurface(s));
        return new Draft(id, closed, out, interior);
    }

    public Draft setAllWidth(double w) {
        List<Track.Node> out = new ArrayList<>();
        for (Track.Node n : nodes) {
            out.add(new Track.Node(n.pos(), n.hIn(), n.hOut(), n.up(), w, n.surface(), n.rails()));
        }
        return new Draft(id, closed, out, interior);
    }

    /** 点の傾き（バンク）を delta ラジアン回す。右へ倒れる向きが正。向きは今の道の接線から求める。 */
    public Draft bank(int i, double deltaRad) {
        Vec3 t = tangentAt(i);
        Track.Node n = nodes.get(i);
        Vec3 up = n.up().rejectFrom(t).normalizeOr(t.anyPerpendicular());
        return setUp(i, up.rotateAbout(t, deltaRad));
    }

    // ------------------------------------------------------------------ 形の問い

    /** 点 i での進む向き。道を作れない時は隣の点との向きで近似する。 */
    public Vec3 tangentAt(int i) {
        Track t = build();
        if (t != null) {
            return t.frameAt(t.nodeArc(i == nodes.size() && !closed ? nodes.size() - 1 : i)).t();
        }
        return approxDir(i);
    }

    private Vec3 approxDir(int i) {
        int n = nodes.size();
        if (n == 1) {
            Track.Node a = nodes.get(0);
            return a.hOut() != null ? a.hOut().normalizeOr(Vec3.Z) : Vec3.Z;
        }
        Vec3 a = nodes.get(Math.max(0, i - 1)).pos(), b = nodes.get(Math.min(n - 1, i + 1)).pos();
        return b.sub(a).normalizeOr(Vec3.Z);
    }

    /** 点 i の「上」の向き（道が作れればその面の法線）。 */
    public Vec3 normalAt(int i) {
        Track t = build();
        if (t != null) return t.frameAt(t.nodeArc(i)).n();
        return nodes.get(i).up().normalizeOr(Vec3.Y);
    }

    /**
     * 点 i から出るハンドルの先（点からの差）と、入るハンドルの先。見せるためだけの値で、
     * 明示されていればその値、自動なら今の道の接線に隣までの距離の 1/3 を掛けたもの。
     */
    public Vec3[] handlesAt(int i) {
        Track.Node n = nodes.get(i);
        Vec3 t = tangentAt(i);
        int cnt = nodes.size();
        double dn = (closed || i < cnt - 1) ? n.pos().distance(nodes.get((i + 1) % cnt).pos()) : 0;
        double dp = (closed || i > 0) ? n.pos().distance(nodes.get((i + cnt - 1) % cnt).pos()) : 0;
        Vec3 out = n.hOut() != null ? n.hOut() : t.scale(dn / 3.0);
        Vec3 in = n.hIn() != null ? n.hIn() : t.scale(-dp / 3.0);
        return new Vec3[]{in, out};
    }

    /** 道の終わりの姿勢（部品をつなぐ所）。点が 1 つなら、点に付けた向きの目安から。点が無ければ null。 */
    public Pose tailPose() {
        if (nodes.isEmpty()) return null;
        Track t = build();
        if (t == null || closed) {
            Track.Node n = nodes.get(nodes.size() - 1);
            return Pose.start(n.pos(), approxDir(nodes.size() - 1), n.up());
        }
        var f = t.frameAt(t.length());
        return poseOf(f.pos(), f.t(), f.n());
    }

    /**
     * 位置・進む向き・面の法線から姿勢を作る。基準の上 ref は水平に近い向き（世界の上を進む向きに直交させたもの）で、
     * バンクはそこから面の法線までの角（右へ倒れる向きが正）。ほぼ真上・真下へ進んでいる時は ref = 法線、バンク 0。
     */
    public static Pose poseOf(Vec3 pos, Vec3 t, Vec3 n) {
        Vec3 ref = Vec3.Y.rejectFrom(t);
        if (ref.length() < 0.2) return new Pose(pos, t, n.rejectFrom(t).normalizeOr(t.anyPerpendicular()), 0);
        ref = ref.normalize();
        Vec3 right = t.cross(ref);
        double bank = StrictMath.atan2(n.dot(right), n.dot(ref));
        return new Pose(pos, t, ref, bank);
    }

    // ------------------------------------------------------------------ 部品

    /**
     * 部品を末尾につなぐ。つなぎ目は 1 つの点にまとまり、入る側のハンドルは明示して向きを保つ。
     * 点が無い下書きには、部品がそのまま最初の点列になる。
     */
    public Draft appendPiece(Piece piece) {
        if (closed) throw new IllegalStateException("周回の道には末尾が無い");
        List<Track.Node> out = new ArrayList<>(nodes);
        int pn = piece.nodes().size();
        if (out.isEmpty()) {
            out.addAll(piece.nodes());
            return new Draft(id, false, out, pieceFlags(new boolean[0], 0, pn));
        }
        boolean[] base = java.util.Arrays.copyOf(interior, interior.length);
        Track.Node lastN = out.remove(out.size() - 1);
        Track.Node first = piece.nodes().get(0);
        Vec3 hIn = lastN.hIn();
        if (hIn == null) {
            Vec3 dir = first.hOut() != null ? first.hOut().normalizeOr(Vec3.Z) : Vec3.Z;
            double dPrev = out.isEmpty() ? 0 : lastN.pos().distance(out.get(out.size() - 1).pos());
            hIn = out.isEmpty() ? null : dir.scale(-dPrev / 3.0);
        }
        out.add(new Track.Node(lastN.pos(), hIn, first.hOut(), lastN.up(), first.width(), first.surface(), first.rails()));
        out.addAll(piece.nodes().subList(1, piece.nodes().size()));
        base[base.length - 1] = false; // つなぎ目は頭・尾のまま
        return new Draft(id, false, out, pieceFlags(base, base.length - 1, pn));
    }

    /** 既存の印 base に、部品（点 pn 個。最初の点は base の index start と重なる）を足した印。部品の中の点だけ true。 */
    private static boolean[] pieceFlags(boolean[] base, int start, int pn) {
        int total = start + pn;
        boolean[] f = new boolean[total];
        System.arraycopy(base, 0, f, 0, Math.min(base.length, total));
        for (int k = 0; k < pn; k++) f[start + k] = k > 0 && k < pn - 1;
        return f;
    }

    /** 新しい点の既定（末尾の点の上・幅・路面を引き継ぐ。点が無ければ引数の既定）。 */
    public Track.Node newNode(Vec3 pos, Vec3 defaultUp, double defaultWidth, SurfaceType defaultSurface) {
        if (nodes.isEmpty()) return Track.Node.auto(pos, defaultUp, defaultWidth, defaultSurface);
        Track.Node l = last();
        return Track.Node.auto(pos, l.up(), l.width(), l.surface()).withRails(l.rails());
    }
}
