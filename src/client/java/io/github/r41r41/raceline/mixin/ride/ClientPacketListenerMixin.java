package io.github.r41r41.raceline.mixin.ride;

import io.github.r41r41.raceline.portal.PortalTransit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * ポータルで別ディメンションへ抜けた時だけ、次の 2 つを出さない（レース中に景色が途切れないように）。
 * 1) 次元切り替えの読み込み画面（読み込みの進み具合は画面が無くても数えられ、終われば普通に先へ進む）。
 * 2) 乗り直しの案内「Press Left Shift to dismount」（抜けるたびに乗り物が作り直されるため出てしまう）。
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Redirect(method = "startWaitingForNewLevel",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;setScreenAndShow(Lnet/minecraft/client/gui/screens/Screen;)V"))
    private void raceline$noLoadingScreenThroughPortal(Minecraft mc, Screen screen) {
        if (PortalTransit.active()) {
            //? if >=26.1 {
            if (!PortalTransit.LEGACY) {
                // 26.x: the server holds the player (and the boat) until the client reports "loaded", and the client reports it only when the
                // chunk section under the camera is built. Through a portal we say "loaded" at once; the chunks keep building meanwhile.
                this.levelLoadTracker = null;
                this.notifyPlayerLoaded();
            }
            //?}
            return;
        }
        mc.setScreenAndShow(screen);
    }

    //? if >=26.1 {
    @org.spongepowered.asm.mixin.Shadow
    private net.minecraft.client.multiplayer.LevelLoadTracker levelLoadTracker;

    @org.spongepowered.asm.mixin.Shadow
    private void notifyPlayerLoaded() {
        throw new AssertionError();
    }
    //?}

    @org.spongepowered.asm.mixin.injection.Inject(method = "handleMovePlayer", at = @At("TAIL"), require = 0)
    private void raceline$keepRoadLook(net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket packet,
                                      org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        io.github.r41r41.raceline.client.ride.RideLook.afterServerLook(mc.player);
        io.github.r41r41.raceline.client.ride.RideClient.afterServerPosition(mc.player, !packet.relatives().contains(net.minecraft.world.entity.Relative.Y_ROT));
    }

    //? if >=26.1 {
    @Redirect(method = "handleSetEntityPassengersPacket",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Hud;setOverlayMessage(Lnet/minecraft/network/chat/Component;Z)V"))
    private void raceline$noRemountHint(net.minecraft.client.gui.Hud hud, Component message, boolean animate) {
        if (PortalTransit.active()) return;
        hud.setOverlayMessage(message, animate);
    }
    //?} else {
    /*@Redirect(method = "handleSetEntityPassengersPacket",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;setOverlayMessage(Lnet/minecraft/network/chat/Component;Z)V"))
    private void raceline$noRemountHint(net.minecraft.client.gui.Gui gui, Component message, boolean animate) {
        if (PortalTransit.active()) return;
        gui.setOverlayMessage(message, animate);
    }
    *///?}
}
