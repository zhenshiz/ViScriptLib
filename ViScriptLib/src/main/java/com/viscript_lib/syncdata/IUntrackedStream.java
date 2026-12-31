package com.viscript_lib.syncdata;

import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import io.netty.buffer.ByteBuf;

/**
 * 按 LDLib2 的字段顺序传输完整对象。一次性读写无需建立脏检查快照，
 * 实际托管字段仍使用其注册的变化标记。需要省略默认字段时使用 {@link ISkipDefaultedStream}。
 */
public interface IUntrackedStream extends IPersistedSerializable {
    @Override
    default void writeToBuff(ByteBuf buf) {
        DefaultStreamParser.forType(getClass()).write(buf, this);
    }

    @Override
    default void readFromBuff(ByteBuf buf) {
        DefaultStreamParser.forType(getClass()).read(buf, this);
    }
}
