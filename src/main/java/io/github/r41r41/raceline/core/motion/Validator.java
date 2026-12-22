package io.github.r41r41.raceline.core.motion;

import io.github.r41r41.raceline.core.track.Track;

import java.util.ArrayList;
import java.util.List;

/**
 * 確かめ。入口の速さを与えて、本番と同じ {@link TrackMotion} で道を走らせ、
 * 離れる所・速すぎる所を s の区間で返す（エディタが色で出す）。操縦は {@link Autopilot}（中央を保つ）で、
 * 推力は throttle で固定。
 */
public final class Validator {
    private Validator() {}

    public enum Kind {
        /** 道から離れ、あとで同じ道へ着地した（ジャンプ）。s0 = 離れた所、s1 = 着いた所。 */
        AIRBORNE,
        /** 道から離れ、戻らなかった（落ちた）。s0 = s1 = 離れた所。 */
        LOST,
        /** 速さが上限を超えた区間。 */
        TOO_FAST
    }

    public record Issue(Kind kind, double s0, double s1) {}

    /**
     * @param completed 開いた道は終点に着いた、閉じた道は 1 周した。
     * @param exitSpeed 終わりの速さ
     * @param finalS    終わりの s
     * @param ticks     かかった tick 数
     */
    public record Report(List<Issue> issues, boolean completed, double exitSpeed, double finalS, int ticks) {}

    public static Report run(Track track, VehicleProfile profile, double entrySpeed, double startS,
                             double throttle, double speedLimit, int maxTicks) {
        MotionState st = MotionState.onTrack(track, startS, 0, entrySpeed, 0, 0);
        List<Issue> issues = new ArrayList<>();
        double airFrom = Double.NaN;
        double fastFrom = Double.NaN;
        double lastS = startS;
        boolean completed = false;
        int t = 0;
        for (; t < maxTicks; t++) {
            TrackMotion.Event ev = TrackMotion.step(st, new Input(Autopilot.throttle(st, profile, throttle), Autopilot.steer(st, profile)), profile);
            if (st.onTrack) {
                lastS = st.s;
                boolean fast = st.speed() > speedLimit;
                if (fast && Double.isNaN(fastFrom)) fastFrom = st.s;
                if (!fast && !Double.isNaN(fastFrom)) {
                    issues.add(new Issue(Kind.TOO_FAST, fastFrom, st.s));
                    fastFrom = Double.NaN;
                }
            }
            if (ev == TrackMotion.Event.DETACHED || ev == TrackMotion.Event.EDGE_EXIT) {
                airFrom = lastS;
            } else if (ev == TrackMotion.Event.LANDED && !Double.isNaN(airFrom)) {
                issues.add(new Issue(Kind.AIRBORNE, airFrom, st.s));
                airFrom = Double.NaN;
            } else if (ev == TrackMotion.Event.EXITED_END || ev == TrackMotion.Event.EXITED_START) {
                completed = ev == TrackMotion.Event.EXITED_END && Double.isNaN(airFrom);
                break;
            }
            if (!st.onTrack && st.airTicks > 400) break; // 戻らない
            if (track.closed() && st.laps >= 1 && st.onTrack) {
                completed = Double.isNaN(airFrom);
                break;
            }
        }
        if (!Double.isNaN(fastFrom)) issues.add(new Issue(Kind.TOO_FAST, fastFrom, lastS));
        if (!Double.isNaN(airFrom)) issues.add(new Issue(Kind.LOST, airFrom, airFrom));
        issues.sort((a, b) -> Double.compare(a.s0(), b.s0()));
        return new Report(issues, completed, st.speed(), st.onTrack ? st.s : lastS, t);
    }
}
