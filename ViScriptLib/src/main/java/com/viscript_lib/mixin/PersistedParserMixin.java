package com.viscript_lib.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import com.viscript_lib.ViScriptLib;
import com.viscript_lib.syncdata.IDefaultInstanceCached.DefaultFieldCache;
import com.viscript_lib.util.ISkipDefaultedSerialize;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.lang.reflect.Field;

@Mixin(value = PersistedParser.class, remap = false)
public class PersistedParserMixin {

    @ModifyExpressionValue(method = "serializeInternal", at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"))
    private static Object viscriptLib$defaultSkipMethod(Object skipMethod, @Local(argsOnly = true) Object object,
                                                       @Local(name = "field") Field field) {
        if (skipMethod != null || !(object instanceof ISkipDefaultedSerialize serializable)) {
            return skipMethod;
        }
        // 保留 LDLib2 自己的跳过分支，命中默认值时只替换本次查询的结果。
        return DefaultFieldCache.matches(serializable, field) ? ViScriptLib.alwaysPassMethod : null;
    }
}
