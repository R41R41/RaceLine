package io.github.r41r41.raceline.core.motion;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.Track;

/**
 * 道の上の動きの状態（可変。1 つの乗り物に 1 つ）。サーバーと手元で同じ入力から同じ状態になる。
 * 道に乗っている間は (s, u, h) と面の中の速度 (vt, vb)・向き heading が正で、
 * 離れている間（onTrack=false）はワールドの pos / vel / headingVec が正。
 */
public final class MotionState {
    public Track track;
    public boolean onTrack;
    /** 弧長・横（右が正）・面からの高さ（道に乗っている間は 0）。 */
    public double s, u, h;
    /** 面の中の速度。vt は進む向き T、vb は横 B（右が正）。ブロック/tick。 */
    public double vt, vb;
    /** 面の中の向き（ハンドルの角度）。T から B へ回した角（ラジアン）。右へ向くと正。 */
    public double heading;
    /**
     * 向きの角速度（ラジアン/tick）。滑る路面のボートだけが使う（バニラの AbstractBoat.deltaRotation。ハンドルで足し、slip を掛けて減る）。
     * 舗装では 0。ネットで同期する時は heading と一緒に渡す（無いと舵の勢いが 0 に戻る）。
     */
    public double yawRate;
    /** 閉じた道で何周したか（s が全長を越えるたびに +1、戻ると -1）。ポータルで別の道へ移ると 0 から数え直す。 */
    public int laps;
    /**
     * 進んだ距離（{@link #progress()}）へ足す値。ポータルで別の道へ移った時、距離が途切れず続くように決める（普通は 0）。
     * レースの門の順・周回・飛びの判定は、この続いた距離を見る。
     */
    public double progressBase;
    /** ポータルを通り抜けた回数（この乗りの間）。レースが「位置が飛んだ」事を知るために使う。 */
    public int portals;
    /** 離れている間のワールドの状態。 */
    public Vec3 pos = Vec3.ZERO, vel = Vec3.ZERO, headingVec = Vec3.Z;
    /** 離れている間の「上」（離れた時の面の法線から世界の上へ少しずつ戻す。描画用）。 */
    public Vec3 upHint = Vec3.Y;
    public int airTicks;
    /** 最後に計算した面を押す力（観測用。負になると離れる）。 */
    public double lastNormalForce;
    public long tick;

    /** 道の上の指定の位置・速さで始める。heading は T からの角。 */
    public static MotionState onTrack(Track track, double s, double u, double vt, double vb, double heading) {
        MotionState st = new MotionState();
        st.track = track;
        st.onTrack = true;
        st.s = track.wrap(s);
        st.u = u;
        st.vt = vt;
        st.vb = vb;
        st.heading = heading;
        return st;
    }

    /**
     * ワールドの位置・速度から、道へ乗せる（最寄りの面の上、横が幅の内、高さが maxH 以内なら乗る。外なら null）。
     * forward は向きたい方向（ゼロなら速度の向き）。
     */
    public static MotionState fromWorld(Track track, Vec3 p, Vec3 v, Vec3 forward, double maxH) {
        Track.Projection pr = track.nearest(p, maxH + track.nodes().stream().mapToDouble(Track.Node::width).max().orElse(8) + 2);
        if (pr == null) return null;
        Frame f = track.frameAt(pr.s());
        if (Math.abs(pr.u()) > f.width() / 2 || Math.abs(pr.h()) > maxH) return null;
        Vec3 dir = forward.lengthSq() > 1e-12 ? forward : v;
        double ht = dir.dot(f.t()), hb = dir.dot(f.b());
        double psi = (ht == 0 && hb == 0) ? 0 : StrictMath.atan2(hb, ht);
        MotionState st = onTrack(track, pr.s(), pr.u(), v.dot(f.t()), v.dot(f.b()), psi);
        return st;
    }

    public MotionState copy() {
        MotionState c = new MotionState();
        c.track = track;
        c.onTrack = onTrack;
        c.s = s;
        c.u = u;
        c.h = h;
        c.vt = vt;
        c.vb = vb;
        c.heading = heading;
        c.yawRate = yawRate;
        c.laps = laps;
        c.progressBase = progressBase;
        c.portals = portals;
        c.pos = pos;
        c.vel = vel;
        c.headingVec = headingVec;
        c.upHint = upHint;
        c.airTicks = airTicks;
        c.lastNormalForce = lastNormalForce;
        c.tick = tick;
        return c;
    }

    /** 続いた距離（周回・ポータルをまたいで増え続ける）。閉じた道は laps × 全長 + s、開いた道は s、どちらも progressBase を足す。 */
    public double progress() {
        return progressBase + (track.closed() ? laps * track.length() + s : s);
    }

    /** 速さ（面の中、または空中のワールド）。 */
    public double speed() {
        return onTrack ? Math.hypot(vt, vb) : vel.length();
    }
}
