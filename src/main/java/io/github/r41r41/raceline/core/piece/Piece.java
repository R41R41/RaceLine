package io.github.r41r41.raceline.core.piece;

import io.github.r41r41.raceline.core.track.Track;

import java.util.ArrayList;
import java.util.List;

/**
 * 部品。nodes は点の列（最初が始点、最後が終点。どちらもハンドルは明示）、end は次の部品の始点の姿勢。
 */
public record Piece(List<Track.Node> nodes, Pose end) {

    /** 後ろへつなぐ。this の終点と next の始点は同じ位置・向きなので 1 つの点にまとめる（入る側のハンドルは this、出る側は next）。 */
    public Piece then(Piece next) {
        List<Track.Node> out = new ArrayList<>(nodes);
        Track.Node last = out.remove(out.size() - 1);
        Track.Node first = next.nodes.get(0);
        out.add(new Track.Node(last.pos(), last.hIn(), first.hOut(), last.up(), first.width(), first.surface(), first.rails()));
        out.addAll(next.nodes.subList(1, next.nodes.size()));
        return new Piece(out, next.end);
    }
}
