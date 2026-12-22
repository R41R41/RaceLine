package io.github.r41r41.raceline.ride;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;

import java.util.function.Consumer;

/** The few places where Fabric API's names differ between the 1.21.11 and 26.x builds. */
public final class RideCompat {
    private RideCompat() {}

    public static <T extends CustomPacketPayload> void registerC2S(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
        //? if >=26.1 {
        PayloadTypeRegistry.serverboundPlay().register(type, codec);
        //?} else {
        /*PayloadTypeRegistry.playC2S().register(type, codec);
        *///?}
    }

    public static <T extends CustomPacketPayload> void registerS2C(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
        //? if >=26.1 {
        PayloadTypeRegistry.clientboundPlay().register(type, codec);
        //?} else {
        /*PayloadTypeRegistry.playS2C().register(type, codec);
        *///?}
    }

    public static void onEndLevelTick(Consumer<ServerLevel> handler) {
        //? if >=26.1 {
        ServerTickEvents.END_LEVEL_TICK.register(handler::accept);
        //?} else {
        /*ServerTickEvents.END_WORLD_TICK.register(handler::accept);
        *///?}
    }
}
