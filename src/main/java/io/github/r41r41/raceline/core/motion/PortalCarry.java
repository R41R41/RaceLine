package io.github.r41r41.raceline.core.motion;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.Track;

/**
 * ポータルを通り抜けた時の、道の上の状態の写し。Minecraft にもポータルMOD にも頼らない（写しの数学だけ）。
 *
 * <p>道に乗っている乗り物は、ワールドの位置・速度・向きをポータルの変換で出口へ写し、向こうの道へ投影し直す。
 * 速さ・向き・舵の勢い（yawRate）は回転で保たれる。向こうの道の面に乗らない位置なら（出口の板が道の上にない）、
 * 空中の状態にして向こうの道へ着地できるようにする。
 *
 * <p>進んだ距離（{@link MotionState#progress}）は、接合の「つなぎ先 s」（hintS）を基準に続ける。つまり出口の道の s = hintS が、入った所の続きの距離。
 * 出口の先へ飛んで着地した時は、その分（s - hintS）だけ距離が進む。1 周の長さは、道の長さの足し算（Chain.length）と常に同じになり、
 * 線の場所が周ごとにずれない。
 */
public final class PortalCarry {
    private PortalCarry() {}

    /** 道の面の上とみなす高さ・横の余裕（ブロック）。 */
    public static final double ON_BAND_H = 0.6;
    public static final double ON_BAND_U = 0.5;

    /**
     * @param hintS 向こうの道の上で探し始める s（接合の targetS）
     * @return 向こうの道の状態。track は target。常に null でない
     */
    public static MotionState carry(MotionState src, Xform x, Track target, double hintS) {
        TrackMotion.WorldPose wp = TrackMotion.toWorld(src);
        Vec3 hv = src.onTrack ? wp.frame().headingVector(src.heading) : src.headingVec;
        Vec3 pos = x.point(wp.pos());
        Vec3 vel = x.vector(wp.vel());
        Vec3 hv2 = x.vector(hv).normalizeOr(vel.normalizeOr(Vec3.Z));
        double progress = src.progress();

        MotionState st = new MotionState();
        st.track = target;
        st.yawRate = src.yawRate;
        st.airTicks = src.airTicks;
        st.lastNormalForce = src.lastNormalForce;
        st.tick = src.tick;
        st.portals = src.portals + 1;
        st.laps = 0;

        double hint = Math.max(0, Math.min(target.length(), hintS));
        Track.Projection pr = target.project(pos, hint);
        Frame f = target.frameAt(pr.s());
        boolean inside = Math.abs(pr.u()) <= f.width() / 2 + ON_BAND_U && Math.abs(pr.h()) <= ON_BAND_H;
        if (src.onTrack && inside) {
            st.onTrack = true;
            st.s = f.s();
            st.u = Math.max(-f.width() / 2, Math.min(f.width() / 2, pr.u()));
            st.h = 0;
            st.vt = vel.dot(f.t());
            st.vb = vel.dot(f.b());
            double ht = hv2.dot(f.t()), hb = hv2.dot(f.b());
            st.heading = (Math.abs(ht) + Math.abs(hb) < 1e-9) ? 0 : StrictMath.atan2(hb, ht);
            st.progressBase = progress - hint;
        } else {
            st.onTrack = false;
            st.pos = pos;
            st.vel = vel;
            st.headingVec = hv2;
            st.upHint = (src.onTrack ? wp.frame().n() : src.upHint);
            st.upHint = x.vector(st.upHint).normalizeOr(Vec3.Y);
            st.s = f.s();
            st.progressBase = progress - hint;
        }
        return st;
    }
}
