package com.viscript_lib.syncdata;

import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import org.jetbrains.annotations.Nullable;

/** 为 NBT 和网络包提供按运行时类型缓存的默认值。 */
public interface IDefaultInstanceCached extends IPersistedSerializable {
    /**
     * 创建独立的默认实例。没有公开无参构造方法时可覆写，返回 null 表示不省略默认值。
     * 首次取得的字段值用于同一类型的所有比较。复用旧对象解码时，可能再次调用以恢复可变字段。
     */
    @Nullable
    default IDefaultInstanceCached getDefaultInstance() {
        try {
            return getClass().getConstructor().newInstance();
        } catch (ReflectiveOperationException | SecurityException e) {
            return null;
        }
    }
}
