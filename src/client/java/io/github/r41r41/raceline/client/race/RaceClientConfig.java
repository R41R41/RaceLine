package io.github.r41r41.raceline.client.race;

import io.github.r41r41.raceline.RaceLineMod;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Client settings of the race layer, in {@code config/raceline-race.properties}. Also switchable in game:
 * {@code /raceghost on|off}, {@code /racehud on|off}.
 * <ul>
 *   <li>{@code ghost}: show your own best-lap ghost while racing (only you see it).</li>
 *   <li>{@code hud}: show the race panel and result.</li>
 * </ul>
 */
public final class RaceClientConfig {
    private RaceClientConfig() {}

    private static boolean ghost = true;
    private static boolean hud = true;

    public static boolean ghost() { return ghost; }

    public static boolean hud() { return hud; }

    public static void setGhost(boolean v) { ghost = v; save(); }

    public static void setHud(boolean v) { hud = v; save(); }

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("raceline-race.properties"); }

    static void load() {
        Properties p = new Properties();
        try {
            if (Files.exists(file())) {
                try (Reader r = Files.newBufferedReader(file())) { p.load(r); }
            }
        } catch (IOException e) {
            RaceLineMod.LOGGER.warn("[RACE] could not read {}: {}", file(), e.toString());
        }
        ghost = Boolean.parseBoolean(p.getProperty("ghost", "true").trim());
        hud = Boolean.parseBoolean(p.getProperty("hud", "true").trim());
        String o = System.getProperty("raceline.race.ghost");
        if (o != null) ghost = Boolean.parseBoolean(o);
    }

    private static void save() {
        Properties p = new Properties();
        p.setProperty("ghost", Boolean.toString(ghost));
        p.setProperty("hud", Boolean.toString(hud));
        try (Writer w = Files.newBufferedWriter(file())) {
            p.store(w, "RaceLine race layer (client). ghost: show your best-lap ghost; hud: show the race panel");
        } catch (IOException e) {
            RaceLineMod.LOGGER.warn("[RACE] could not write {}: {}", file(), e.toString());
        }
    }
}
