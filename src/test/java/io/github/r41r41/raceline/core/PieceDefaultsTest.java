package io.github.r41r41.raceline.core;

import io.github.r41r41.raceline.core.motion.Validator;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.piece.Pieces;
import io.github.r41r41.raceline.core.piece.TrackBuilder;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.editor.model.PartKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The editor's parts, built with their default numbers on a walled road of ice (the editor's default road), must be drivable. */
class PieceDefaultsTest {
    static final VehicleProfile BOAT = VehicleProfile.ICE_BOAT;

    /** straight 60 + part + straight 40 on ice (walls on both sides, the default); entry speed v with the throttle that holds it. */
    static Validator.Report drive(PartKind k, SurfaceType sf, double v, double width) {
        TrackBuilder b = new TrackBuilder(TestTracks.origin());
        b.add(Pieces.straight(b.pose(), 60, 0, width, sf));
        b.add(k.build(b.pose(), k.defaults(), width, sf));
        b.add(Pieces.straight(b.pose(), 40, 0, width, sf));
        Track tr = b.build("p", false);
        double hold = Math.min(1, v * (1 - sf.slip) / BOAT.slideThrust());
        return Validator.run(tr, BOAT, v, 1, hold, 99, 4000);
    }

    @Test
    void wallRunsAndDownSlopesAreDrivableOnWalledIceWithTheirDefaults() {
        for (PartKind k : new PartKind[]{PartKind.WALL_LEFT, PartKind.WALL_RIGHT, PartKind.SLOPE_DOWN}) {
            for (double width : new double[]{6, 10}) {
                for (double v = 1.0; v <= 2.01; v += 0.25) {
                    Validator.Report r = drive(k, SurfaceType.ICE, v, width);
                    assertTrue(r.completed() && r.issues().isEmpty(), k.key() + " width " + width + " entry " + v + ": " + r);
                }
            }
        }
    }

    @Test
    void otherPartsStayDrivableOnWalledIceAtRaceSpeed() {
        // the loop and the jump need speed (1.5+ / 1.25+); the rest are fine from 1.0
        for (PartKind k : PartKind.values()) {
            double v0 = k == PartKind.LOOP ? 1.5 : k == PartKind.JUMP ? 1.5 : 1.0;
            for (double v = v0; v <= 2.01; v += 0.25) {
                Validator.Report r = drive(k, SurfaceType.ICE, v, 6);
                assertTrue(r.completed(), k.key() + " entry " + v + ": " + r);
                if (k != PartKind.JUMP) assertTrue(r.issues().isEmpty(), k.key() + " entry " + v + ": " + r);
            }
        }
    }
}
