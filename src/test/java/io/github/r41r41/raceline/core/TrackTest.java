package io.github.r41r41.raceline.core;

import io.github.r41r41.raceline.core.math.Quat;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.piece.Piece;
import io.github.r41r41.raceline.core.piece.Pieces;
import io.github.r41r41.raceline.core.piece.Pose;
import io.github.r41r41.raceline.core.piece.TrackBuilder;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TrackTest {

    @Test
    void framesAreOrthonormalEverywhere() {
        for (Track tr : new Track[]{TestTracks.loopTrack(10, SurfaceType.ICE), TestTracks.wallTrack(20, 180, SurfaceType.NORMAL),
                TestTracks.oval(30, 15, SurfaceType.ICE)}) {
            for (double s = 0; s <= tr.length(); s += 0.173) {
                Frame f = tr.frameAt(s);
                assertEquals(1.0, f.t().length(), 1e-9);
                assertEquals(1.0, f.n().length(), 1e-9);
                assertEquals(1.0, f.b().length(), 1e-9);
                assertEquals(0.0, f.t().dot(f.n()), 1e-9);
                assertEquals(0.0, f.t().dot(f.b()), 1e-9);
                assertEquals(0.0, f.n().dot(f.b()), 1e-9);
                // 右手系: B = T × N
                assertEquals(0.0, f.t().cross(f.n()).sub(f.b()).length(), 1e-9);
            }
        }
    }

    @Test
    void arcLengthMatchesTheGeometry() {
        // 半径 10 の完全なループの弧長は 2πR（直線 40 を足す）
        Track tr = TestTracks.loopTrack(10, SurfaceType.ICE);
        assertEquals(40 + 2 * Math.PI * 10, tr.length(), 5e-3); // エルミートは円そのものでない（相対 2e-5 の差）
        // s で引いた位置の間の距離が、s の差とほぼ同じ（弦と弧の差だけ）
        double ds = 0.05;
        for (double s = 0; s + ds < tr.length(); s += 1.37) {
            double d = tr.positionAt(s).distance(tr.positionAt(s + ds));
            assertEquals(ds, d, 1e-4, "s=" + s);
        }
    }

    @Test
    void loopHasTheRightShapeAndTopFacesDown() {
        double r = 10;
        Track tr = TestTracks.loopTrack(r, SurfaceType.ICE);
        Frame bottom = tr.frameAt(20);
        assertEquals(0, bottom.pos().y(), 1e-6);
        assertEquals(1, bottom.n().y(), 1e-6);
        Frame mid = tr.frameAt(20 + Math.PI * r); // ループの半分
        assertEquals(2 * r, mid.pos().y(), 1e-3, "頂上は直径の高さ");
        assertEquals(-1.0, mid.n().y(), 1e-3, "頂上では上が下を向く（逆さ）");
        assertEquals(1.0 / r, mid.kN(), 2e-3, "曲率は 1/R（内側＝法線の向きへ曲がる）");
        assertEquals(0, mid.kB(), 1e-3);
        assertEquals(0, mid.tau(), 1e-3);
        Frame end = tr.frameAt(20 + 2 * Math.PI * r);
        assertEquals(1, end.n().y(), 1e-3, "出口はまた上向き");
        assertEquals(0, end.pos().y(), 1e-3);
    }

    @Test
    void bankingTiltsTheNormalTowardsTheRequestedSide() {
        TrackBuilder b = new TrackBuilder(TestTracks.origin());
        b.add(Pieces.straight(b.pose(), 10, 0, 8, SurfaceType.ICE));
        b.add(Pieces.straight(b.pose(), 20, 90, 8, SurfaceType.ICE)); // 右へ 90° 倒れる = 壁
        Track tr = b.build("bank", false);
        Frame f = tr.frameAt(tr.length());
        // +z 向きの右は -x。面の法線は右（-x）を向く
        assertEquals(-1.0, f.n().x(), 1e-6);
        assertEquals(0.0, f.n().y(), 1e-6);
        // 道の上のひねり（tau）は途中で出て、両端では 0
        assertEquals(0, tr.frameAt(10.0).tau(), 1e-9);
        assertTrue(Math.abs(tr.frameAt(20.0).tau()) > 0.05);
    }

    @Test
    void wallRunStaysHorizontalAndWallIsVertical() {
        Track tr = TestTracks.wallTrack(20, 180, SurfaceType.NORMAL);
        double maxN = 0, minY = 1e9, maxY = -1e9;
        for (double s = 0; s <= tr.length(); s += 0.2) {
            Frame f = tr.frameAt(s);
            minY = Math.min(minY, f.pos().y());
            maxY = Math.max(maxY, f.pos().y());
        }
        assertEquals(0, minY, 1e-6);
        assertEquals(0, maxY, 1e-6);
        // 壁の区間の途中で法線は水平（ほぼ |n.y| < 0.01）
        Piece wall = null;
        boolean found = false;
        for (double s = 0; s <= tr.length(); s += 0.5) {
            Frame f = tr.frameAt(s);
            if (Math.abs(f.n().y()) < 0.01) found = true;
        }
        assertTrue(found);
    }

    @Test
    void closedTrackWrapsSmoothly() {
        Track tr = TestTracks.oval(30, 15, SurfaceType.ICE);
        assertTrue(tr.closed());
        assertEquals(2 * 30 + 2 * Math.PI * 15, tr.length(), 5e-3);
        Frame a = tr.frameAt(tr.length() - 1e-7), b = tr.frameAt(1e-7);
        assertEquals(0, a.pos().distance(b.pos()), 1e-5);
        assertEquals(0, a.t().sub(b.t()).length(), 1e-5);
        assertEquals(0, a.n().sub(b.n()).length(), 1e-5);
        assertEquals(tr.frameAt(5).pos().distance(tr.frameAt(5 + tr.length()).pos()), 0, 1e-9);
    }

    @Test
    void jointsBetweenPiecesAreContinuous() {
        TrackBuilder b = new TrackBuilder(TestTracks.origin());
        SurfaceType s = SurfaceType.BLUE_ICE;
        List<Double> joints = new ArrayList<>();
        Piece[] pieces = new Piece[]{
                Pieces.straight(b.pose(), 15, 0, 8, s),
        };
        b.add(pieces[0]);
        joints.add(0.0);
        Piece p2 = Pieces.curve(b.pose(), 12, 90, 25, 8, s);
        b.add(p2);
        Piece p3 = Pieces.helix(b.pose(), 14, 1.0, 8, 20, 8, s);
        b.add(p3);
        Piece p4 = Pieces.loop(b.pose(), 8, 6, 8, s);
        b.add(p4);
        Piece p5 = Pieces.jumpRamp(b.pose(), 12, 20, 8, s);
        b.add(p5);
        Track tr = b.build("mix", false);
        // 終点の姿勢が、道の終わりのフレームと一致
        Frame end = tr.frameAt(tr.length());
        assertEquals(0, end.pos().distance(p5.end().pos()), 1e-6);
        assertEquals(0, end.t().sub(p5.end().t()).length(), 1e-6);
        assertEquals(0, end.n().sub(p5.end().normal()).length(), 1e-3);
        // 全体で、位置・フレームが連続（隣り合う 0.01 の位置で飛ばない）
        double ds = 0.01;
        Frame prev = tr.frameAt(0);
        for (double x = ds; x <= tr.length(); x += ds) {
            Frame f = tr.frameAt(x);
            assertEquals(ds, f.pos().distance(prev.pos()), 1e-3, "位置の飛び s=" + x);
            assertTrue(f.t().dot(prev.t()) > 1 - 1e-3, "接線の飛び s=" + x);
            assertTrue(f.n().dot(prev.n()) > 1 - 1e-3, "法線の飛び s=" + x);
            prev = f;
        }
        // 継ぎ目の両側（点の位置）で、エルミート自体は接線が連続
        for (int k = 1; k < tr.segmentCount(); k++) {
            double sk = tr.nodeArc(k);
            Frame lo = tr.frameAt(sk - 1e-6), hi = tr.frameAt(sk + 1e-6);
            assertEquals(0, lo.pos().distance(hi.pos()), 1e-4);
            assertTrue(lo.t().dot(hi.t()) > 1 - 1e-6, "k=" + k);
            assertTrue(lo.n().dot(hi.n()) > 1 - 1e-6, "k=" + k);
        }
    }

    @Test
    void orientationQuaternionMapsLocalAxes() {
        Track tr = TestTracks.loopTrack(10, SurfaceType.ICE);
        Frame f = tr.frameAt(20 + Math.PI * 10);
        Quat q = f.orientation();
        assertEquals(0, q.rotate(Vec3.Z).sub(f.t()).length(), 1e-9, "ローカル +Z は前");
        assertEquals(0, q.rotate(Vec3.Y).sub(f.n()).length(), 1e-9, "ローカル +Y は上");
        assertEquals(0, q.rotate(Vec3.X).sub(f.b().neg()).length(), 1e-9, "ローカル +X は左");
    }

    @Test
    void segmentIntersectionLandsOnTheTopSideOnly() {
        Track tr = TestTracks.straight(50, SurfaceType.ICE);
        Track.Hit down = tr.intersect(new Vec3(0, 3, 20), new Vec3(0.5, -1, 21));
        assertNotNull(down, "上から落ちると当たる");
        assertEquals(20.75, down.s(), 0.01);
        assertEquals(0.375, down.u() * -1, 0.01); // 右は -x
        assertNull(tr.intersect(new Vec3(0, -3, 20), new Vec3(0, 1, 20)), "下から上へは通り抜ける");
        assertNull(tr.intersect(new Vec3(6, 3, 20), new Vec3(6, -1, 20)), "幅の外");
    }

    @Test
    void renamingARoadKeepsTheLinksToIt() {
        String over = "minecraft:overworld", nether = "minecraft:the_nether";
        Track road = TestTracks.straight(40, SurfaceType.ICE).withJunctions(List.of(
                new Track.Junction(10, "b", 1, true, "p1", null),
                new Track.Junction(20, "b", 2, true, "p2", nether),
                new Track.Junction(30, "c", 3, true, "p3", null)));
        Track same = road.relinked(over, over, "b", "z");
        assertEquals(List.of("z", "b", "c"), same.junctions().stream().map(Track.Junction::targetTrack).toList(), "同じ名前でも、別の次元の道へのつながりは変えない");
        assertEquals(new Track.Junction(10, "z", 1, true, "p1", null), same.junctions().get(0));
        Track other = road.relinked(over, nether, "b", "z");
        assertEquals(List.of("b", "z", "c"), other.junctions().stream().map(Track.Junction::targetTrack).toList());
        assertSame(road, road.relinked(over, over, "x", "z"), "つながりが無ければ、そのまま");
    }

    @Test
    void junctionsAreJustData() {
        List<Track.Node> nodes = List.of(
                Track.Node.auto(Vec3.ZERO, Vec3.Y, 8, SurfaceType.ICE),
                Track.Node.auto(new Vec3(0, 0, 20), Vec3.Y, 8, SurfaceType.ICE));
        Track tr = new Track("a", false, nodes, List.of(new Track.Junction(10, "b", 0, true, "portal1")));
        assertEquals("b", tr.junctions().get(0).targetTrack());
        assertTrue(tr.junctions().get(0).viaPortal());
    }
}
