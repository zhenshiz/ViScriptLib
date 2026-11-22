package com.viscript_lib.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.lowdragmc.lowdraglib2.editor.settings.AppearanceSettings;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerScreen;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Minecraft.class)
public abstract class MinecraftEditorGuiScaleMixin {
    @Shadow
    @Nullable
    public Screen screen;

    @WrapMethod(method = "setScreen")
    private void viscript_lib$restoreEditorGuiScale(@Nullable Screen next, Operation<Void> original) {
        var previousScreen = screen;
        var previous = viscript_lib$editorWindow(previousScreen);
        original.call(next);
        if (previous == null || screen == previousScreen || previous.isInOsWindow()) return;

        var current = viscript_lib$editorWindow(screen);
        if (current == previous) return;

        int gameScale = ((EditorWindowAccessor) previous).viscript_lib$getInitialScreenScale();
        if (current != null) {
            // 新编辑器在切换界面前就已应用缩放，继承进入上一编辑器之前的游戏缩放。
            ((EditorWindowAccessor) current).viscript_lib$setInitialScreenScale(gameScale);
            var editor = current.getCurrentEditor();
            if (editor != null && AppearanceSettings.of(editor).filter(settings -> settings.getScreenScale() >= 0).isPresent()) {
                return;
            }
        }
        // Esc 和外部界面切换可以跳过 EditorWindow 的关闭流程。切换后再恢复，避免重建旧界面。
        ((Minecraft) (Object) this).options.guiScale().set(gameScale);
    }

    @Unique
    @Nullable
    private static EditorWindow viscript_lib$editorWindow(@Nullable Screen screen) {
        var ui = switch (screen) {
            case ModularUIContainerScreen container -> container.getMenu().getModularUI();
            case ModularUIScreen modular -> modular.getModularUI();
            case null, default -> null;
        };
        return ui != null && ui.ui.rootElement instanceof EditorWindow window ? window : null;
    }
}
