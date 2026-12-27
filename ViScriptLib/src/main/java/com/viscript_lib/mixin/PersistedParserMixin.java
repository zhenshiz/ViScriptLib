package com.viscript_lib.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import com.viscript_lib.ViScriptLib;
import com.viscript_lib.util.ISkipDefaultedSerialize;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.lang.reflect.Field;
import java.util.Map;

@Mixin(value = PersistedParser.class, remap = false)
public class PersistedParserMixin {

    @WrapOperation(method = "serializeInternal", at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"))
    private static Object serializeInternal(Map instance, Object fieldName, Operation<Object> original, @Local(argsOnly = true) Object object, @Local(name = "field") Field field) {
        // 注入原方法的获取跳过序列化方法，如需跳过序列化，就返回alwaysPass方法
        Object called = original.call(instance, fieldName);
        if (called != null) return called;
        // 如果存储的默认值里面没有该类，则不跳过字段序列化
        var map = ISkipDefaultedSerialize.defaultValues.get(object.getClass().getName());
        if (map == null) return null;

        Object defaultValue = map.get(field.getName());
        if (defaultValue == null) return null;
        // 如果字段值与缓存的默认值相同，则让isStatic()返回true，跳过字段序列化
        Object value;
        field.setAccessible(true);
        try {
            value = field.get(object);
        } catch (Exception e) {
            return null;
        }
        // 针对ItemStack优化一手
        return value instanceof ItemStack s1 && defaultValue instanceof ItemStack s2 && ItemStack.matches(s1, s2) ||
                value != null && value.equals(defaultValue) ? ViScriptLib.alwaysPassMethod : null;
    }
}
