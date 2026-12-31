package com.viscript_lib.accessor;

import com.lowdragmc.lowdraglib2.syncdata.AccessorRegistries;
import com.lowdragmc.lowdraglib2.syncdata.accessor.direct.CustomDirectAccessor;
import com.lowdragmc.lowdraglib2.syncdata.accessor.direct.RegistryAccessor;
import com.viscript_lib.annotation.ViScriptRegisterAccessors;
import com.viscript_lib.event.RegisterAccessorEvent;
import com.viscript_lib.util.item.ViScriptItemStack;
import com.viscript_lib.stage.StageFlagGroup;
import com.viscript_lib.stage.StageRestriction;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * VSL 自己需要在 LDLib2 RPC 扫描前注册的访问器。
 */
public final class ViScriptLibAccessors {
    private ViScriptLibAccessors() {
    }

    @ViScriptRegisterAccessors
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void register(RegisterAccessorEvent event) {
        event.register(StageFlagGroup.class, StageFlagGroup::new);
        event.register(StageRestriction.class, StageRestriction::new);
        event.register(RegistryAccessor.of(
                DataComponentType.class,
                (Registry) BuiltInRegistries.DATA_COMPONENT_TYPE
        ));
        AccessorRegistries.registerAccessor(CustomDirectAccessor.builder(ViScriptItemStack.class)
                .codec(ViScriptItemStack.CODEC)
                .streamCodec(ViScriptItemStack.STREAM_CODEC)
                // ViScriptItemStack 只通过替换实例修改内容，本身不会原地改变。
                // 直接访问器已经足够，避免每次只读快照都重新编码物品组件。
                .build(), 0);
    }
}
