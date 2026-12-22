package io.github.r41r41.raceline.race;

/** Dev only: how the client leaves the game normally (set by the client, used by -Draceline.devExit=stop). */
public final class DevStop {
    private DevStop() {}

    public static volatile Runnable hook;
}
