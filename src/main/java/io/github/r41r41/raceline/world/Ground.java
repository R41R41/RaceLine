package io.github.r41r41.raceline.world;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.function.IntBinaryOperator;

/** 地形の高さ（木の葉と水も数える）。 */
public final class Ground {
    private Ground() {}

    /** (x, z) で最初に空いている高さ。読み込まれていない所は世界の底。天井のある世界（ネザー）では、上に出しようが無いので null。 */
    public static IntBinaryOperator of(Level level) {
        return level.dimensionType().hasCeiling() ? null : (x, z) -> level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
    }
}
