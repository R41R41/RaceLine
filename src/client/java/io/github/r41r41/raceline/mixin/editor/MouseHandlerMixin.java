package io.github.r41r41.raceline.mixin.editor;

import io.github.r41r41.raceline.client.editor.EditorClient;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While the course wand is held, the mouse wheel drives the editor (distance, part size, bank) instead of the hotbar. */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Inject(method = "onScroll(JDD)V", at = @At("HEAD"), cancellable = true)
    private void raceline$editorScroll(long window, double xOffset, double yOffset, CallbackInfo ci) {
        if (EditorClient.onScroll(yOffset) || io.github.r41r41.raceline.client.hoop.HoopEditor.onScroll(yOffset)) ci.cancel();
    }
}
