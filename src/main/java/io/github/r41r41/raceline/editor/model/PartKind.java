package io.github.r41r41.raceline.editor.model;

import io.github.r41r41.raceline.core.piece.Piece;
import io.github.r41r41.raceline.core.piece.Pieces;
import io.github.r41r41.raceline.core.piece.Pose;
import io.github.r41r41.raceline.core.track.SurfaceType;

/**
 * パレットの部品の種類。それぞれ最大 4 つの数（{@link Param}）を持ち、{@link #build} で {@link Pieces} の式へ渡す。
 * 数の並びは params() の順で、values[i] が i 番目。左右は角度の符号で表す（正が右、負が左）。
 */
public enum PartKind {
    STRAIGHT("straight", new Param("length", 2, 96, 16, 1, "m")),
    CURVE_LEFT("curve_left", new Param("radius", 4, 64, 12, 1, "m"), new Param("angle", 15, 180, 90, 5, "deg")),
    CURVE_RIGHT("curve_right", new Param("radius", 4, 64, 12, 1, "m"), new Param("angle", 15, 180, 90, 5, "deg")),
    BANK_LEFT("bank_left", new Param("radius", 6, 64, 16, 1, "m"), new Param("angle", 15, 180, 90, 5, "deg"),
            new Param("bank", 0, 80, 30, 5, "deg")),
    BANK_RIGHT("bank_right", new Param("radius", 6, 64, 16, 1, "m"), new Param("angle", 15, 180, 90, 5, "deg"),
            new Param("bank", 0, 80, 30, 5, "deg")),
    LOOP("loop", new Param("radius", 4, 24, 9, 1, "m"), new Param("offset", 0, 16, 7, 1, "m")),
    HELIX_LEFT("helix_left", new Param("radius", 6, 48, 14, 1, "m"), new Param("turns", 0.25, 3, 1, 0.25, ""),
            new Param("rise", -24, 24, 8, 1, "m"), new Param("bank", 0, 60, 25, 5, "deg")),
    HELIX_RIGHT("helix_right", new Param("radius", 6, 48, 14, 1, "m"), new Param("turns", 0.25, 3, 1, 0.25, ""),
            new Param("rise", -24, 24, 8, 1, "m"), new Param("bank", 0, 60, 25, 5, "deg")),
    JUMP("jump", new Param("length", 8, 40, 16, 1, "m"), new Param("pitch", 10, 45, 25, 5, "deg")),
    // 壁走りの既定（半径 32・バンク 80°）は、壁ありの氷で入口の速さ 1.0〜2.0 の全てを完走できる形（試験 PieceDefaultsTest）。
    // 半径 16・バンク 90° では氷の壁から落ちた。
    WALL_LEFT("wall_left", new Param("radius", 8, 48, 32, 1, "m"), new Param("angle", 30, 180, 90, 5, "deg"),
            new Param("ramp", 30, 90, 60, 5, "deg"), new Param("bank", 60, 100, 80, 5, "deg")),
    WALL_RIGHT("wall_right", new Param("radius", 8, 48, 32, 1, "m"), new Param("angle", 30, 180, 90, 5, "deg"),
            new Param("ramp", 30, 90, 60, 5, "deg"), new Param("bank", 60, 100, 80, 5, "deg")),
    SLOPE_UP("slope_up", new Param("arc", 4, 48, 14, 1, "m"), new Param("pitch", 5, 60, 20, 5, "deg")),
    // 下り坂の既定（円弧 36 m・15°）は、氷で入口の速さ 0.5〜2.0 の全てで路面から浮かない形（円弧 14 m・20° は 1.25 から浮いた）。
    SLOPE_DOWN("slope_down", new Param("arc", 4, 48, 36, 1, "m"), new Param("pitch", 5, 60, 15, 5, "deg"));

    /** 数 1 つの名前（言語キーは raceline.editor.param.&lt;key&gt;）と範囲。 */
    public record Param(String key, double min, double max, double def, double step, String unit) {
        public double clamp(double v) { return Math.max(min, Math.min(max, v)); }

        /** step の倍数へ丸めてから範囲へ。 */
        public double snap(double v) { return clamp(Math.round(v / step) * step); }
    }

    private final String key;
    private final Param[] params;

    PartKind(String key, Param... params) {
        this.key = key;
        this.params = params;
    }

    /** 言語キーの一部（raceline.editor.part.&lt;key&gt;）。 */
    public String key() { return key; }

    public Param[] params() { return params; }

    public double[] defaults() {
        double[] v = new double[params.length];
        for (int i = 0; i < v.length; i++) v[i] = params[i].def();
        return v;
    }

    /** 部品を、姿勢 p から作る。数が足りなければ既定で補う。 */
    public Piece build(Pose p, double[] values, double width, SurfaceType surface) {
        double[] v = new double[params.length];
        for (int i = 0; i < v.length; i++) v[i] = i < values.length ? params[i].clamp(values[i]) : params[i].def();
        return switch (this) {
            case STRAIGHT -> Pieces.straight(p, v[0], 0, width, surface);
            case CURVE_LEFT -> Pieces.curve(p, v[0], -v[1], 0, width, surface);
            case CURVE_RIGHT -> Pieces.curve(p, v[0], v[1], 0, width, surface);
            case BANK_LEFT -> Pieces.curve(p, v[0], -v[1], v[2], width, surface);
            case BANK_RIGHT -> Pieces.curve(p, v[0], v[1], v[2], width, surface);
            case LOOP -> Pieces.loop(p, v[0], v[1], width, surface);
            case HELIX_LEFT -> Pieces.helix(p, v[0], -v[1], v[2], v[3], width, surface);
            case HELIX_RIGHT -> Pieces.helix(p, v[0], v[1], v[2], v[3], width, surface);
            case JUMP -> Pieces.jumpRamp(p, v[0], v[1], width, surface);
            case WALL_LEFT -> Pieces.wallRun(p, v[0], -v[1], v[2], v[3], width, surface);
            case WALL_RIGHT -> Pieces.wallRun(p, v[0], v[1], v[2], v[3], width, surface);
            case SLOPE_UP -> Pieces.pitch(p, v[0], v[1], width, surface);
            case SLOPE_DOWN -> Pieces.pitch(p, v[0], -v[1], width, surface);
        };
    }
}
