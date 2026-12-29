package com.viscript_lib.syncdata;

import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import com.viscript_lib.annotation.DontSkipStream;
import io.netty.buffer.ByteBuf;

/**
 * 通过 LDLib2 的 {@link PersistedParser#createStreamCodec} 或本接口的读写方法传输完整对象时，
 * 用位图省略与默认实例相同的字段。可与 {@link com.viscript_lib.util.ISkipDefaultedSerialize} 独立使用。
 *
 * <p>每八个可省略字段占一个位图字节，末尾不足八个也占一个字节。先父类后子类，
 * 各层按持久化键及字段名排序。位为 0 时恢复默认值，复用对象时也不会保留旧值。
 * 无法创建默认实例时发送全部字段，仍保留协议约定的位图。
 *
 * <p>收发双方必须使用相同的字段定义、注解和默认值。变更这些约定时应同步更新网络协议。
 * 不稳定的默认值请标注 {@link DontSkipStream}。直接调用 {@link PersistedParser#writeBuff}
 * 和 {@link PersistedParser#readBuff} 仍使用 LDLib2 原格式，不可与本接口的格式混用。
 */
public interface ISkipDefaultedStream extends IDefaultInstanceCached {
    @Override
    default void writeToBuff(ByteBuf buf) {
        DefaultStreamParser.forType(getClass()).write(buf, this);
    }

    @Override
    default void readFromBuff(ByteBuf buf) {
        DefaultStreamParser.forType(getClass()).read(buf, this);
    }
}
