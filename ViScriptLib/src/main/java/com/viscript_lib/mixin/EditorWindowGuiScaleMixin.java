package com.viscript_lib.mixin;

import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = EditorWindow.class, remap = false)
public abstract class EditorWindowGuiScaleMixin {
    @Shadow
    private int initialScreenScale;

    @Inject(method = "backInGameWindow", at = @At("HEAD"))
    private void viscript_lib$captureScaleOnResume(CallbackInfo ci) {
        var minecraft = Minecraft.getInstance();
        var ui = ((EditorWindow) (Object) this).getModularUI();
        if (minecraft.screen == null || ui == null || ui.getScreen() != minecraft.screen) {
            initialScreenScale = minecraft.options.guiScale().get();
        }
    }

    @Inject(method = "hostAsScreen", at = @At("HEAD"))
    private void viscript_lib$captureScaleWhenDockingAsScreen(CallbackInfo ci) {
        if (((EditorWindow) (Object) this).isInOsWindow()) {
            initialScreenScale = Minecraft.getInstance().options.guiScale().get();
        }
    }
}
