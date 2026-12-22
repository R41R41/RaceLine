package io.github.r41r41.raceline.core.piece;

import io.github.r41r41.raceline.core.track.Track;

import java.util.ArrayList;
import java.util.List;

/** 部品を順に足して道を作る。つなぎ目は 1 つの点にまとまる。 */
public final class TrackBuilder {
    private final List<Track.Node> nodes = new ArrayList<>();
    private Pose pose;

    public TrackBuilder(Pose start) { this.pose = start; }

    public Pose pose() { return pose; }

    public TrackBuilder add(Piece piece) {
        if (nodes.isEmpty()) {
            nodes.addAll(piece.nodes());
        } else {
            Track.Node last = nodes.remove(nodes.size() - 1);
            Track.Node first = piece.nodes().get(0);
            nodes.add(new Track.Node(last.pos(), last.hIn(), first.hOut(), last.up(), first.width(), first.surface(), first.rails()));
            nodes.addAll(piece.nodes().subList(1, piece.nodes().size()));
        }
        pose = piece.end();
        return this;
    }

    /** 閉じるなら、終点が始点と同じ位置の時は 1 つの点にまとめる（そうでなければ自動のハンドルで最後の区間をつなぐ）。 */
    public Track build(String id, boolean closed) {
        List<Track.Node> out = new ArrayList<>(nodes);
        if (closed && out.size() > 3) {
            Track.Node first = out.get(0), last = out.get(out.size() - 1);
            if (first.pos().distance(last.pos()) < 0.01) {
                out.remove(out.size() - 1);
                out.set(0, new Track.Node(first.pos(), last.hIn(), first.hOut(), first.up(), first.width(), first.surface(), first.rails()));
            }
        }
        return new Track(id, closed, out, List.of());
    }
}
