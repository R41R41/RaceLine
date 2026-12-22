package io.github.r41r41.raceline.mixin.race;

import io.github.r41r41.raceline.race.Race;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A racer who quits leaves the room before they are saved, on the server thread (the disconnect event comes from the network thread, often after the save). */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Inject(method = "remove", at = @At("HEAD"))
    private void raceline$leaveRace(ServerPlayer player, CallbackInfo ci) {
        Race.quit(player);
    }
}
