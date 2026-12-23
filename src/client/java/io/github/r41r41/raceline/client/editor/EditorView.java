package io.github.r41r41.raceline.client.editor;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.Validator;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.editor.model.Draft;
import io.github.r41r41.raceline.world.TrackLookups;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * エディタの「見る」側。カメラの視線（毎フレーム）から、置く先・指している点を決め、球・ハンドル・確かめの色を描く。
 * 視線はカメラ（描画の時に渡される位置と向き）から取るので、見えている十字の先とぴったり合う。
 */
final class EditorView {
    private EditorView() {}

    static final int C_NODE = 0xFF4FA3FF, C_START = 0xFF4CD964, C_END = 0xFFFF5A5A, C_SEL = 0xFFFFA020, C_HOVER = 0xFFFFE94A,
            C_OTHER = 0xB0A8E0A8, C_HANDLE = 0xFF40E0FF, C_UP = 0xFFFF70C8, C_GHOST = 0xB04CD964, C_LINE = 0xC0FFFFFF, C_PART = 0xFFB48CFF;
    static final int C_LOST = 0xA0FF2020, C_AIR = 0xA0FF9A20, C_FAST = 0xB0FFE82A;

    /** 指している物。 */
    enum Kind { NONE, NODE, HANDLE_OUT, HANDLE_IN, OTHER_NODE }

    record Hover(Kind kind, int index, String trackId, double dist) {
        static final Hover NONE = new Hover(Kind.NONE, -1, "", 0);
    }

    // 今のカメラの視線（描画のたびに更新）
    static Vec3 camPos = Vec3.ZERO, camDir = Vec3.Z;
    static boolean haveRay;
    /** 置く先（視線の先）。 */
    static Vec3 target = Vec3.ZERO;
    static boolean targetOnBlock;
    static Hover hover = Hover.NONE;

    /**
     * 部品の中の点は畳んである（部品の頭と尾だけ球にする）。部品の頭・尾・中の点のどれかを選ぶと、その部品の中の点が開く。
     */
    static boolean shown(Draft d, int sel, int i) {
        if (!d.isInterior(i)) return true;
        int[] r = d.partRange(i);
        return sel >= r[0] && sel <= r[1];
    }

    static double pickRadius(double dist) { return Math.max(0.7, dist * 0.035); }

    static double drawRadius(double dist, double base) { return Math.max(base, dist * 0.022); }

    static void updateRay(net.minecraft.world.phys.Vec3 pos, Quaternionf orientation) {
        Vector3f f = new Vector3f(0, 0, -1).rotate(orientation);
        camPos = new Vec3(pos.x, pos.y, pos.z);
        camDir = new Vec3(f.x, f.y, f.z).normalizeOr(Vec3.Z);
        haveRay = true;
    }

    /** 視線上の距離 d の点（地形に当たればその面の少し上）。 */
    static void computeTarget(Minecraft mc, double dist) {
        Vec3 end = camPos.add(camDir.scale(dist));
        targetOnBlock = false;
        target = end;
        if (mc.level == null || mc.player == null) return;
        net.minecraft.world.phys.Vec3 a = new net.minecraft.world.phys.Vec3(camPos.x(), camPos.y(), camPos.z());
        net.minecraft.world.phys.Vec3 b = new net.minecraft.world.phys.Vec3(end.x(), end.y(), end.z());
        BlockHitResult hit = mc.level.clip(new ClipContext(a, b, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() == HitResult.Type.BLOCK) {
            var n = hit.getDirection().getUnitVec3();
            var l = hit.getLocation();
            target = new Vec3(l.x + n.x * 0.12, l.y + n.y * 0.12, l.z + n.z * 0.12);
            targetOnBlock = true;
        }
    }

    // ================================================================== 指している物

    private static double raySphere(Vec3 o, Vec3 d, Vec3 c, double r) {
        Vec3 oc = c.sub(o);
        double tca = oc.dot(d);
        if (tca < 0) return -1;
        double d2 = oc.lengthSq() - tca * tca;
        if (d2 > r * r) return -1;
        return tca;
    }

    static void computeHover(EditorState s, Minecraft mc) {
        hover = Hover.NONE;
        if (!haveRay) return;
        double best = 1e18;
        Hover bh = Hover.NONE;
        Draft d = s.draft;
        if (d != null) {
            for (int i = 0; i < d.size(); i++) {
                if (!shown(d, s.sel, i)) continue;
                Vec3 p = d.nodes().get(i).pos();
                double dist = p.distance(camPos);
                double t = raySphere(camPos, camDir, p, pickRadius(dist));
                if (t >= 0 && t < best) { best = t; bh = new Hover(Kind.NODE, i, d.id(), t); }
            }
            if (s.sel >= 0 && s.sel < d.size() && !d.broken()) {
                Vec3[] h = d.handlesAt(s.sel);
                Vec3 p = d.nodes().get(s.sel).pos();
                for (int k = 0; k < 2; k++) {
                    Vec3 tip = p.add(k == 0 ? h[1] : h[0]);
                    double dist = tip.distance(camPos);
                    double t = raySphere(camPos, camDir, tip, pickRadius(dist) * 0.8);
                    if (t >= 0 && t < best + 1.5) { best = t; bh = new Hover(k == 0 ? Kind.HANDLE_OUT : Kind.HANDLE_IN, s.sel, d.id(), t); }
                }
            }
        }
        for (Track tr : TrackLookups.client().tracks(s.dimension())) {
            if (d != null && tr.id().equals(d.id())) continue;
            if (!s.serverId.isEmpty() && tr.id().equals(s.serverId)) continue;
            for (int i = 0; i < tr.nodes().size(); i++) {
                Vec3 p = tr.nodes().get(i).pos();
                double dist = p.distance(camPos);
                if (dist > 160) continue;
                double t = raySphere(camPos, camDir, p, pickRadius(dist));
                if (t >= 0 && t < best) { best = t; bh = new Hover(Kind.OTHER_NODE, i, tr.id(), t); }
            }
        }
        hover = bh;
    }

    // ================================================================== 描く

    static void collect(OrderedSubmitNodeCollector collector, PoseStack poseStack, net.minecraft.world.phys.Vec3 cam,
                        Quaternionf orientation) {
        EditorState s = EditorState.I;
        updateRay(cam, orientation);
        if (!EditorClient.active() || s.trial) return;
        Minecraft mc = Minecraft.getInstance();
        EditorInput.onFrame(mc, s);
        Quads q = new Quads(cam);
        Draft d = s.draft;
        boolean ghostDraw = s.mode != EditorState.Mode.GRAB && s.mode != EditorState.Mode.PART && !s.trial;

        // 他の道の点（小さく、選べる）
        if (!s.trial) {
            for (Track tr : TrackLookups.client().tracks(s.dimension())) {
                if (d != null && tr.id().equals(d.id())) continue;
                if (!s.serverId.isEmpty() && tr.id().equals(s.serverId)) continue;
                for (int i = 0; i < tr.nodes().size(); i++) {
                    Vec3 p = tr.nodes().get(i).pos();
                    double dist = p.distance(camPos);
                    if (dist > 120) continue;
                    boolean hov = hover.kind() == Kind.OTHER_NODE && hover.trackId().equals(tr.id()) && hover.index() == i;
                    q.sphere(p, drawRadius(dist, 0.28) * (hov ? 1.6 : 1.0), hov ? C_HOVER : C_OTHER, 0);
                }
            }
        }
        if (d != null && !s.trial) {
            int n = d.size();
            for (int i = 0; i < n; i++) {
                if (!shown(d, s.sel, i)) continue;
                Vec3 p = d.nodes().get(i).pos();
                double dist = p.distance(camPos);
                boolean isSel = i == s.sel;
                boolean hov = hover.kind() == Kind.NODE && hover.index() == i;
                boolean foldedEnd = !d.isInterior(i) && (d.isInterior(i - 1) || d.isInterior(i + 1)) && !shown(d, s.sel, d.isInterior(i + 1) ? i + 1 : i - 1);
                int color = isSel ? C_SEL : hov ? C_HOVER : i == 0 ? C_START : (i == n - 1 && !d.closed()) ? C_END : foldedEnd ? C_PART : C_NODE;
                double r = drawRadius(dist, isSel ? 0.5 : 0.38) * (hov ? 1.3 : 1.0);
                q.sphere(p, r, color, 1);
            }
            // 選んだ点のハンドル（向き）と上（傾き）
            if (s.sel >= 0 && s.sel < n && !d.broken()) {
                Vec3 p = d.nodes().get(s.sel).pos();
                Vec3[] h = d.handlesAt(s.sel);
                double dist = p.distance(camPos);
                double lw = Math.max(0.06, dist * 0.004);
                Vec3 out = p.add(h[1]), in = p.add(h[0]);
                q.line(in, out, lw, C_HANDLE);
                boolean ho = hover.kind() == Kind.HANDLE_OUT, hi = hover.kind() == Kind.HANDLE_IN;
                q.sphere(out, drawRadius(out.distance(camPos), 0.3) * (ho ? 1.5 : 1), ho ? C_HOVER : C_HANDLE, 0);
                q.sphere(in, drawRadius(in.distance(camPos), 0.24) * (hi ? 1.5 : 1), hi ? C_HOVER : 0xFF2AA0B8, 0);
                Vec3 up = p.add(d.normalAt(s.sel).scale(Math.max(2.2, dist * 0.05)));
                q.line(p, up, lw * 1.2, C_UP);
                q.sphere(up, drawRadius(up.distance(camPos), 0.25), C_UP, 0);
            }
        }
        // 置く先の目印と、末尾からの線
        if (ghostDraw && s.mode == EditorState.Mode.IDLE && !s.trial) {
            Vec3 t = EditorView.target;
            double dist = t.distance(camPos);
            q.sphere(t, drawRadius(dist, 0.3), C_GHOST, 0);
            if (d != null && d.size() > 0 && !d.closed() && hover.kind() == Kind.NONE) {
                q.line(d.last().pos(), t, Math.max(0.05, dist * 0.003), C_LINE);
            }
        }
        // つかんでいる時の目安（Shift の縦線）
        if (s.mode == EditorState.Mode.GRAB && s.grabOrigin != null && EditorInput.shiftHeld(mc)) {
            Vec3 o = s.grabOrigin;
            q.line(o.add(new Vec3(0, -40, 0)), o.add(new Vec3(0, 40, 0)), 0.06, C_LINE);
        }
        // 記録中の線
        if (s.recording && s.recPts.size() > 1) {
            for (int i = 1; i < s.recPts.size(); i++) q.line(s.recPts.get(i - 1), s.recPts.get(i), 0.15, 0xFFFF4040);
        }
        // 確かめの色
        EditorState.ValResult vr = s.validation;
        if (vr != null && s.validate && s.mode != EditorState.Mode.GRAB) drawValidation(q, vr);

        q.submit(collector, poseStack);
    }

    private static void drawValidation(Quads q, EditorState.ValResult vr) {
        Track t = vr.track();
        for (Validator.Issue is : vr.report().issues()) {
            switch (is.kind()) {
                case TOO_FAST -> strip(q, t, is.s0(), is.s1(), C_FAST);
                case AIRBORNE -> strip(q, t, is.s0(), is.s1(), C_AIR);
                case LOST, STALLED -> {
                    double e = t.closed() ? is.s0() + 14 : Math.min(t.length(), is.s0() + 14);
                    strip(q, t, is.s0(), Math.max(e, is.s0() + 3), C_LOST);
                    Vec3 p = t.frameAt(is.s0()).pos();
                    q.line(p, p.add(new Vec3(0, 7, 0)), 0.5, 0xC0FF2020);
                }
            }
        }
    }

    /** 帯の上に、区間 s0〜s1 の色の帯を重ねる（縁石の内側、面から少し浮かせる）。 */
    private static void strip(Quads q, Track t, double s0, double s1, int argb) {
        if (s1 < s0) s1 = s0;
        double len = s1 - s0;
        int steps = Math.max(1, (int) Math.ceil(len / 0.8));
        Frame prev = null;
        for (int i = 0; i <= steps; i++) {
            Frame f = t.frameAt(s0 + len * i / steps);
            if (prev != null) {
                double w0 = Math.max(0.5, prev.width() / 2 - 0.45), w1 = Math.max(0.5, f.width() / 2 - 0.45);
                q.quad(prev.at(-w0, 0.09), prev.at(w0, 0.09), f.at(w1, 0.09), f.at(-w1, 0.09), argb, true);
            }
            prev = f;
        }
    }
}
