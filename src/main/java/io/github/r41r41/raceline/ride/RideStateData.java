package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.track.Track;
import net.minecraft.network.FriendlyByteBuf;

/** Wire form of a ride session: enough to rebuild the whole {@link MotionState} (so the server can take over). */
public record RideStateData(int entityId, boolean active, String trackId, int profile,
                            boolean onTrack, double s, double u, double h, double vt, double vb, double heading,
                            int laps, int airTicks, Vec3 pos, Vec3 vel, Vec3 headingVec, Vec3 upHint,
                            double progressBase, int portals, double yawRate) {

    public static final RideStateData EMPTY_POINT = null;

    public static RideStateData inactive(int entityId) {
        return new RideStateData(entityId, false, "", 0, false, 0, 0, 0, 0, 0, 0, 0, 0,
                Vec3.ZERO, Vec3.ZERO, Vec3.Z, Vec3.Y, 0, 0, 0);
    }

    public static RideStateData of(int entityId, RideSession ses) {
        MotionState st = ses.state;
        return new RideStateData(entityId, true, ses.trackId, RideProfiles.idOf(ses.profile),
                st.onTrack, st.s, st.u, st.h, st.vt, st.vb, st.heading, st.laps, st.airTicks,
                st.pos, st.vel, st.headingVec, st.upHint, st.progressBase, st.portals, st.yawRate);
    }

    public MotionState toState(Track track) {
        MotionState st = new MotionState();
        st.track = track;
        st.onTrack = onTrack;
        st.s = s;
        st.u = u;
        st.h = h;
        st.vt = vt;
        st.vb = vb;
        st.heading = heading;
        st.laps = laps;
        st.progressBase = progressBase;
        st.portals = portals;
        st.yawRate = yawRate;
        st.airTicks = airTicks;
        st.pos = pos;
        st.vel = vel;
        st.headingVec = headingVec;
        st.upHint = upHint;
        return st;
    }

    public VehicleProfile profileObject() { return RideProfiles.byId(profile); }

    public void write(FriendlyByteBuf b) {
        b.writeVarInt(entityId);
        b.writeBoolean(active);
        if (!active) return;
        b.writeUtf(trackId, 128);
        b.writeByte(profile);
        b.writeBoolean(onTrack);
        b.writeDouble(s);
        b.writeDouble(u);
        b.writeDouble(h);
        b.writeDouble(vt);
        b.writeDouble(vb);
        b.writeDouble(heading);
        b.writeVarInt(laps);
        b.writeVarInt(airTicks);
        writeVec(b, pos);
        writeVec(b, vel);
        writeVec(b, headingVec);
        writeVec(b, upHint);
        b.writeDouble(progressBase);
        b.writeVarInt(portals);
        b.writeDouble(yawRate);
    }

    public static RideStateData read(FriendlyByteBuf b) {
        int id = b.readVarInt();
        if (!b.readBoolean()) return inactive(id);
        String track = b.readUtf(128);
        int profile = b.readByte();
        boolean onTrack = b.readBoolean();
        double s = b.readDouble(), u = b.readDouble(), h = b.readDouble(), vt = b.readDouble(), vb = b.readDouble(), heading = b.readDouble();
        int laps = b.readVarInt(), air = b.readVarInt();
        Vec3 pos = readVec(b), vel = readVec(b), hv = readVec(b), up = readVec(b);
        double base = b.readDouble();
        int portals = b.readVarInt();
        double yawRate = b.readDouble();
        return new RideStateData(id, true, track, profile, onTrack, s, u, h, vt, vb, heading, laps, air, pos, vel, hv, up, base, portals, yawRate);
    }

    public boolean sane() {
        return Double.isFinite(s) && Double.isFinite(u) && Double.isFinite(h) && Double.isFinite(vt) && Double.isFinite(vb)
                && Double.isFinite(heading) && Double.isFinite(progressBase) && Double.isFinite(yawRate) && pos.isFinite() && vel.isFinite() && headingVec.isFinite() && upHint.isFinite();
    }

    private static void writeVec(FriendlyByteBuf b, Vec3 v) {
        b.writeDouble(v.x());
        b.writeDouble(v.y());
        b.writeDouble(v.z());
    }

    private static Vec3 readVec(FriendlyByteBuf b) {
        return new Vec3(b.readDouble(), b.readDouble(), b.readDouble());
    }
}
