package io.github.r41r41.raceline.race;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.r41r41.raceline.RaceLineMod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Server settings of the race layer, in the world's {@code raceline/race/config.json} (written with the defaults on first start).
 * Hand-picked numbers (provisional) are marked.
 */
public final class RaceConfig {
    /** Permission level needed to create rooms, add bots, place gates (vanilla command level; 2 = game master). */
    public int createLevel = 2;
    /** Seconds of countdown before GO. */
    public int countdownSeconds = 3;
    /** The race ends this many seconds after GO even if not everybody finished. (provisional) */
    public int timeLimitSeconds = 600;
    /** After the last human finished, the others get this many seconds more. (provisional) */
    public int graceSeconds = 15;
    /** A speed above maxSpeed * this is void for the lap. (provisional) */
    public double speedFactor = 1.6;
    /** Path gate spacing in blocks. */
    public double gateSpacing = 50;
    /** Who is off the road (or without the vehicle of the race) for this many seconds is put back at the last gate. 0 = never. (provisional) */
    public double returnSeconds = 1.5;
    /** How long the result stays before the room is removed. */
    public int resultSeconds = 20;
    /** Bot throttle, each bot gets a random value between the two. (provisional) */
    public double botSkillMin = 0.90;
    public double botSkillMax = 0.99;
    /** Players who have to be put on the grid are placed this many blocks behind the line, per row of two. */
    public double gridRowSpacing = 4.0;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile RaceConfig current = new RaceConfig();

    public static RaceConfig get() { return current; }

    static void load(Path dir) {
        Path f = dir.resolve("config.json");
        RaceConfig c = new RaceConfig();
        try {
            if (Files.exists(f)) {
                RaceConfig r = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), RaceConfig.class);
                if (r != null) c = r;
            } else {
                Files.createDirectories(dir);
                Files.writeString(f, GSON.toJson(c), StandardCharsets.UTF_8);
            }
        } catch (IOException | RuntimeException e) {
            RaceLineMod.LOGGER.warn("[RACE] could not read {}: {}", f, e.toString());
        }
        // development overrides (JVM properties), e.g. -Draceline.race.createLevel=0 for a single-player world without cheats
        c.createLevel = Integer.getInteger("raceline.race.createLevel", c.createLevel);
        c.countdownSeconds = Integer.getInteger("raceline.race.countdown", c.countdownSeconds);
        c.timeLimitSeconds = Integer.getInteger("raceline.race.timeLimit", c.timeLimitSeconds);
        c.graceSeconds = Integer.getInteger("raceline.race.grace", c.graceSeconds);
        c.resultSeconds = Integer.getInteger("raceline.race.resultSeconds", c.resultSeconds);
        current = c;
    }
}
