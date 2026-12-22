package io.github.r41r41.raceline.race;

import io.github.r41r41.raceline.ride.RideCompat;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/** Network payloads of the race layer (all server to client). */
public final class RacePayloads {
    private RacePayloads() {}

    private static Identifier id(String path) { return Identifier.fromNamespaceAndPath("raceline", path); }

    /** Room states as sent to clients. */
    public static final int PHASE_NONE = 0, PHASE_PLACING = 1, PHASE_COUNTDOWN = 2, PHASE_RUNNING = 3, PHASE_FINISHED = 4;

    /** The HUD numbers for one racer. Times are milliseconds since GO; -1 means "none". */
    public record Hud(int phase, boolean frozen, int pos, int total, int lap, int laps, int raceMs, int lapStartMs,
                      int sectionStartMs, int lastSectionMs, int gapMs, String ahead, int bestLapMs, int lastLapMs,
                      boolean finished, boolean invalid, boolean lapInvalid, int finishMs) {
        void write(FriendlyByteBuf b) {
            b.writeByte(phase);
            b.writeBoolean(frozen);
            b.writeShort(pos);
            b.writeShort(total);
            b.writeShort(lap);
            b.writeShort(laps);
            b.writeInt(raceMs);
            b.writeInt(lapStartMs);
            b.writeInt(sectionStartMs);
            b.writeInt(lastSectionMs);
            b.writeInt(gapMs);
            b.writeUtf(ahead, 64);
            b.writeInt(bestLapMs);
            b.writeInt(lastLapMs);
            b.writeBoolean(finished);
            b.writeBoolean(invalid);
            b.writeBoolean(lapInvalid);
            b.writeInt(finishMs);
        }

        static Hud read(FriendlyByteBuf b) {
            return new Hud(b.readByte(), b.readBoolean(), b.readShort(), b.readShort(), b.readShort(), b.readShort(),
                    b.readInt(), b.readInt(), b.readInt(), b.readInt(), b.readInt(), b.readUtf(64), b.readInt(), b.readInt(),
                    b.readBoolean(), b.readBoolean(), b.readBoolean(), b.readInt());
        }
    }

    public record HudS2C(Hud hud) implements CustomPacketPayload {
        public static final Type<HudS2C> TYPE = new Type<>(id("race_hud"));
        public static final StreamCodec<FriendlyByteBuf, HudS2C> CODEC = CustomPacketPayload.codec((p, b) -> p.hud.write(b), b -> new HudS2C(Hud.read(b)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** The race a client takes part in (for drawing gates), or {@code active=false} when it is over. */
    public record InfoS2C(boolean active, String dimension, String trackId, boolean closed, double trackLength, double lineS,
                          double lapLen, int gateCount, int laps, List<double[]> rings) implements CustomPacketPayload {
        public static final Type<InfoS2C> TYPE = new Type<>(id("race_info"));
        public static final StreamCodec<FriendlyByteBuf, InfoS2C> CODEC = CustomPacketPayload.codec((p, b) -> {
            b.writeBoolean(p.active);
            b.writeUtf(p.dimension, 128);
            b.writeUtf(p.trackId, 64);
            b.writeBoolean(p.closed);
            b.writeDouble(p.trackLength);
            b.writeDouble(p.lineS);
            b.writeDouble(p.lapLen);
            b.writeVarInt(p.gateCount);
            b.writeVarInt(p.laps);
            b.writeVarInt(p.rings.size());
            for (double[] r : p.rings) for (int i = 0; i < 8; i++) b.writeDouble(r[i]);
        }, b -> {
            boolean active = b.readBoolean();
            String dim = b.readUtf(128), tr = b.readUtf(64);
            boolean closed = b.readBoolean();
            double len = b.readDouble(), line = b.readDouble(), lap = b.readDouble();
            int gates = b.readVarInt(), laps = b.readVarInt(), n = b.readVarInt();
            List<double[]> rings = new ArrayList<>();
            for (int k = 0; k < Math.min(n, 256); k++) {
                double[] r = new double[8];
                for (int i = 0; i < 8; i++) r[i] = b.readDouble();
                rings.add(r);
            }
            return new InfoS2C(active, dim, tr, closed, len, line, lap, gates, laps, rings);
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** The player's best-lap ghost for the race that starts. {@code data} is 7 floats per tick: x y z, quaternion w x y z. */
    public record GhostS2C(int lapMs, float[] data) implements CustomPacketPayload {
        public static final Type<GhostS2C> TYPE = new Type<>(id("race_ghost"));
        public static final StreamCodec<FriendlyByteBuf, GhostS2C> CODEC = CustomPacketPayload.codec((p, b) -> {
            b.writeInt(p.lapMs);
            b.writeVarInt(p.data.length);
            for (float v : p.data) b.writeFloat(v);
        }, b -> {
            int ms = b.readInt();
            int n = b.readVarInt();
            if (n < 0 || n > 7 * 100_000) throw new IllegalArgumentException("ghost too large");
            float[] d = new float[n];
            for (int i = 0; i < n; i++) d[i] = b.readFloat();
            return new GhostS2C(ms, d);
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** status: 0 finished, 1 did not finish, 2 disqualified. */
    public record ResultEntry(int rank, String name, int status, int timeMs, int bestLapMs, boolean bot, int record) {}

    public record ResultS2C(String trackId, int laps, List<ResultEntry> entries) implements CustomPacketPayload {
        public static final Type<ResultS2C> TYPE = new Type<>(id("race_result"));
        public static final StreamCodec<FriendlyByteBuf, ResultS2C> CODEC = CustomPacketPayload.codec((p, b) -> {
            b.writeUtf(p.trackId, 64);
            b.writeVarInt(p.laps);
            b.writeVarInt(p.entries.size());
            for (ResultEntry e : p.entries) {
                b.writeVarInt(e.rank);
                b.writeUtf(e.name, 64);
                b.writeByte(e.status);
                b.writeInt(e.timeMs);
                b.writeInt(e.bestLapMs);
                b.writeBoolean(e.bot);
                b.writeByte(e.record);
            }
        }, b -> {
            String tr = b.readUtf(64);
            int laps = b.readVarInt(), n = b.readVarInt();
            List<ResultEntry> l = new ArrayList<>();
            for (int i = 0; i < Math.min(n, 64); i++) {
                l.add(new ResultEntry(b.readVarInt(), b.readUtf(64), b.readByte(), b.readInt(), b.readInt(), b.readBoolean(), b.readByte()));
            }
            return new ResultS2C(tr, laps, l);
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Entity ids of the other racers (vehicle and rider) of the room: the client draws those fainter/not at all when they are near the camera. */
    public record RacersS2C(int[] ids) implements CustomPacketPayload {
        public static final Type<RacersS2C> TYPE = new Type<>(id("race_racers"));
        public static final StreamCodec<FriendlyByteBuf, RacersS2C> CODEC = CustomPacketPayload.codec((p, b) -> {
            b.writeVarInt(p.ids.length);
            for (int i : p.ids) b.writeVarInt(i);
        }, b -> {
            int n = Math.min(64, b.readVarInt());
            int[] a = new int[n];
            for (int i = 0; i < n; i++) a[i] = b.readVarInt();
            return new RacersS2C(a);
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** "You are about to be put on the grid": the client ends its own ride session first so the teleport sticks. */
    public record PlaceS2C() implements CustomPacketPayload {
        public static final Type<PlaceS2C> TYPE = new Type<>(id("race_place"));
        public static final StreamCodec<FriendlyByteBuf, PlaceS2C> CODEC = CustomPacketPayload.codec((p, b) -> {}, b -> new PlaceS2C());
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void register() {
        RideCompat.registerS2C(HudS2C.TYPE, HudS2C.CODEC);
        RideCompat.registerS2C(InfoS2C.TYPE, InfoS2C.CODEC);
        RideCompat.registerS2C(GhostS2C.TYPE, GhostS2C.CODEC);
        RideCompat.registerS2C(ResultS2C.TYPE, ResultS2C.CODEC);
        RideCompat.registerS2C(PlaceS2C.TYPE, PlaceS2C.CODEC);
        RideCompat.registerS2C(RacersS2C.TYPE, RacersS2C.CODEC);
    }
}
