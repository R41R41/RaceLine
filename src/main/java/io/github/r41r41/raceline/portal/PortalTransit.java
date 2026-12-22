package io.github.r41r41.raceline.portal;

/**
 * 手元の乗り手が、ポータルで別ディメンションへ抜けている最中かどうか（ポータルの型を持たない）。
 * 立っている間は、次元切り替えの「Loading terrain」画面と、乗り直しの案内（Press Left Shift to dismount）を出さない。
 */
public final class PortalTransit {
    private PortalTransit() {}

    /** Dev only (-Draceline.legacyCross=true): the behaviour before the smooth-crossing fixes, to take "before" pictures with the same build. */
    public static final boolean LEGACY = Boolean.getBoolean("raceline.legacyCross");

    private static final long WINDOW_NANOS = 4_000_000_000L;
    private static volatile long marked;

    public static void mark() { marked = System.nanoTime(); }

    /** The crossing is over: the player was put somewhere else. */
    public static void end() { marked = 0; }

    public static boolean active() {
        long m = marked;
        return m != 0 && System.nanoTime() - m < WINDOW_NANOS;
    }
}
