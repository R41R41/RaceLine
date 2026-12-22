package io.github.r41r41.raceline.editor;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.Validator;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.piece.Piece;
import io.github.r41r41.raceline.core.piece.Pose;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.editor.model.Draft;
import io.github.r41r41.raceline.editor.model.History;
import io.github.r41r41.raceline.editor.model.PartKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DraftTest {
    static Draft fivePoints() {
        Draft d = Draft.empty("t");
        Vec3[] ps = {new Vec3(0, 64, 0), new Vec3(0, 64, 20), new Vec3(10, 64, 40), new Vec3(30, 64, 50), new Vec3(50, 64, 50)};
        for (int i = 0; i < ps.length; i++) {
            Track.Node n = i == 0 ? new Track.Node(ps[0], null, new Vec3(0, 0, 3), Vec3.Y, 6, SurfaceType.ICE)
                    : d.newNode(ps[i], Vec3.Y, 6, SurfaceType.ICE);
            d = d.append(n);
        }
        return d;
    }

    @Test
    void pointsMakeATrackAndTheFirstHintIsDropped() {
        Draft d = fivePoints();
        assertEquals(5, d.size());
        assertNull(d.nodes().get(0).hOut(), "2 つ目を置いたら、最初の点の向きの目安は捨てる");
        Track t = d.build();
        assertNotNull(t);
        assertTrue(t.length() > 70);
        assertFalse(d.broken());
        assertSame(t, d.build(), "作った道は使い回す");
    }

    @Test
    void tooCloseOrFewPointsAreRefusedQuietly() {
        Draft d = Draft.empty("t").append(Track.Node.auto(Vec3.ZERO, Vec3.Y, 6, SurfaceType.ICE));
        assertNull(d.build());
        assertSame(d, d.append(Track.Node.auto(new Vec3(0.1, 0, 0), Vec3.Y, 6, SurfaceType.ICE)));
    }

    @Test
    void loopAndBankedCurveJoinSmoothlyAndTheLoopCloses() {
        Draft d = fivePoints();
        for (PartKind k : new PartKind[]{PartKind.LOOP, PartKind.BANK_RIGHT, PartKind.STRAIGHT, PartKind.CURVE_RIGHT}) {
            Pose p = d.tailPose();
            Piece pc = k.build(p, k.defaults(), 6, SurfaceType.ICE);
            Draft next = d.appendPiece(pc);
            Track t = next.build();
            assertNotNull(t, k + " で道を作れない");
            // つなぎ目の前後で、位置が連続し、向きが滑らか
            var f0 = t.frameAt(t.nodeArc(d.size() - 1) - 0.05);
            var f1 = t.frameAt(t.nodeArc(d.size() - 1) + 0.05);
            assertTrue(f0.pos().distance(f1.pos()) < 0.2);
            assertTrue(f0.t().dot(f1.t()) > 0.99, k + " のつなぎ目で向きが折れる " + f0.t().dot(f1.t()));
            d = next;
        }
        Draft closed = d.withClosed(true);
        assertTrue(closed.closed());
        Track t = closed.build();
        assertNotNull(t);
        assertTrue(t.closed());
        // 確かめが走る
        Validator.Report r = Validator.run(t, VehicleProfile.ICE_BOAT, 1.5, 0, 1.0, 3.0, 4000);
        assertNotNull(r);
    }

    @Test
    void everyPartKindBuildsFromAFlatPoseAndATiltedOne() {
        Pose flat = Pose.start(Vec3.ZERO, Vec3.Z, Vec3.Y);
        for (PartKind k : PartKind.values()) {
            Piece p = k.build(flat, k.defaults(), 6, SurfaceType.NORMAL);
            Track t = new Track("p", false, p.nodes(), java.util.List.of());
            assertTrue(t.length() > 1, k.toString());
            // 部品の終わりの姿勢から、もう一つ続けられる
            Piece q = PartKind.STRAIGHT.build(p.end(), PartKind.STRAIGHT.defaults(), 6, SurfaceType.NORMAL);
            assertNotNull(new Draft("x", false, p.nodes()).appendPiece(q).build(), k.toString());
        }
    }

    @Test
    void tailPoseOfAnOpenTrackMatchesTheTrackEnd() {
        Draft d = fivePoints();
        Pose p = d.tailPose();
        Track t = d.build();
        var f = t.frameAt(t.length());
        assertEquals(0, p.pos().distance(f.pos()), 1e-9);
        assertTrue(p.t().dot(f.t()) > 0.9999);
        assertTrue(p.normal().dot(f.n()) > 0.999, "姿勢の面の法線が道の終わりと合う");
    }

    @Test
    void bankRotatesTheUpAndHandlesAreShown() {
        Draft d = fivePoints();
        Draft b = d.bank(2, Math.toRadians(30));
        Vec3 n = b.normalAt(2);
        assertEquals(30, Math.toDegrees(Math.acos(n.dot(d.normalAt(2)))), 0.5);
        Vec3[] h = d.handlesAt(2);
        assertTrue(h[1].length() > 1 && h[0].length() > 1);
        assertTrue(h[1].dot(h[0]) < 0, "出る側と入る側は反対向き");
    }

    @Test
    void moveInsertRemoveAndHistory() {
        Draft d = fivePoints();
        History h = new History();
        h.push(d);
        Draft m = d.move(2, d.nodes().get(2).pos().add(new Vec3(0, 5, 0)));
        assertEquals(69, m.nodes().get(2).pos().y(), 1e-9);
        assertSame(d, h.undo(m));
        assertSame(m, h.redo(d));
        Draft r = d.remove(1);
        assertEquals(4, r.size());
        Draft ins = d.insert(1, Track.Node.auto(new Vec3(0, 64, 10), Vec3.Y, 6, SurfaceType.ICE));
        assertNotNull(ins.build());
        Draft c = d.withClosed(true);
        assertTrue(c.closed());
        assertEquals(4, c.remove(0).size());
        assertFalse(d.remove(0).remove(0).remove(0).withClosed(true).closed());
    }

    @Test
    void wallRunAndJumpAndHelixAppendToAnOpenTrack() {
        Draft d = fivePoints();
        for (PartKind k : new PartKind[]{PartKind.WALL_LEFT, PartKind.JUMP, PartKind.HELIX_RIGHT}) {
            d = d.appendPiece(k.build(d.tailPose(), k.defaults(), 6, SurfaceType.MAGNET));
            assertNotNull(d.build(), k.toString());
        }
        long t0 = System.nanoTime();
        for (int i = 0; i < 20; i++) new Track("x", false, d.nodes(), java.util.List.of());
        double ms = (System.nanoTime() - t0) / 1e6 / 20;
        System.out.println("track build ms=" + ms + " len=" + d.build().length());
    }

    @Test
    void partInteriorPointsAreMarkedSoTheEditorCanFoldThem() {
        Draft d = Draft.empty("t");
        d = d.appendPiece(PartKind.STRAIGHT.build(io.github.r41r41.raceline.core.piece.Pose.start(Vec3.ZERO, Vec3.Z, Vec3.Y), PartKind.STRAIGHT.defaults(), 6, SurfaceType.ICE));
        int afterStraight = d.size();
        d = d.appendPiece(PartKind.LOOP.build(d.tailPose(), PartKind.LOOP.defaults(), 6, SurfaceType.ICE));
        int n = d.size();
        assertTrue(n - afterStraight >= 20, "a loop has many points");
        // the join and the two ends are never interior; the loop's inner points are
        assertFalse(d.isInterior(0));
        assertFalse(d.isInterior(afterStraight - 1));
        assertFalse(d.isInterior(n - 1));
        int interior = 0;
        for (int i = afterStraight; i < n; i++) if (d.isInterior(i)) interior++;
        assertEquals(n - afterStraight - 1, interior, "every loop point except its tail is interior (its head is the join)");
        int[] r = d.partRange(afterStraight + 3);
        assertEquals(afterStraight - 1, r[0], "the head is the join");
        assertEquals(n - 1, r[1], "the tail is the last point");
        assertNull(d.partRange(0));
        // the marks follow the points through edits
        Draft more = d.append(d.newNode(new Vec3(0, 0, 400), Vec3.Y, 6, SurfaceType.ICE));
        assertTrue(more.isInterior(afterStraight + 3));
        assertFalse(more.isInterior(more.size() - 1));
        Draft cut = d.remove(afterStraight + 3);
        assertEquals(interior - 1, java.util.stream.IntStream.range(afterStraight, cut.size()).filter(cut::isInterior).count());
        Draft moved = d.move(afterStraight + 3, d.nodes().get(afterStraight + 3).pos().add(new Vec3(0, 0.5, 0)));
        assertTrue(moved.isInterior(afterStraight + 3));
    }
}
