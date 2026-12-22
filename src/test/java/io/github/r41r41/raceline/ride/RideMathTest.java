package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.core.math.Quat;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.TrackMotion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RideMathTest {
    @Test
    void yawPitchRoundTrip() {
        for (double yaw = -170; yaw <= 170; yaw += 34)
            for (double pitch = -80; pitch <= 80; pitch += 20) {
                Vec3 d = RideMath.dir(yaw, pitch);
                assertEquals(yaw, RideMath.yawOf(d), 1e-6);
                assertEquals(pitch, RideMath.pitchOf(d), 1e-6);
            }
    }

    /** The look stays right-handed on the loop top: turning the numbers to the right moves the view toward the frame's right (B). */
    @Test
    void lookIsFrameLocalEvenUpsideDown() {
        Track tr = DevTrackBuilder.build(new Vec3(0, 100, 0));
        // find the loop top: where the normal points down
        Frame top = null;
        for (double s = 0; s < tr.length(); s += 0.5) {
            Frame f = tr.frameAt(s);
            if (top == null || f.n().y() < top.n().y()) top = f;
        }
        assertTrue(top.n().y() < -0.99, "loop top normal " + top.n());
        Quat q = top.orientation();
        Vec3 right = q.rotate(RideMath.dir(90, 0));
        assertEquals(1.0, right.dot(top.b()), 1e-6, "yaw +90 must look along the frame's right axis");
        Vec3 down = q.rotate(RideMath.dir(0, 90));
        assertEquals(-1.0, down.dot(top.n()), 1e-6, "pitch +90 must look against the frame's up axis");
    }

    @Test
    void vehicleOrientationAlignsWithHeading() {
        Track tr = DevTrackBuilder.build(new Vec3(0, 100, 0));
        MotionState st = MotionState.onTrack(tr, 20, 0, 1.0, 0, 0.3);
        TrackMotion.WorldPose wp = TrackMotion.toWorld(st);
        Frame f = tr.frameAt(20);
        Vec3 fwd = wp.orientation().rotate(Vec3.Z);
        assertEquals(1.0, fwd.dot(f.headingVector(0.3)), 1e-6);
        assertEquals(1.0, wp.orientation().rotate(Vec3.Y).dot(f.n()), 1e-6);
    }
}
