package io.github.r41r41.raceline.hoop;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.hoop.logic.Hoop;
import io.github.r41r41.raceline.hoop.logic.HoopCourse;
import io.github.r41r41.raceline.ride.RideCompat;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/** Network payloads of the hoops. A course of {@link HoopCourse#MAX_HOOPS} hoops stays well below the 32 KiB a client may send at once. */
public final class HoopPayloads {
    private HoopPayloads() {}

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String path) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("raceline", path));
    }

    // ---------------------------------------------------------------- a course

    static void writeCourse(FriendlyByteBuf b, HoopCourse c) {
        b.writeUtf(c.id(), 64);
        b.writeByte(c.mode().ordinal());
        b.writeBoolean(c.ordered());
        b.writeVarInt(c.seconds());
        List<String> dims = c.hoops().stream().map(Hoop::dimension).distinct().toList();
        b.writeVarInt(dims.size());
        for (String d : dims) b.writeUtf(d, 128);
        b.writeVarInt(c.size());
        for (Hoop h : c.hoops()) {
            b.writeVarInt(dims.indexOf(h.dimension()));
            for (Vec3 v : new Vec3[]{h.pos(), h.normal()}) {
                b.writeDouble(v.x());
                b.writeDouble(v.y());
                b.writeDouble(v.z());
            }
            b.writeDouble(h.radius());
            b.writeVarInt(h.points());
        }
    }

    static HoopCourse readCourse(FriendlyByteBuf b) {
        String id = b.readUtf(64);
        HoopCourse.Mode mode = b.readByte() == HoopCourse.Mode.SCORE.ordinal() ? HoopCourse.Mode.SCORE : HoopCourse.Mode.TIME;
        boolean ordered = b.readBoolean();
        int seconds = b.readVarInt();
        int dn = b.readVarInt();
        if (dn < 0 || dn > HoopCourse.MAX_HOOPS) throw new IllegalArgumentException("too many dimensions");
        List<String> dims = new ArrayList<>();
        for (int i = 0; i < dn; i++) dims.add(b.readUtf(128));
        int n = b.readVarInt();
        if (n < 0 || n > HoopCourse.MAX_HOOPS) throw new IllegalArgumentException("too many hoops");
        List<Hoop> hoops = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String dim = dims.get(b.readVarInt());
            Vec3 p = new Vec3(b.readDouble(), b.readDouble(), b.readDouble()), nn = new Vec3(b.readDouble(), b.readDouble(), b.readDouble());
            hoops.add(new Hoop(dim, p, b.readDouble(), nn, b.readVarInt()));
        }
        return new HoopCourse(id, mode, ordered, seconds, hoops);
    }

    // ---------------------------------------------------------------- server to client

    /** A course that is new or changed, and who holds its record ({@code topName} empty: nobody). */
    public record CourseS2C(HoopCourse course, String topName, int topValue) implements CustomPacketPayload {
        public static final Type<CourseS2C> TYPE = HoopPayloads.type("hoop_course");
        public static final StreamCodec<FriendlyByteBuf, CourseS2C> CODEC = CustomPacketPayload.codec((p, b) -> {
            writeCourse(b, p.course);
            b.writeUtf(p.topName, 64);
            b.writeInt(p.topValue);
        }, b -> new CourseS2C(readCourse(b), b.readUtf(64), b.readInt()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** A course is gone; an empty id means all of them (sent first to a player who joins). */
    public record RemoveS2C(String id) implements CustomPacketPayload {
        public static final Type<RemoveS2C> TYPE = HoopPayloads.type("hoop_remove");
        public static final StreamCodec<FriendlyByteBuf, RemoveS2C> CODEC = CustomPacketPayload.codec((p, b) -> b.writeUtf(p.id, 64), b -> new RemoveS2C(b.readUtf(64)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * Where the player's own run stands. {@code active=false}: no run.
     *
     * @param ms     since the start; negative while counting down
     * @param passed one entry per hoop, for the round that is running
     * @param best   the player's best (milliseconds or points), -1 = none
     */
    public record HudS2C(boolean active, String course, int ms, int score, int rounds, int next, boolean[] passed, int best) implements CustomPacketPayload {
        public static final HudS2C NONE = new HudS2C(false, "", 0, 0, 0, -1, new boolean[0], -1);
        public static final Type<HudS2C> TYPE = HoopPayloads.type("hoop_hud");
        public static final StreamCodec<FriendlyByteBuf, HudS2C> CODEC = CustomPacketPayload.codec((p, b) -> {
            b.writeBoolean(p.active);
            b.writeUtf(p.course, 64);
            b.writeInt(p.ms);
            b.writeInt(p.score);
            b.writeVarInt(p.rounds);
            b.writeInt(p.next);
            b.writeVarInt(p.passed.length);
            for (boolean x : p.passed) b.writeBoolean(x);
            b.writeInt(p.best);
        }, b -> {
            boolean active = b.readBoolean();
            String id = b.readUtf(64);
            int ms = b.readInt(), score = b.readInt(), rounds = b.readVarInt(), next = b.readInt();
            boolean[] passed = new boolean[Math.max(0, Math.min(HoopCourse.MAX_HOOPS, b.readVarInt()))];
            for (int i = 0; i < passed.length; i++) passed[i] = b.readBoolean();
            return new HudS2C(active, id, ms, score, rounds, next, passed, b.readInt());
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

        public int count() {
            int n = 0;
            for (boolean x : passed) if (x) n++;
            return n;
        }
    }

    /** No split to compare with. */
    public static final int NO_DELTA = Integer.MIN_VALUE;

    /**
     * The player went through a hoop.
     *
     * @param counted false: it was not its turn ({@code index} is then the one to pass first)
     * @param total   hoops passed since the start
     * @param delta   ahead of (negative) or behind the player's own best at this point, or {@link #NO_DELTA}
     */
    public record PassS2C(boolean counted, int index, int points, boolean bullseye, int total, int delta) implements CustomPacketPayload {
        public static final Type<PassS2C> TYPE = HoopPayloads.type("hoop_pass");
        public static final StreamCodec<FriendlyByteBuf, PassS2C> CODEC = CustomPacketPayload.codec((p, b) -> {
            b.writeBoolean(p.counted);
            b.writeVarInt(p.index);
            b.writeVarInt(p.points);
            b.writeBoolean(p.bullseye);
            b.writeVarInt(p.total);
            b.writeInt(p.delta);
        }, b -> new PassS2C(b.readBoolean(), b.readVarInt(), b.readVarInt(), b.readBoolean(), b.readVarInt(), b.readInt()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Somebody (the receiver or another player) went through a hoop: it lights up for everybody. */
    public record FlashS2C(String course, int index, boolean bullseye) implements CustomPacketPayload {
        public static final Type<FlashS2C> TYPE = HoopPayloads.type("hoop_flash");
        public static final StreamCodec<FriendlyByteBuf, FlashS2C> CODEC = CustomPacketPayload.codec((p, b) -> {
            b.writeUtf(p.course, 64);
            b.writeVarInt(p.index);
            b.writeBoolean(p.bullseye);
        }, b -> new FlashS2C(b.readUtf(64), b.readVarInt(), b.readBoolean()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * The end of a run.
     *
     * @param value    milliseconds from the first hoop to the last, or points
     * @param fromGo   milliseconds from the start signal if several players were sent off together, else -1
     * @param previous the player's best before this run, -1 = none
     * @param place    1-based place in the table, 0 = no new best
     */
    public record ResultS2C(String course, boolean scoring, int value, int fromGo, int previous, int place, int total, int bullseyes) implements CustomPacketPayload {
        public static final Type<ResultS2C> TYPE = HoopPayloads.type("hoop_result");
        public static final StreamCodec<FriendlyByteBuf, ResultS2C> CODEC = CustomPacketPayload.codec((p, b) -> {
            b.writeUtf(p.course, 64);
            b.writeBoolean(p.scoring);
            b.writeInt(p.value);
            b.writeInt(p.fromGo);
            b.writeInt(p.previous);
            b.writeVarInt(p.place);
            b.writeVarInt(p.total);
            b.writeVarInt(p.bullseyes);
        }, b -> new ResultS2C(b.readUtf(64), b.readBoolean(), b.readInt(), b.readInt(), b.readInt(), b.readVarInt(), b.readVarInt(), b.readVarInt()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** An answer to what the wand did (a language key and one argument). */
    public record AckS2C(String key, String arg) implements CustomPacketPayload {
        public static final Type<AckS2C> TYPE = HoopPayloads.type("hoop_ack");
        public static final StreamCodec<FriendlyByteBuf, AckS2C> CODEC = CustomPacketPayload.codec((p, b) -> {
            b.writeUtf(p.key, 128);
            b.writeUtf(p.arg, 128);
        }, b -> new AckS2C(b.readUtf(128), b.readUtf(128)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---------------------------------------------------------------- client to server

    /** Save a course. {@code oldId} not empty and different: it was renamed. */
    public record SaveC2S(String oldId, HoopCourse course) implements CustomPacketPayload {
        public static final Type<SaveC2S> TYPE = HoopPayloads.type("hoop_save");
        public static final StreamCodec<FriendlyByteBuf, SaveC2S> CODEC = CustomPacketPayload.codec((p, b) -> {
            b.writeUtf(p.oldId, 64);
            writeCourse(b, p.course);
        }, b -> new SaveC2S(b.readUtf(64), readCourse(b)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** {@code start}: begin a run with a countdown (or stop the one that is running); otherwise delete the course. */
    public record CourseC2S(boolean start, String id) implements CustomPacketPayload {
        public static final Type<CourseC2S> TYPE = HoopPayloads.type("hoop_do");
        public static final StreamCodec<FriendlyByteBuf, CourseC2S> CODEC = CustomPacketPayload.codec((p, b) -> {
            b.writeBoolean(p.start);
            b.writeUtf(p.id, 64);
        }, b -> new CourseC2S(b.readBoolean(), b.readUtf(64)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    static void register() {
        RideCompat.registerS2C(CourseS2C.TYPE, CourseS2C.CODEC);
        RideCompat.registerS2C(RemoveS2C.TYPE, RemoveS2C.CODEC);
        RideCompat.registerS2C(HudS2C.TYPE, HudS2C.CODEC);
        RideCompat.registerS2C(PassS2C.TYPE, PassS2C.CODEC);
        RideCompat.registerS2C(FlashS2C.TYPE, FlashS2C.CODEC);
        RideCompat.registerS2C(ResultS2C.TYPE, ResultS2C.CODEC);
        RideCompat.registerS2C(AckS2C.TYPE, AckS2C.CODEC);
        RideCompat.registerC2S(SaveC2S.TYPE, SaveC2S.CODEC);
        RideCompat.registerC2S(CourseC2S.TYPE, CourseC2S.CODEC);
    }
}
