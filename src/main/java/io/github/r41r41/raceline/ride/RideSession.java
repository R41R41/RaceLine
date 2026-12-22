package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.core.math.Quat;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.VehicleProfile;

import java.util.UUID;

/**
 * One entity's on-track state. {@link #state} is non-null exactly while the entity is ridden by the road
 * (on the band, or in the ballistic air phase that may land back on it).
 *
 * <p>The side that decides the motion ({@link #authority}) steps {@code state}; the other sides hold a mirror
 * that is overwritten by payloads. Orientation fields are for rendering and for positioning riders.
 *
 * <p>Convention while a session is active: every yaw number on the entity (vehicle yaw, body yaw, a rider's look yaw)
 * is relative to the road frame's forward axis T (0 = along T, positive = to the right), and pitch is relative to the
 * surface. The client converts the local player's look from/to world numbers at session start/end.
 */
public final class RideSession {
    public MotionState state;
    public VehicleProfile profile;
    public String trackId;
    public boolean authority;
    /** The player whose client owns the motion (server mirrors only). */
    public UUID controller;

    /** End-of-previous-tick world position (start of the capture segment). */
    public Vec3 lastPos;
    /** Game time of the last tick this entity was looked at. After a pause (it sat in a vehicle) {@link #lastPos} is an old place, not a movement. */
    public long lookedTick = -1;
    /** The game itself put the entity somewhere: a ride that begins up to this game time begins from standstill (the way there is not a speed). */
    public long stillUntil = -1;
    /** Level game time of the last update (stepped, or mirrored from a payload). */
    public long updateTick;
    public long startTick;
    /** Game time of the last discontinuity of the reference frame (start of session, landing). */
    public long reanchorTick = -1;
    /** Do not capture this track again before this game time. */
    public String cooldownTrack;
    public long cooldownUntil;

    /** Vehicle orientation (heading based) of the previous / current tick. Local axes: +X left, +Y up, +Z forward. */
    public Quat prevVeh = Quat.IDENTITY, curVeh = Quat.IDENTITY;
    /** Road frame orientation (no heading) of the previous / current tick; the camera follows this. */
    public Quat prevFrame = Quat.IDENTITY, curFrame = Quat.IDENTITY;
    /** Heading as a yaw number relative to the frame's forward axis (degrees). */
    public double prevHeadingDeg, headingDeg;

    public boolean active() { return state != null; }

    public void pushOrientation(Quat veh, Quat frame, double headingDegNew, boolean fresh) {
        if (fresh) {
            prevVeh = veh;
            prevFrame = frame;
            prevHeadingDeg = headingDegNew;
        } else {
            prevVeh = curVeh;
            prevFrame = curFrame;
            prevHeadingDeg = headingDeg;
        }
        curVeh = veh;
        curFrame = frame;
        headingDeg = headingDegNew;
    }

    public void clear() {
        state = null;
        controller = null;
        authority = false;
    }
}
