package com.viscript_lib.event;

import com.lowdragmc.lowdraglib2.syncdata.AccessorRegistries;
import com.lowdragmc.lowdraglib2.syncdata.accessor.direct.CustomDirectAccessor;
import com.lowdragmc.lowdraglib2.syncdata.accessor.direct.RegistryAccessor;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;

import java.util.function.Supplier;

/**
 * VSL 早期访问器注册上下文。
 *
 * <p>这个类不会再通过 NeoForge 事件总线分发。需要注册访问器的附属模组应提供
 * {@code @ViScriptRegisterAccessors} 静态方法，并在方法参数里接收本对象。
 */
public class RegisterAccessorEvent {

    /**
     * 注册普通可持久化数据类的直接访问器。
     */
    public <T> void register(Class<T> type, Supplier<T> factory) {
        register(type, factory, true);
    }

    /**
     * 注册普通可持久化数据类，并按需启用变化标记。
     *
     * <p>默认启用 {@code codecMark}，让托管字段能发现同一实例内部的变化。
     * 关闭后只通过 {@link Object#equals(Object)} 比较，适用于不可变值或仅整值替换的类型。
     * 一次性流式读写可实现 {@link com.viscript_lib.syncdata.ISkipDefaultedStream}。
     */
    public <T> void register(Class<T> type, Supplier<T> factory, boolean codecMark) {
        var builder = CustomDirectAccessor.builder(type)
                .codec(PersistedParser.createCodec(factory))
                .streamCodec(PersistedParser.createStreamCodec(factory));
        if (codecMark) {
            builder.codecMark();
        }
        AccessorRegistries.registerAccessor(builder.build(), 0);
    }

    /**
     * 注册基于 Minecraft 注册表 id 序列化的访问器。
     */
    public void register(RegistryAccessor<?> accessor) {
        AccessorRegistries.registerAccessor(accessor, 100);
    }
}
