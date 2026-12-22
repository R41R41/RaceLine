package io.github.r41r41.raceline.race;

import io.github.r41r41.raceline.race.logic.RacerProgress;
import net.minecraft.world.entity.Entity;

import java.util.UUID;

/** One participant of a room: a player or a server-driven bot. */
final class Racer {
    final UUID id;
    final String name;
    final boolean bot;
    boolean ready;
    int slot;
    /** Bot: its boat. Human: the vehicle the layer handed out (discarded at the end), may be null. */
    Entity vehicle;
    /** Human: where they were before the race put them on the grid (null in the lobby). */
    RaceReturn.Spot back;
    RacerProgress prog;
    double botThrottle = 1.0;

    // ghost recording of the lap in progress: 7 floats per tick (x y z, quaternion w x y z)
    float[] lapBuf = new float[7 * 600];
    int lapSamples;
    boolean recording;

    // anti-cheat bookkeeping
    boolean flaggedSpeedThisLap;
    double lastRaceProg = Double.NaN;
    /** How many portals the ride had passed when last looked at (a new one resets the position-based checks). */
    int lastPortals;
    boolean invalidLogged;
    boolean startLogged;
    long lastRaceProgTick = -1;
    long racersSentTick = -1;
    double startX, startZ;

    // off the road (see RaceRoom.watchRoad)
    /** Carried by a road of the race at the last look; when it takes them up again, {@link #progOffset} is worked out anew. */
    boolean carried;
    double progOffset;
    /** Since when they are off the road (-1: they are on it). */
    long offSince = -1;
    /** Not looked at before this time (just arrived in another dimension, just put back). */
    long offFrom;
    net.minecraft.world.level.Level seenIn;
    /** How often they were put back since they passed the last gate, and which gate they had to pass next then. */
    int backs, backsNext = -1;
    boolean falseStart;

    // result bookkeeping
    int record;
    boolean left;

    Racer(UUID id, String name, boolean bot) {
        this.id = id;
        this.name = name;
        this.bot = bot;
    }

    void addSample(float x, float y, float z, float qw, float qx, float qy, float qz) {
        if ((lapSamples + 1) * 7 > lapBuf.length) lapBuf = java.util.Arrays.copyOf(lapBuf, lapBuf.length * 2);
        int o = lapSamples * 7;
        lapBuf[o] = x;
        lapBuf[o + 1] = y;
        lapBuf[o + 2] = z;
        lapBuf[o + 3] = qw;
        lapBuf[o + 4] = qx;
        lapBuf[o + 5] = qy;
        lapBuf[o + 6] = qz;
        lapSamples++;
    }
}
