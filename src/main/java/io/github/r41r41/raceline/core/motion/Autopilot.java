package io.github.r41r41.raceline.core.motion;

import io.github.r41r41.raceline.core.track.Frame;

/**
 * 道の中央を向いて走る簡単な操縦。確かめ（Validator）と試験が使う。
 * <ul>
 *   <li>舗装（と馬・徒歩）: 速度の向きが道からずれたら戻し、横にずれていたら中央へ向ける。曲がる道では面が回るぶん向きを合わせ直す。</li>
 *   <li>氷のボート: 速度は向きでは変わらず、推力でしか曲がれない。曲がるのに要る横の加速（v²·曲率 − 重力の横成分）を
 *       推力の横成分で出す向きを決め、その向きへ満舵の角加速の範囲でぴったり止まる形で回す。</li>
 * </ul>
 */
public final class Autopilot {
    private Autopilot() {}

    /** 氷のボートが先の曲がりを見る tick 数。 */
    static final double LOOKAHEAD_TICKS = 12;

    public static double steer(MotionState st, VehicleProfile p) {
        if (!st.onTrack) return 0;
        Frame f = st.track.frameAt(st.s);
        if (p.isBoat() && p.slides(f.surface())) return steerSlidingBoat(st, p, f);
        double beta = StrictMath.atan2(st.vb, Math.abs(st.vt) + 1e-6); // 速度の向きの T からのずれ
        double target = clamp(-0.5 * beta - 0.06 * st.u, -0.5, 0.5);
        double want = target - st.heading;
        double rate = p.turnRate() / (1.0 + p.turnSpeedDamp() * st.speed());
        return rate <= 1e-9 ? 0 : clamp(want / rate, -1, 1);
    }

    /**
     * 氷のボートが曲がる所では、推力の横成分が曲がる力のすべてなので、アクセルを離したままにはできない。
     * 曲がるのに推力の 2 割以上が要る所では全開にし、それ以外は base（保つ分）のまま。舗装・馬・徒歩は base のまま。
     */
    public static double throttle(MotionState st, VehicleProfile p, double base) {
        if (!st.onTrack || !p.isBoat()) return base;
        Frame f = st.track.frameAt(st.s);
        if (!p.slides(f.surface())) return base;
        return Math.abs(slideDemand(st, p, f)[0]) > 0.2 ? 1.0 : base;
    }

    /** [推力に対する横の加速の比（-1..1 に丸める前）, 速度の向き beta]。 */
    private static double[] slideDemand(MotionState st, VehicleProfile p, Frame f) {
        double sp = st.speed();
        double beta = StrictMath.atan2(st.vb, Math.abs(st.vt) + 1e-6);   // 速度の向き（T から B へ）
        // 横へ曲がるのに要る加速: 面の中の曲率ぶんの向心 − 重力の B 成分（内側へ傾いていれば重力が助ける）。
        // 先の曲がりを見て、曲がり始める前に向きを作る（ボートは向きを変えるのに時間がかかる）
        double sAhead = st.s + sp * LOOKAHEAD_TICKS;
        Frame fa = st.track.closed() ? st.track.frameAt(st.track.wrap(sAhead)) : st.track.frameAt(Math.min(st.track.length(), sAhead));
        double need = sp * sp * fa.kB() / Math.max(0.2, 1.0 - st.u * fa.kB()) + TrackMotion.GRAVITY * fa.b().y();
        // 中央へ戻す（速度の向きの目標 = 横の位置に比例して中央へ）
        double betaWant = clamp(-0.05 * st.u, -0.25, 0.25);
        double fb = 0.15 * sp * (betaWant - beta);
        double thrust = Math.max(p.slideThrust(), 1e-6);
        return new double[]{(need + fb) / thrust, beta};
    }

    /**
     * 壁沿いに走る操縦（氷のボート用）: 向きを道の進む向きへ揃えて全開で走り、曲がりは壁に当てて沿わせる。
     * 壁の無い道では外へ出る。曲がる所の向きの回りは面が回るぶんを足す。
     */
    public static double steerAlongWall(MotionState st, VehicleProfile p) {
        if (!st.onTrack) return 0;
        Frame f = st.track.frameAt(st.s);
        if (!(p.isBoat() && p.slides(f.surface()))) return steer(st, p);
        return yawTo(st, p, f, 0.0);
    }

    private static double steerSlidingBoat(MotionState st, VehicleProfile p, Frame f) {
        double[] d = slideDemand(st, p, f);
        double beta = d[1];
        double psiWant = beta + StrictMath.asin(clamp(d[0], -0.9, 0.9));
        return yawTo(st, p, f, psiWant);
    }

    /** 向き（T からの角）を psiWant へ、満舵の角加速の範囲でぴったり止まる形で回す舵。 */
    private static double yawTo(MotionState st, VehicleProfile p, Frame f, double psiWant) {
        double sp = st.speed();
        double den = Math.max(0.2, 1.0 - st.u * f.kB());

        double err = wrap(psiWant - st.heading);
        double alpha = p.slideYawStep();                                    // 満舵の角加速
        double omegaRel = Math.signum(err) * Math.sqrt(2 * 0.5 * alpha * Math.abs(err));
        double omegaWorld = omegaRel + sp * f.kB() / den;                   // 面が回るぶんを足す
        double slip = f.surface().slip;
        return clamp((omegaWorld - slip * st.yawRate) / alpha, -1, 1);
    }

    private static double wrap(double a) {
        while (a > Math.PI) a -= 2 * Math.PI;
        while (a < -Math.PI) a += 2 * Math.PI;
        return a;
    }

    private static double clamp(double x, double lo, double hi) { return Math.max(lo, Math.min(hi, x)); }
}
