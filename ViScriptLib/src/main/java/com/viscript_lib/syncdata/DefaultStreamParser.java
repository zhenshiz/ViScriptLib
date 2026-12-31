package com.viscript_lib.syncdata;

import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import com.viscript_lib.annotation.DontSkipStream;
import com.viscript_lib.syncdata.DefaultFieldCache.Property;
import com.viscript_lib.util.ISkipDefaultedSerialize;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.EndTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.neoforge.common.util.INBTSerializable;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Comparator;

/** 完整格式保留声明顺序。仅显式启用位图的类型按持久化键排序并省略默认字段。 */
final class DefaultStreamParser {
    private static final ClassValue<DefaultStreamParser> PARSERS = new ClassValue<>() {
        @Override
        protected DefaultStreamParser computeValue(@NotNull Class<?> type) {
            return new DefaultStreamParser(type);
        }
    };

    static DefaultStreamParser forType(Class<?> type) {
        return PARSERS.get(type);
    }

    private final DefaultFieldCache cache;
    private final Slot[] fields;
    private final int maskBytes;
    private final int unusedBits;
    private final boolean delegate;

    private DefaultStreamParser(Class<?> type) {
        cache = DefaultFieldCache.forType(type);
        var properties = cache.fields.toArray(Property[]::new);
        boolean compact = ISkipDefaultedStream.class.isAssignableFrom(type);
        if (compact) {
            // 父类在前，各层独立排序。位号只由字段声明决定，与默认实例能否创建无关。
            Arrays.sort(properties, Comparator.comparingInt(Property::depth)
                    .thenComparing(Property::key).thenComparing(p -> p.field().getName()));
        }
        fields = new Slot[properties.length];
        int bits = 0;
        for (int i = 0; i < fields.length; i++) {
            var property = properties[i];
            fields[i] = new Slot(property, property.canSkipStream() ? bits++ : -1);
        }
        maskBytes = (bits + 7) / 8;
        unusedBits = (bits & 7) == 0 ? 0 : 0xff << (bits & 7);
        delegate = type.isAnnotationPresent(DontSkipStream.class) || (compact && bits == 0);
    }

    private static RegistryFriendlyByteBuf registryBuffer(ByteBuf buf) {
        return buf instanceof RegistryFriendlyByteBuf registry ? registry
                : new RegistryFriendlyByteBuf(buf, Platform.getFrozenRegistry(), ConnectionType.NEOFORGE);
    }

    void write(ByteBuf buffer, IUntrackedStream object) {
        if (delegate) {
            PersistedParser.writeBuff(buffer, object);
            return;
        }
        var buf = registryBuffer(buffer);
        object.beforeSerialize();
        var defaults = maskBytes == 0 ? null : cache.defaultsFor((ISkipDefaultedStream) object);
        int start = buf.writerIndex();
        if (maskBytes != 0) buf.writeZero(maskBytes);
        for (var slot : fields) {
            var entry = slot.entry;
            try {
                if (slot.bit >= 0) {
                    if (defaults.length != 0 && DefaultFieldCache.sameValue(entry.field().get(object), defaults[entry.index()])) {
                        continue;
                    }
                    int pos = start + (slot.bit >>> 3);
                    buf.setByte(pos, buf.getUnsignedByte(pos) | slot.mask());
                }
                slot.write(buf, object);
            } catch (IllegalAccessException e) {
                throw new EncoderException("无法读取流式字段 " + entry.field(), e);
            }
        }
        var extra = object.serializeAdditionalNBT(buf.registryAccess());
        boolean present = extra != null && extra != EndTag.INSTANCE;
        buf.writeBoolean(present);
        if (present) ByteBufCodecs.TAG.encode(buf, extra);
        object.afterSerialize();
    }

    void read(ByteBuf buffer, IUntrackedStream object) {
        if (delegate) {
            PersistedParser.readBuff(buffer, object);
            return;
        }
        var buf = registryBuffer(buffer);
        object.beforeDeserialize();
        int start = buf.readerIndex();
        if (maskBytes != 0) {
            buf.skipBytes(maskBytes);
            if ((buf.getUnsignedByte(start + maskBytes - 1) & unusedBits) != 0) {
                throw new DecoderException("流式位图含未知字段 " + object.getClass().getName());
            }
        }
        var setters = DefaultFieldCache.SETTERS.get(object.getClass());
        var defaults = maskBytes == 0 ? null : cache.defaultsFor((ISkipDefaultedStream) object);
        IDefaultInstanceCached fresh = null;
        for (var slot : fields) {
            var entry = slot.entry;
            var field = entry.field();
            try {
                if (slot.bit < 0 || (buf.getByte(start + (slot.bit >>> 3)) & slot.mask()) != 0) {
                    slot.read(buf, object);
                } else {
                    if (defaults.length == 0) throw new DecoderException("无法恢复流式字段的默认值 " + field);
                    if (!slot.tryRestoreDefault(object, defaults[entry.index()])) {
                        // 缓存只用于比较，复用对象解码时不得把可变默认值泄漏给调用方。
                        if (fresh == null) fresh = ((ISkipDefaultedStream) object).getDefaultInstance();
                        if (fresh == object || !object.getClass().isInstance(fresh)) {
                            throw new DecoderException("无法创建独立默认实例以恢复 " + field);
                        }
                        slot.restoreMutable(buf, object, fresh);
                    }
                }
                if (entry.managed() != null) {
                    var setter = setters.get(field.getName());
                    if (setter != null) setter.invoke(object, field.get(object));
                }
            } catch (ReflectiveOperationException e) {
                throw new DecoderException("无法写入流式字段 " + field, e);
            }
        }
        if (buf.readBoolean()) object.deserializeAdditionalNBT(ByteBufCodecs.TAG.decode(buf), buf.registryAccess());
        object.afterDeserialize();
    }

    private record Slot(Property entry, int bit) {
        int mask() {
            return 1 << (bit & 7);
        }

        boolean tryRestoreDefault(Object object, Object initial) throws IllegalAccessException {
            var field = entry.field();
            if (DefaultFieldCache.sameValue(field.get(object), initial)) return true;
            if (initial == null || field.getType().isPrimitive() || initial instanceof String || initial instanceof Enum<?>) {
                field.set(object, initial);
                return true;
            }
            return false;
        }

        void restoreMutable(RegistryFriendlyByteBuf buf, Object object, Object fresh) throws ReflectiveOperationException {
            var field = entry.field();
            if (!Modifier.isFinal(field.getModifiers())) {
                field.set(object, field.get(fresh));
                return;
            }
            // final 集合及子对象可能被外部持有，由原访问器就地恢复。
            var local = new RegistryFriendlyByteBuf(buf.alloc().buffer(), buf.registryAccess(), buf.getConnectionType());
            try {
                write(local, fresh);
                read(local, object);
            } finally {
                local.release();
            }
        }

        void write(RegistryFriendlyByteBuf buf, Object object) throws IllegalAccessException {
            if (entry.managed() != null) {
                entry.managed().get().createUntrackedRef(object).readSyncToStream(buf);
                return;
            }
            var value = entry.field().get(object);
            buf.writeBoolean(value != null);
            if (value instanceof INBTSerializable<?> nbt) {
                ByteBufCodecs.TAG.encode(buf, nbt.serializeNBT(buf.registryAccess()));
            } else if (value != null) {
                PersistedParser.writeBuff(buf, value);
            }
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        void read(RegistryFriendlyByteBuf buf, Object object) throws ReflectiveOperationException {
            if (entry.managed() != null) {
                entry.managed().get().createUntrackedRef(object).writeSyncFromStream(buf);
                return;
            }
            var field = entry.field();
            if (!buf.readBoolean()) {
                field.set(object, null);
                return;
            }
            var value = field.get(object);
            if (value == null) {
                value = field.getType().getConstructor().newInstance();
                field.set(object, value);
            }
            if (value instanceof INBTSerializable nbt) {
                var data = ByteBufCodecs.TAG.decode(buf);
                if (value instanceof ISkipDefaultedSerialize child && data instanceof CompoundTag tag) {
                    DefaultFieldCache.completeStreamTag(child, tag, buf.registryAccess());
                }
                nbt.deserializeNBT(buf.registryAccess(), data);
            } else {
                PersistedParser.readBuff(buf, value);
            }
        }
    }
}
