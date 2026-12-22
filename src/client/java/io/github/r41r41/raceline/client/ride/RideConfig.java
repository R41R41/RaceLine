package io.github.r41r41.raceline.client.ride;

import io.github.r41r41.raceline.RaceLineMod;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Client settings of the ride layer, in {@code config/raceline-ride.properties}.
 * There is no settings screen yet; edit the file and restart.
 *
 * <ul>
 *   <li>{@code camera_roll_percent} (0..100): how much of the road's roll/pitch the camera follows. 0 keeps the horizon
 *       level (like vanilla), 100 follows the road fully (upside down in a loop). A motion-sickness setting.</li>
 * </ul>
 */
public final class RideConfig {
    private RideConfig() {}

    private static int cameraRollPercent = 100;

    public static void load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("raceline-ride.properties");
        Properties p = new Properties();
        try {
            if (Files.exists(file)) {
                try (Reader r = Files.newBufferedReader(file)) { p.load(r); }
            } else {
                p.setProperty("camera_roll_percent", "100");
                try (Writer w = Files.newBufferedWriter(file)) {
                    p.store(w, "RaceLine ride layer (client). camera_roll_percent: 0..100, how much the camera follows the road's tilt");
                }
            }
            cameraRollPercent = clampPercent(Integer.parseInt(p.getProperty("camera_roll_percent", "100").trim()));
        } catch (IOException | NumberFormatException e) {
            RaceLineMod.LOGGER.warn("[RIDE] could not read {}: {}", file, e.toString());
        }
        String override = System.getProperty("raceline.cameraRoll");
        if (override != null) cameraRollPercent = clampPercent(Integer.parseInt(override.trim()));
    }

    private static int clampPercent(int v) { return Math.max(0, Math.min(100, v)); }

    /** 0.0 .. 1.0 */
    public static double cameraRoll() { return cameraRollPercent / 100.0; }
}
