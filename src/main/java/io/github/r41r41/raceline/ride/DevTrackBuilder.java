package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.piece.Pieces;
import io.github.r41r41.raceline.core.piece.Pose;
import io.github.r41r41.raceline.core.piece.TrackBuilder;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;

/**
 * The development circuit used when {@code -Draceline.devTrack=true}. Pure geometry (no Minecraft classes) so it can be tested.
 *
 * <p>Layout, starting at the origin heading +Z (south): a long start straight, a vertical loop (offset 10 to the left so the
 * exit clears the entry), a banked 180-degree right turn, a short straight, a wall-run S-bend, then a closing straight and a
 * 180-degree turn sized so the lap closes exactly. Straights and the loop are ice; the banked turn and the walls are magnet
 * (ice cannot hold a wall at boat speed, see {@link SurfaceType}).
 */
public final class DevTrackBuilder {
    private DevTrackBuilder() {}

    public static final String ID = "dev_circuit";
    public static final double WIDTH = 10;

    public static Track build(Vec3 origin) {
        SurfaceType ice = SurfaceType.ICE, mag = SurfaceType.MAGNET;
        Pose start = Pose.start(origin, Vec3.Z, Vec3.Y);
        TrackBuilder b = new TrackBuilder(start);
        b.add(Pieces.straight(b.pose(), 90, 0, WIDTH, ice));
        b.add(Pieces.loop(b.pose(), 14, -10, WIDTH, ice));
        b.add(Pieces.straight(b.pose(), 30, 0, WIDTH, ice));
        b.add(Pieces.curve(b.pose(), 70, 180, 25, WIDTH, mag));
        b.add(Pieces.straight(b.pose(), 20, 0, WIDTH, mag));
        b.add(Pieces.wallRun(b.pose(), 22, 40, 25, 90, WIDTH, mag));
        b.add(Pieces.wallRun(b.pose(), 22, -40, 25, 90, WIDTH, mag));
        b.add(Pieces.straight(b.pose(), 20, 0, WIDTH, ice));
        // Close the lap: the pose now heads -Z at some lateral offset x2 < 0 and depth z2; walk back to the start's z, then U-turn.
        Pose p = b.pose();
        double dz = p.pos().z() - origin.z();
        double dx = origin.x() - p.pos().x();
        if (dz < 1 || dx < 8) throw new IllegalStateException("dev track does not close: dz=" + dz + " dx=" + dx);
        b.add(Pieces.straight(b.pose(), dz, 0, WIDTH, ice));
        b.add(Pieces.curve(b.pose(), dx / 2, 180, 0, WIDTH, mag));
        return b.build(ID, true);
    }
}
