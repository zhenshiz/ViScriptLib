package com.viscript_lib.util;

import com.lowdragmc.lowdraglib2.syncdata.annotation.SkipPersistedValue;
import com.viscript_lib.annotation.DontSkipPersisted;
import com.viscript_lib.syncdata.DefaultFieldCache;
import com.viscript_lib.syncdata.IDefaultInstanceCached;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.NotNull;

/**
 * 通过对象的 serializeNBT 或 LDLib2 的 createCodec 保存时省略默认字段。
 * 类或字段可用 {@link DontSkipPersisted} 退出。显式的 {@link SkipPersistedValue} 优先，
 * 返回 false 时即使字段等于默认值也会保存。读取仍由 LDLib2 处理。
 *
 * @author Amotassic
 */
public interface ISkipDefaultedSerialize extends IDefaultInstanceCached {
    @Override
    default CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        return DefaultFieldCache.serializeNBT(this, provider);
    }
}
