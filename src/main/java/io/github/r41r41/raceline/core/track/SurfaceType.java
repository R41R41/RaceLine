package io.github.r41r41.raceline.core.track;

/**
 * 路面の種類。数は 1 tick（1/20 秒）あたり。手触りは 2 種類に分かれる。
 * <ul>
 *   <li>slides（ICE・BLUE_ICE）: バニラの氷の上と同じ滑り方。速度の全体に slip を掛ける（ボート）。
 *       推力は乗り物の向きへ加え、向きはハンドルの角速度で回す。横のつかみという別の概念は持たない。</li>
 *   <li>それ以外（NORMAL・MAGNET・BOOST）: 舗装の手触り。速度が向きに沿うグリップ型（{@link io.github.r41r41.raceline.core.motion.VehicleProfile} の
 *       grip 側の数）。</li>
 * </ul>
 * 値:
 * <ul>
 *   <li>slip: バニラのブロックの滑りやすさ（Blocks.java: 氷 0.98・青氷 0.989・通常 0.6）。ボートは 1 tick に速さの slip 倍が残る
 *       （AbstractBoat.java:552 の landFriction。{@code getGroundFriction()} は足元のブロックの friction の平均）。</li>
 *   <li>boostAccel: 道の前方向へ足す加速（BOOST）。</li>
 *   <li>magnetPull: 面へ常に引く加速（MAGNET）。0 でなければ面から離れない。</li>
 * </ul>
 */
public enum SurfaceType {
    ICE(0.98, true, 0.0, 0.0),
    BLUE_ICE(0.989, true, 0.0, 0.0),
    /** 舗装（表示名は「舗装」系にしてよい）。 */
    NORMAL(0.6, false, 0.0, 0.0),
    /** 加速床。舗装の手触りに前方への加速を足す。長い加速床の終端は 0.08/(1-0.96) = 2.0 ブロック/tick（氷の終端と同じ）。 */
    BOOST(0.6, false, 0.08, 0.0),
    /** 吸着。舗装の手触りのまま、面へ 3G 相当で引く。壁・天井向け。 */
    MAGNET(0.6, false, 0.0, 0.12);

    public final double slip;
    public final boolean slides;
    public final double boostAccel;
    public final double magnetPull;

    SurfaceType(double slip, boolean slides, double boostAccel, double magnetPull) {
        this.slip = slip;
        this.slides = slides;
        this.boostAccel = boostAccel;
        this.magnetPull = magnetPull;
    }
}
