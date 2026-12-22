package io.github.r41r41.raceline.core.motion;

import io.github.r41r41.raceline.core.track.SurfaceType;

/**
 * 乗り物の性格表。数は 1 tick（1/20 秒）、長さはブロック。データ（JSON）にして配れる形（全部 double と文字列）。
 *
 * <h3>手触りは路面で 2 つに分かれる</h3>
 * <ul>
 *   <li><b>滑る路面</b>（{@link SurfaceType#slides} = 氷・青氷）: バニラと同じ式。
 *     ボート（slideYawStep &gt; 0）は AbstractBoat の floatBoat / controlBoat そのまま（速度の全体に slip を掛け、
 *     角速度にも slip を掛け、ハンドルで角速度を ±slideYawStep 足し、推力を向きへ足す）。
 *     馬・徒歩（livingSpeed &gt; 0）は LivingEntity の地面の式（加速 = 速さ属性 × 0.98 × 0.216 / slip³、
 *     1 tick に残る割合 = slip × 0.91）。</li>
 *   <li><b>舗装の路面</b>（それ以外）: グリップ型。下の「舗装側」の数を使う。</li>
 * </ul>
 *
 * <h3>舗装側の数</h3>
 * <ul>
 *   <li>thrust / reverseThrust: 最大の前進・後退の加速（ブロック/tick²）。</li>
 *   <li>maxSpeed: これ以上は推力が効かない速さ（坂・ブーストでこれを超えるのは構わない）。</li>
 *   <li>turnRate: 満舵で向き（ハンドルの角度）が回る速さ（ラジアン/tick）。turnSpeedDamp は速いほど鈍くする係数
 *       （rate = turnRate / (1 + damp × 速さ)）。</li>
 *   <li>lateralFriction: 横のつかみ。面を押す力 × この値が、1 tick で消せる横の速さの上限。
 *       壁走りで落ちないのはこの値と面を押す力で決まる。</li>
 *   <li>groundRetention / surfaceInfluence: 面の上で 1 tick に残る速さの割合は
 *       groundRetention と路面の slip の間を surfaceInfluence で補間する（0 なら自前の値）。</li>
 *   <li>airDrag: 空中で 1 tick に残る速さの割合。</li>
 * </ul>
 *
 * <h3>滑る路面の数（バニラの値）</h3>
 * <ul>
 *   <li>slideThrust / slideReverse / slidePaddle: ボートの前進・後退・「舵だけ」の漕ぎの加速
 *       （AbstractBoat.java:585 の 0.04、:589 の 0.005、:580 の 0.005）。</li>
 *   <li>slideYawStep: 満舵 1 tick で足す角速度（ラジアン）。バニラは 1°（:572、:576）。0 ならボートでない。</li>
 *   <li>livingSpeed: 馬・徒歩の速さ属性（Attributes.MOVEMENT_SPEED）。0 なら生き物でない。</li>
 * </ul>
 *
 * <h3>壁</h3>
 * <ul>
 *   <li>halfWidth: 乗り物の幅の半分。帯の縁の壁は、縁から halfWidth だけ内側で乗り物に当たる。ボートは 1.375/2。</li>
 * </ul>
 */
public record VehicleProfile(String name,
                             double thrust, double reverseThrust, double maxSpeed,
                             double turnRate, double turnSpeedDamp,
                             double lateralFriction,
                             double groundRetention, double surfaceInfluence,
                             double airDrag,
                             double slideThrust, double slideReverse, double slidePaddle, double slideYawStep,
                             double livingSpeed,
                             double halfWidth) {

    /** 壁の当たりの幅を持たない（試験用の）旧の形。halfWidth 0 = 点。 */
    public VehicleProfile(String name,
                          double thrust, double reverseThrust, double maxSpeed,
                          double turnRate, double turnSpeedDamp,
                          double lateralFriction,
                          double groundRetention, double surfaceInfluence,
                          double airDrag,
                          double slideThrust, double slideReverse, double slidePaddle, double slideYawStep,
                          double livingSpeed) {
        this(name, thrust, reverseThrust, maxSpeed, turnRate, turnSpeedDamp, lateralFriction,
                groundRetention, surfaceInfluence, airDrag, slideThrust, slideReverse, slidePaddle, slideYawStep, livingSpeed, 0);
    }

    /** 滑る手触りを持たない乗り物（試験用の理想の乗り物など）。 */
    public VehicleProfile(String name,
                          double thrust, double reverseThrust, double maxSpeed,
                          double turnRate, double turnSpeedDamp,
                          double lateralFriction,
                          double groundRetention, double surfaceInfluence,
                          double airDrag) {
        this(name, thrust, reverseThrust, maxSpeed, turnRate, turnSpeedDamp, lateralFriction,
                groundRetention, surfaceInfluence, airDrag, 0, 0, 0, 0, 0);
    }

    /** バニラの 1° = 満舵 1 tick で足す角速度。 */
    public static final double VANILLA_YAW_STEP = Math.toRadians(1.0);

    /**
     * 氷ボート。氷・青氷ではバニラの氷ボートそのまま、舗装では新しい手触り。
     * <ul>
     *   <li>滑る側: 0.04 / 0.005 / 0.005 / 1° はバニラ（AbstractBoat.java:585, :589, :580, :572）。終端速度は thrust/(1-slip)
     *       で氷 2.0 ブロック/tick（40 ブロック/秒）、青氷 3.64（72.7 ブロック/秒）。</li>
     *   <li>舗装側（設計値。バニラに無い）: 最高速 1.5 ブロック/tick（30 ブロック/秒。氷の 3/4、青氷の 41%）。
     *       推力 0.06・残る割合 0.96 → 終端 0.06/0.04 = 1.5。9 割まで約 2.8 秒（氷は 5.7 秒）。
     *       舵は 0.14 ラジアン/tick を速さで鈍らせ（damp 0.3）、速さ 1.0 で半径 約 9.3、1.5 で約 15.5。
     *       横のつかみ 4.0（平地で 4G）は、その半径で v²/R が 0.107〜0.145 になるので足りる値。
     *       後退（ブレーキ）0.06。</li>
     *   <li>airDrag 1.0 は旧 SurfaceMotion.java:64（飛んでいる間に減速しない）。重力 0.04 は {@link TrackMotion#GRAVITY}。</li>
     * </ul>
     */
    public static final VehicleProfile ICE_BOAT = new VehicleProfile("ice_boat",
            0.06, 0.06, 1.6, 0.14, 0.3, 4.0, 0.96, 0.0, 1.0,
            0.04, 0.005, 0.005, VANILLA_YAW_STEP, 0.0, 0.6875);

    /**
     * 馬。速さ属性 0.225（AbstractHorse.java:371 の既定。生まれつきは 0.1125〜0.3375、:930）。
     * 舗装側は LivingEntity と同じ地面の式を通常ブロック（slip 0.6）で解いた値: 1 tick に残る 0.6×0.91 = 0.546、
     * 推力 = 属性 × 0.98（入力）、終端 = 推力/(1-0.546) = 0.486 ブロック/tick（9.7 ブロック/秒。最速の馬 0.3375 なら 14.6）。
     * maxSpeed は終端の 1.06 倍（推力を絞り始める所を終端の外へ置く）。後退は 0.25 倍（AbstractHorse.java:750）。
     * 空中は水平に 0.91（LivingEntity.java:2332）。turnRate・lateralFriction は設計値。
     */
    public static final VehicleProfile HORSE = new VehicleProfile("horse",
            0.225 * 0.98, 0.225 * 0.98 * 0.25, 0.225 * 0.98 / 0.454 * 1.06, 0.10, 0.5, 1.5, 0.546, 0.0, 0.91,
            0, 0, 0, 0, 0.225, 0.7);

    /**
     * 徒歩。走る速さ（ダッシュ。速さ属性 0.1 × 1.3、Player.java:214）。終端 = 0.13×0.98/0.454 = 0.281 ブロック/tick
     * （5.61 ブロック/秒。歩きは属性 0.1 で 4.32）。後退は同じ推力（歩きの入力 0.98）。turnRate・lateralFriction は設計値。
     */
    public static final VehicleProfile WALKING = new VehicleProfile("walking",
            0.13 * 0.98, 0.1 * 0.98, 0.13 * 0.98 / 0.454 * 1.06, 0.20, 0.0, 3.0, 0.546, 0.0, 0.91,
            0, 0, 0, 0, 0.13, 0.3);

    /** ボートの滑る式を使う乗り物か。 */
    public boolean isBoat() { return slideYawStep > 0; }

    /** 馬・徒歩の地面の式を使う乗り物か。 */
    public boolean isLiving() { return !isBoat() && livingSpeed > 0; }

    /** この路面で「滑る」手触りを使うか（路面が滑る型で、乗り物が滑る式を持つ時）。 */
    public boolean slides(SurfaceType surface) {
        return surface.slides && (isBoat() || isLiving());
    }

    /** 面の上で 1 tick に残る速さの割合（滑る路面ではバニラの slip そのもの、舗装では自前の値）。 */
    public double retention(SurfaceType surface) {
        if (slides(surface)) return isBoat() ? surface.slip : surface.slip * 0.91;
        return groundRetention + (surface.slip - groundRetention) * surfaceInfluence;
    }

    /** 抵抗も推力も無い理想の乗り物（試験用）。lateralFriction だけ指定する。 */
    public static VehicleProfile frictionless(double lateralFriction) {
        return new VehicleProfile("frictionless", 0, 0, 100, 0, 0, lateralFriction, 1.0, 0.0, 1.0);
    }
}
