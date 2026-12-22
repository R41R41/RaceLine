package io.github.r41r41.raceline.core.track;

/**
 * 帯の縁の壁。左右（進む向きに向かって）。壁のある側の縁（u = ±幅/2）は、乗り物の幅ぶん内側で当たりになり、
 * 外へ向かう横の速さだけが 0 になる（進む向きの速さは残る。バニラのボートが壁でその軸の速さを失うのと同じ）。
 * 壁の無い側は縁を越えると道から離れる（EDGE_EXIT）。
 */
public enum Rails {
    NONE(false, false), LEFT(true, false), RIGHT(false, true), BOTH(true, true);

    public final boolean left, right;

    Rails(boolean left, boolean right) {
        this.left = left;
        this.right = right;
    }

    public static Rails of(boolean left, boolean right) {
        return left ? (right ? BOTH : LEFT) : (right ? RIGHT : NONE);
    }
}
