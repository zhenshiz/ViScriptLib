package com.viscript_lib.util;

import com.lowdragmc.lowdraglib2.syncdata.annotation.SkipPersistedValue;
import com.viscript_lib.annotation.DontSkipPersisted;
import com.viscript_lib.syncdata.IDefaultInstanceCached;

/**
 * 在 LDLib2 持久化时省略与默认实例相同的字段。
 * <p>类或字段可用 {@link DontSkipPersisted} 退出默认值判断。
 * 显式指定的 {@link SkipPersistedValue} 方法优先，方法返回 false 时也不会再比较默认值。
 *
 * @see com.viscript_lib.mixin.PersistedParserMixin
 * @author Amotassic
 */
public interface ISkipDefaultedSerialize extends IDefaultInstanceCached {
}
