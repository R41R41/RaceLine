package io.github.r41r41.raceline.core.motion;

/** 1 tick の入力。throttle: 前 +1 / 後ろ -1（推力）、steer: 右 +1 / 左 -1（ハンドル）。-1..1 に丸める。 */
public record Input(double throttle, double steer) {
    public static final Input NONE = new Input(0, 0);

    public Input {
        throttle = Math.max(-1, Math.min(1, throttle));
        steer = Math.max(-1, Math.min(1, steer));
    }
}
