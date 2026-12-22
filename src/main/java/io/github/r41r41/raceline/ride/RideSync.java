package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.TrackMotion;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.Track;
import net.minecraft.world.entity.Entity;

/** Applies a received {@link RideStateData} to an entity's session (server mirror of a client-driven ride, or a client display). */
public final class RideSync {
    private RideSync() {}

    /** Returns false if the data cannot be used (unknown track, bad numbers). */
    public static boolean apply(Entity e, RideStateData d, Track track, long now, UUIDHolder controller) {
        if (track == null || !d.sane()) return false;
        RideSession s = RideRuntime.session(e, true);
        boolean fresh = s.state == null;
        boolean wasAir = !fresh && !s.state.onTrack;
        boolean otherTrack = !fresh && !d.trackId().equals(s.trackId);
        double before = fresh || otherTrack ? Double.NaN : RideApi.progress(s.state);
        MotionState st = d.toState(track);
        TrackMotion.WorldPose wp = TrackMotion.toWorld(st);
        Frame ref = track.frameAt(st.s);
        Vec3 hv = st.onTrack ? ref.headingVector(st.heading) : st.headingVec;
        double psi = st.onTrack ? st.heading : StrictMath.atan2(hv.dot(ref.b()), hv.dot(ref.t()));
        s.state = st;
        s.trackId = d.trackId();
        s.profile = d.profileObject();
        s.authority = false;
        s.updateTick = now;
        if (fresh) s.startTick = now;
        if (fresh || otherTrack || (wasAir && st.onTrack)) s.reanchorTick = now;
        s.pushOrientation(wp.orientation(), ref.orientation(), RideMath.wrapDeg(psi / RideMath.DEG), fresh);
        if (controller != null) s.controller = controller.uuid();
        if (fresh || otherTrack) RideApi.fireStart(e, st);
        RideApi.fireProgress(e, st, Double.isNaN(before) ? RideApi.progress(st) : before);
        return true;
    }

    /** Small holder so callers without a player can pass null. */
    public record UUIDHolder(java.util.UUID uuid) {}
}
