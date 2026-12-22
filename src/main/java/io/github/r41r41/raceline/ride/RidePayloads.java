package io.github.r41r41.raceline.ride;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Network payloads of the ride layer. */
public final class RidePayloads {
    private RidePayloads() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("raceline", path);
    }

    /** Client to server: the state of the entity this client drives (itself or its vehicle). */
    public record StateC2S(RideStateData data) implements CustomPacketPayload {
        public static final Type<StateC2S> TYPE = new Type<>(id("ride_state_c2s"));
        public static final StreamCodec<FriendlyByteBuf, StateC2S> CODEC =
                CustomPacketPayload.codec((p, b) -> p.data.write(b), b -> new StateC2S(RideStateData.read(b)));

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Server to clients: the state of an entity somebody else (or the server) drives. */
    public record StateS2C(RideStateData data) implements CustomPacketPayload {
        public static final Type<StateS2C> TYPE = new Type<>(id("ride_state_s2c"));
        public static final StreamCodec<FriendlyByteBuf, StateS2C> CODEC =
                CustomPacketPayload.codec((p, b) -> p.data.write(b), b -> new StateS2C(RideStateData.read(b)));

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Server to one client: the dev autopilot switch. */
    public record AutopilotS2C(boolean on) implements CustomPacketPayload {
        public static final Type<AutopilotS2C> TYPE = new Type<>(id("ride_autopilot"));
        public static final StreamCodec<FriendlyByteBuf, AutopilotS2C> CODEC =
                CustomPacketPayload.codec((p, b) -> b.writeBoolean(p.on), b -> new AutopilotS2C(b.readBoolean()));

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * Server to the controlling client: the road state after the vehicle went through a portal into ANOTHER dimension (the vehicle
     * is a new entity there, so the client has no road session for it). The client installs it as soon as it drives that entity.
     */
    public record CarryS2C(RideStateData data) implements CustomPacketPayload {
        public static final Type<CarryS2C> TYPE = new Type<>(id("ride_carry"));
        public static final StreamCodec<FriendlyByteBuf, CarryS2C> CODEC =
                CustomPacketPayload.codec((p, b) -> p.data.write(b), b -> new CarryS2C(RideStateData.read(b)));

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void register() {
        RideCompat.registerC2S(StateC2S.TYPE, StateC2S.CODEC);
        RideCompat.registerS2C(StateS2C.TYPE, StateS2C.CODEC);
        RideCompat.registerS2C(AutopilotS2C.TYPE, AutopilotS2C.CODEC);
        RideCompat.registerS2C(CarryS2C.TYPE, CarryS2C.CODEC);
    }
}
