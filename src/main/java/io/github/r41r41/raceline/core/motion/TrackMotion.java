package io.github.r41r41.raceline.core.motion;

import io.github.r41r41.raceline.core.math.Quat;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;

/**
 * 道の上の乗り物の動き。Minecraft に頼らない。1 tick = 1/20 秒。
 * 決まった状態と入力から必ず同じ結果を出す（乱数・時刻なし。三角関数は StrictMath）。
 *
 * <h3>物理の選び方</h3>
 * <ul>
 *   <li>重力は世界の下向き 0.04 ブロック/tick²（旧 SurfaceMotion.java:26）。面の傾きに沿った成分だけが速さを変える。</li>
 *   <li>面を押す力 Fn = ṡ(vt·kN − vb·τ) + G·N_y（向心の分 + 重力の法線の分。N_y は面の法線の世界の上向き成分）。
 *       Fn < 0 になった tick で道から離れる。ループの頂上（N_y = -1、kN = 1/R）では v²/R ≥ G → v² ≥ G·R が境（理論と同じ）。
 *       旧 RibbonMotion.java:83 の press と同じ考え。MAGNET は常に面へ引くので離れない。</li>
 *   <li>1 tick を固定 {@value #SUBSTEPS} 分割（刻みは変えない＝決定的）。各刻みは
 *       「重力の半分 → 中点のフレームで s・u を進める → 速度を新しいフレームへ回す（大きさは保つ）→ 重力の半分」。
 *       速度を大きさを保ったまま回すのは旧 SurfaceMotion.java:160-168 と同じ。拘束の力は仕事をしないので、
 *       抵抗・推力が無ければエネルギーは増えない（kick-drift-kick で誤差は刻みの 2 乗）。</li>
 *   <li>面の中の動き: 氷・青氷はバニラの式（{@link #slideForces}: 速度の全体に slip、角速度、推力は向きへ）。
 *       それ以外（舗装・吸着・加速床）は 抵抗 → 横のつかみ（面を押す力で上限）→ 推力。
 *       横のつかみに面を押す力を使うので、壁走りは「速さで押し付けられるぶんだけ落ちない」（壁の暴走者と同じ）。</li>
 *   <li>離れた後はワールドの弾道。着地は、動いた線分と帯（表側）の交差で見る（{@link Track#intersect}）。</li>
 * </ul>
 */
public final class TrackMotion {
    private TrackMotion() {}

    /** 世界の下向きの重力（ブロック/tick²）。旧 SurfaceMotion.java:26 と同じ。 */
    public static final double GRAVITY = 0.04;
    /** 帯の縁の壁の高さ（ブロック）。見た目（TrackMesher.WALL_H）もこの高さ。空中の乗り物は壁に当たらない（越えられる）。 */
    public static final double WALL_HEIGHT = 1.0;
    /** 1 tick の刻み。固定（変えると結果が変わる）。 */
    public static final int SUBSTEPS = 4;

    public enum Event { NONE, LANDED, DETACHED, EDGE_EXIT, EXITED_END, EXITED_START }

    /** 描画・カメラ用。道の上でも空中でも、ワールドの位置・速度・向きを返す。frame は道の上の時だけ。 */
    public record WorldPose(Vec3 pos, Vec3 vel, Quat orientation, Frame frame) {}

    /** 1 tick 進める。st を書き換え、この tick で起きた主な出来事を返す。 */
    public static Event step(MotionState st, Input in, VehicleProfile p) {
        Event ev = Event.NONE;
        double dt = 1.0 / SUBSTEPS;
        for (int i = 0; i < SUBSTEPS; i++) {
            Event e = st.onTrack ? groundStep(st, in, p, dt, i) : airStep(st, p, dt);
            if (e != Event.NONE) ev = e;
        }
        st.tick++;
        return ev;
    }

    // ------------------------------------------------------------------ 変換（描画とカメラ）

    /** 状態からワールドの位置・速度・向きを出す。 */
    public static WorldPose toWorld(MotionState st) {
        if (st.onTrack) {
            Frame f = st.track.frameAt(st.s);
            Vec3 fwd = f.headingVector(st.heading);
            Vec3 vel = f.t().scale(st.vt).add(f.b().scale(st.vb));
            return new WorldPose(f.at(st.u, st.h), vel, orient(fwd, f.n()), f);
        }
        return new WorldPose(st.pos, st.vel, orient(st.headingVec, st.upHint), null);
    }

    private static Quat orient(Vec3 forward, Vec3 up) {
        Vec3 f = forward.normalizeOr(Vec3.Z);
        Vec3 n = up.rejectFrom(f).normalizeOr(f.anyPerpendicular());
        return Quat.fromBasis(n.cross(f), n, f);
    }

    // ------------------------------------------------------------------ 道の上

    private static Event groundStep(MotionState st, Input in, VehicleProfile p, double dt, int sub) {
        Track tr = st.track;
        Vec3 g = new Vec3(0, -GRAVITY, 0);
        Frame f0 = tr.frameAt(st.s);

        // 重力の半分（面に沿う成分だけ）
        st.vt += 0.5 * dt * g.dot(f0.t());
        st.vb += 0.5 * dt * g.dot(f0.b());
        Vec3 v = f0.t().scale(st.vt).add(f0.b().scale(st.vb));
        Vec3 h = f0.headingVector(st.heading);

        // 中点のフレームで進める
        double den0 = Math.max(0.2, 1.0 - st.u * f0.kB());
        double sm = st.s + 0.5 * dt * st.vt / den0;
        Frame fm = tr.frameAt(sm);
        double denM = Math.max(0.2, 1.0 - st.u * fm.kB());
        double ds = dt * v.dot(fm.t()) / denM;
        double du = dt * v.dot(fm.b());
        double sNew = st.s + ds;
        double uNew = st.u + du;

        // 開いた道の端
        if (!tr.closed() && (sNew > tr.length() || sNew < 0)) {
            boolean end = sNew > tr.length();
            double edge = end ? tr.length() : 0;
            double frac = Math.abs(ds) < 1e-15 ? 0 : Math.min(1, Math.abs(sNew - edge) / Math.abs(ds));
            Frame fe = tr.frameAt(edge);
            leave(st, fe.at(st.u + du * (1 - frac), 0).add(v.scale(dt * frac)), v, h, fe.n());
            return end ? Event.EXITED_END : Event.EXITED_START;
        }
        if (tr.closed()) {
            double len = tr.length();
            while (sNew >= len) { sNew -= len; st.laps++; }
            while (sNew < 0) { sNew += len; st.laps--; }
        }
        Frame f1 = tr.frameAt(sNew);

        // 速度と向きを新しい面へ回す（面の中の大きさは元の速さのまま）
        double vt1 = v.dot(f1.t()), vb1 = v.dot(f1.b());
        double sp = v.length(), pl = Math.hypot(vt1, vb1);
        if (pl > 1e-12) {
            double k = Math.min(sp / pl, 1.0 / 0.3);
            vt1 *= k;
            vb1 *= k;
        }
        double ht = h.dot(f1.t()), hb = h.dot(f1.b());
        double psi = (Math.abs(ht) + Math.abs(hb) < 1e-12) ? st.heading : StrictMath.atan2(hb, ht);

        // 面を押す力
        double den1 = Math.max(0.2, 1.0 - uNew * f1.kB());
        double sdot = vt1 / den1;
        double fn = sdot * (vt1 * f1.kN() - vb1 * f1.tau()) + GRAVITY * f1.n().y();
        st.lastNormalForce = fn;
        SurfaceType sf = f1.surface();

        // 帯の縁。壁のある側は、乗り物の幅ぶん内側で当たる（外へ向かう横の速さだけを 0 にし、進む向きの速さは残す）。
        // 壁の無い側は縁を越えると道から離れる。
        double halfW = f1.width() / 2;
        double lim = Math.max(0, halfW - p.halfWidth());
        int wall = 0; // 当たっている壁（右 1、左 -1）
        if (uNew > lim && f1.rails().right) {
            uNew = lim;
            if (vb1 > 0) vb1 = 0;
            wall = 1;
        } else if (uNew < -lim && f1.rails().left) {
            uNew = -lim;
            if (vb1 < 0) vb1 = 0;
            wall = -1;
        }
        if (Math.abs(uNew) > halfW) {
            leave(st, f1.at(uNew, 0), v, h, f1.n());
            return Event.EDGE_EXIT;
        }
        if (fn < 0 && sf.magnetPull <= 0) {
            leave(st, f1.at(uNew, 0), v, h, f1.n());
            return Event.DETACHED;
        }

        st.s = f1.s();
        st.u = uNew;
        st.h = 0;
        st.vt = vt1;
        st.vb = vb1;
        st.heading = psi;

        // 重力の残り半分
        st.vt += 0.5 * dt * g.dot(f1.t());
        st.vb += 0.5 * dt * g.dot(f1.b());

        vehicleForces(st, f1, in, p, dt, Math.max(0, fn) + sf.magnetPull, sub, wall);
        return Event.NONE;
    }

    /**
     * 乗り物の力。滑る路面（氷）はバニラの式（{@link #slideForces}）、それ以外は舗装のグリップ型。
     * pressure は面を押す力（吸着の引きを含む。舗装の横のつかみの上限に使う）。sub は 1 tick の中の刻みの番号。
     * wall は当たっている縁の壁（右 1、左 -1、無ければ 0）。
     */
    private static void vehicleForces(MotionState st, Frame f, Input in, VehicleProfile p, double dt, double pressure, int sub, int wall) {
        SurfaceType sf = f.surface();
        if (p.slides(sf)) {
            slideForces(st, sf, in, p, dt, sub);
            return;
        }
        st.yawRate = 0;
        // ハンドル
        double speed = Math.hypot(st.vt, st.vb);
        double rate = p.turnRate() / (1.0 + p.turnSpeedDamp() * speed);
        st.heading = wrapAngle(st.heading + in.steer() * rate * dt);

        // 抵抗（前も横も同じ割合で減る）。足す量は ×(1-ret^dt)/(1-ret) して、刻みを重ねると丸 1 tick の「v·ret + 推力」と一致させる（終端 = 推力/(1-ret)）
        double retTick = p.retention(sf);
        double ret = StrictMath.pow(retTick, dt);
        double k = (1 - retTick) < 1e-9 ? dt : (1 - ret) / (1 - retTick);
        st.vt *= ret;
        st.vb *= ret;

        double ch = StrictMath.cos(st.heading), sh = StrictMath.sin(st.heading);

        // 横のつかみ（向きに直交する成分を、面を押す力 × 係数 の上限まで消す）
        double grip = wall == 0 ? st.heading : gripAlongWall(st.heading, wall);
        double gc = StrictMath.cos(grip), gs = StrictMath.sin(grip);
        double lat = -st.vt * gs + st.vb * gc;
        double cap = p.lateralFriction() * pressure * dt;
        double dv = Math.max(-cap, Math.min(cap, lat));
        st.vt += gs * dv;
        st.vb -= gc * dv;

        // 推力（最高速の手前で絞る）
        double vf = st.vt * ch + st.vb * sh;
        double a = 0;
        if (in.throttle() > 0) {
            a = p.thrust() * in.throttle() * clamp01((p.maxSpeed() - vf) / (0.05 * p.maxSpeed()));
        } else if (in.throttle() < 0) {
            a = p.reverseThrust() * in.throttle() * clamp01((vf + 0.3 * p.maxSpeed()) / (0.05 * p.maxSpeed()));
        }
        st.vt += a * k * ch;
        st.vb += a * k * sh;

        // ブースト（道の前方向へ）
        st.vt += sf.boostAccel * k;
    }

    /** 壁へこの角度までで当たっている間は、壁に沿って滑る（つかみが速さを壁の方へ向け直さない）。 */
    private static final double WALL_SLIDE = Math.toRadians(45);

    /**
     * 壁に当たっている時の、つかみの向き。壁の方を向いたままだと、つかみが速さを壁へ向け直し、壁がその分を消すので、
     * 浅く当たっただけでも速さが毎 tick 削られて這うほど遅くなる（ずらした輪を前進だけで登ると起きた）。
     * そこで {@link #WALL_SLIDE} までは道の向きへ揃え、真正面（90°）で元の向きに戻す（正面から当たれば止まる）。
     */
    private static double gripAlongWall(double heading, int wall) {
        double sh = StrictMath.sin(heading), ch = StrictMath.cos(heading);
        if (sh * wall <= 0) return heading;                                 // 壁から離れる向き
        double a = StrictMath.atan2(Math.abs(sh), Math.abs(ch));             // 壁との角度 0〜90°
        double g = Math.max(0, a - WALL_SLIDE) * (Math.PI / 2) / (Math.PI / 2 - WALL_SLIDE);
        return wall * (ch >= 0 ? g : Math.PI - g);
    }

    /**
     * 滑る路面（氷・青氷）。バニラの 1 tick の式を {@value #SUBSTEPS} 刻みに分けて、刻みの合計が丸 1 tick の式になるようにしてある。
     * <p>ボート（AbstractBoat.java の floatBoat → controlBoat）:
     * v ← v·slip、ω ← ω·slip + 舵·1°、向き += ω（新しい ω）、v += 推力·向きの単位ベクトル（新しい向き）。
     * 刻みの中では、(1) 減り方は slip^dt、足す量は ×(1-slip^dt)/(1-slip) して、刻みを重ねると丸 1 tick の「v·slip + 推力」と一致する形にする。
     * (2) 向きは「その tick の終わりの ω」で 1/{@value #SUBSTEPS} ずつ回し、推力は tick の終わりの向きへ加える
     * （バニラは新しい向きで推力を足すので、その向きと一致する）。
     * <p>馬・徒歩（LivingEntity.java:2528・2571）: 加速 = 速さ属性 × 0.98 × 0.216 / slip³、1 tick に残る割合 = slip × 0.91。向きは舵で直接回す。
     */
    private static void slideForces(MotionState st, SurfaceType sf, Input in, VehicleProfile p, double dt, int sub) {
        double steer = in.steer(), thr = in.throttle();
        if (p.isBoat()) {
            double f = sf.slip;
            double rs = StrictMath.pow(f, dt);
            double k = (1 - f) < 1e-9 ? dt : (1 - rs) / (1 - f);
            double sg = steer * p.slideYawStep();
            double rem = 1.0 - sub * dt;                       // この刻みの前の、tick の残り
            double fr = StrictMath.pow(f, rem);
            double kr = (1 - f) < 1e-9 ? rem : (1 - fr) / (1 - f);
            double yawEnd = st.yawRate * fr + sg * kr;         // tick の終わりの ω（舵が tick の間一定なら刻みに依らず同じ）
            st.heading = wrapAngle(st.heading + yawEnd * dt);
            st.yawRate = st.yawRate * rs + sg * k;
            st.vt *= rs;
            st.vb *= rs;
            double a;
            if (thr > 0) a = p.slideThrust() * thr;
            else if (thr < 0) a = p.slideReverse() * thr;
            else a = steer != 0 ? p.slidePaddle() : 0;        // 舵だけ（バニラの 0.005）
            if (a != 0) {
                double psi = st.heading + yawEnd * (rem - dt);  // tick の終わりの向き
                st.vt += a * k * StrictMath.cos(psi);
                st.vb += a * k * StrictMath.sin(psi);
            }
        } else {
            st.yawRate = 0;
            double speed = Math.hypot(st.vt, st.vb);
            double rate = p.turnRate() / (1.0 + p.turnSpeedDamp() * speed);
            st.heading = wrapAngle(st.heading + steer * rate * dt);
            double f = sf.slip * 0.91;
            double rs = StrictMath.pow(f, dt);
            double k = (1 - rs) / (1 - f);
            st.vt *= rs;
            st.vb *= rs;
            double accel = p.livingSpeed() * 0.98 * 0.216 / (sf.slip * sf.slip * sf.slip);
            double a = thr > 0 ? accel * thr : thr < 0 ? accel * (p.reverseThrust() / p.thrust()) * thr : 0;
            st.vt += a * k * StrictMath.cos(st.heading);
            st.vb += a * k * StrictMath.sin(st.heading);
        }
    }

    private static void leave(MotionState st, Vec3 pos, Vec3 vel, Vec3 heading, Vec3 up) {
        st.onTrack = false;
        st.pos = pos;
        st.vel = vel;
        st.headingVec = heading;
        st.upHint = up;
        st.airTicks = 0;
        st.h = 0;
    }

    // ------------------------------------------------------------------ 空中

    private static Event airStep(MotionState st, VehicleProfile p, double dt) {
        double drag = StrictMath.pow(p.airDrag(), dt);
        st.yawRate *= StrictMath.pow(0.9, dt);   // バニラの空中は ω にも 0.9（AbstractBoat.java:549）
        Vec3 v = st.vel.scale(drag);
        v = new Vec3(v.x(), v.y() - 0.5 * GRAVITY * dt, v.z());
        Vec3 p1 = st.pos.add(v.scale(dt));
        v = new Vec3(v.x(), v.y() - 0.5 * GRAVITY * dt, v.z());
        st.airTicks++;
        st.upHint = st.upHint.lerp(Vec3.Y, 0.05 * dt).normalizeOr(Vec3.Y);

        Track.Hit hit = st.track.intersect(st.pos, p1);
        if (hit == null) {
            st.pos = p1;
            st.vel = v;
            return Event.NONE;
        }
        // 着地: 面へ向かう成分を消す（ふつうの着地。旧 SurfaceMotion.java:176-180）
        Frame f = st.track.frameAt(hit.s());
        double vn = v.dot(f.n());
        if (vn < 0) v = v.sub(f.n().scale(vn));
        Vec3 hv = st.headingVec;
        double ht = hv.dot(f.t()), hb = hv.dot(f.b());
        double psi;
        if (Math.abs(ht) + Math.abs(hb) > 1e-6) psi = StrictMath.atan2(hb, ht);
        else psi = StrictMath.atan2(v.dot(f.b()), v.dot(f.t()));
        st.onTrack = true;
        st.s = f.s();
        st.u = Math.max(-f.width() / 2, Math.min(f.width() / 2, hit.u()));
        st.h = 0;
        st.vt = v.dot(f.t());
        st.vb = v.dot(f.b());
        st.heading = psi;
        st.airTicks = 0;
        return Event.LANDED;
    }

    private static double clamp01(double x) { return x < 0 ? 0 : Math.min(x, 1); }

    private static double wrapAngle(double a) {
        while (a > Math.PI) a -= 2 * Math.PI;
        while (a < -Math.PI) a += 2 * Math.PI;
        return a;
    }
}
