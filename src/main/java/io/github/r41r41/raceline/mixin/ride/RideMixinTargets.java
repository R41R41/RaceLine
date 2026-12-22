package io.github.r41r41.raceline.mixin.ride;

/** Names of the vanilla methods the movement-check mixin targets; they differ between versions. Constants are inlined by javac. */
final class RideMixinTargets {
    private RideMixinTargets() {}

    //? if >=26.1 {
    /** 26.x moved the body of handleMovePlayer into this method. */
    static final String PLAYER_MOVE = "handlePlayerPositionChange(DDDFFZZ)V";
    //?} else {
    /*static final String PLAYER_MOVE = "handleMovePlayer(Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;)V";
    *///?}
    static final String VEHICLE_MOVE = "handleMoveVehicle(Lnet/minecraft/network/protocol/game/ServerboundMoveVehiclePacket;)V";
}
