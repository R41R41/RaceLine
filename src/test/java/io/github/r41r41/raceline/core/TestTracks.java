package io.github.r41r41.raceline.core;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.piece.Piece;
import io.github.r41r41.raceline.core.piece.Pieces;
import io.github.r41r41.raceline.core.piece.Pose;
import io.github.r41r41.raceline.core.piece.TrackBuilder;
import io.github.r41r41.raceline.core.track.Rails;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;

/** 試験用の道の作り方。 */
final class TestTracks {
    private TestTracks() {}

    static final double G = 0.04;
    /** 原点から +z へ進む、上が +y の姿勢（Minecraft の南向き）。 */
    static Pose origin() { return Pose.start(Vec3.ZERO, Vec3.Z, Vec3.Y); }

    static Track straight(double len, SurfaceType s) {
        return new TrackBuilder(origin()).add(Pieces.straight(origin(), len, 0, 8, s)).build("straight", false).withRails(Rails.NONE);
    }

    /** 直線 → ループ（半径 r、横ずれ 0）→ 直線。 */
    static Track loopTrack(double r, SurfaceType s) {
        TrackBuilder b = new TrackBuilder(origin());
        Piece a = Pieces.straight(b.pose(), 20, 0, 8, s);
        b.add(a);
        Piece l = Pieces.loop(b.pose(), r, 0, 8, s);
        b.add(l);
        b.add(Pieces.straight(b.pose(), 20, 0, 8, s));
        return b.build("loop", false).withRails(Rails.NONE);
    }

    /** 直線 → 壁走り（半径 r、angle 度）→ 直線。 */
    static Track wallTrack(double r, double angle, SurfaceType s) {
        TrackBuilder b = new TrackBuilder(origin());
        b.add(Pieces.straight(b.pose(), 10, 0, 8, s));
        b.add(Pieces.wallRun(b.pose(), r, angle, 45, 90, 8, s));
        b.add(Pieces.straight(b.pose(), 10, 0, 8, s));
        return b.build("wall", false).withRails(Rails.NONE);
    }

    /** 周回（直線 2 本と半円 2 つの小判形）。 */
    static Track oval(double straightLen, double r, SurfaceType s) {
        TrackBuilder b = new TrackBuilder(origin());
        b.add(Pieces.straight(b.pose(), straightLen, 0, 10, s));
        b.add(Pieces.curve(b.pose(), r, 180, 0, 10, s));
        b.add(Pieces.straight(b.pose(), straightLen, 0, 10, s));
        b.add(Pieces.curve(b.pose(), r, 180, 0, 10, s));
        return b.build("oval", true).withRails(Rails.NONE);
    }
}
