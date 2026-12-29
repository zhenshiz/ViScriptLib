package com.viscript_lib.syncdata;

import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.syncdata.IProviderAwareNBTSerializable;
import com.lowdragmc.lowdraglib2.syncdata.ManagedFieldUtils;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.lowdragmc.lowdraglib2.syncdata.field.ManagedKey;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import com.viscript_lib.ViScriptLib;
import com.viscript_lib.annotation.DontSkipStream;
import com.viscript_lib.syncdata.IDefaultInstanceCached.DefaultFieldCache;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.EndTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

/** 仅供 ISkipDefaultedStream 使用。位图只记录可省略的字段，置位表示后面有值，低位在前。 */
final class DefaultStreamParser {
    private static final ClassValue<DefaultStreamParser> PARSERS = new ClassValue<>() {
        @Override
        protected DefaultStreamParser computeValue(@NotNull Class<?> type) {
            return new DefaultStreamParser(type);
        }
    };

    // 只在首次解码时取一次 LDLib2 的缓存，纯写入端不需要加载 setter 的参数类型。
    private static final class Setters extends ClassValue<Map<String, Method>> {
        private static final ClassValue<Map<String, Method>> CACHE = load();

        @SuppressWarnings("unchecked")
        private static ClassValue<Map<String, Method>> load() {
            try {
                var field = PersistedParser.class.getDeclaredField("SETTERS");
                if (Modifier.isStatic(field.getModifiers()) && field.trySetAccessible() &&
                        field.get(null) instanceof ClassValue<?> cache) return (ClassValue<Map<String, Method>>) cache;
            } catch (ReflectiveOperationException | SecurityException | TypeNotPresentException ignored) {
                // 后续版本可能调整私有字段，仍需按子类优先的顺序调用 setter。
            }
            ViScriptLib.LOGGER.warn("无法复用 PersistedParser.SETTERS，将单独缓存 @ConfigSetter 方法");
            return new Setters();
        }

        @Override
        protected Map<String, Method> computeValue(@NotNull Class<?> type) {
            var setters = new HashMap<String, Method>();
            for (Class<?> owner = type; owner != Object.class; owner = owner.getSuperclass()) {
                for (var method : owner.getDeclaredMethods()) {
                    var setter = method.getAnnotation(ConfigSetter.class);
                    if (setter == null || setters.containsKey(setter.field())) continue;
                    method.setAccessible(true);
                    setters.put(setter.field(), method);
                }
            }
            return Map.copyOf(setters);
        }
    }

    static DefaultStreamParser forType(Class<?> type) {
        return PARSERS.get(type);
    }

    private final StreamField[] fields;
    private final int maskBytes;
    private final int unusedBits;

    private DefaultStreamParser(Class<?> type) {
        var hierarchy = new ArrayList<Class<?>>();
        if (!type.isAnnotationPresent(DontSkipStream.class)) {
            for (Class<?> owner = type; owner != Object.class; owner = owner.getSuperclass()) hierarchy.add(owner);
        }
        // 父类在前，各层按持久化键及字段名排序。位号只由声明决定，不能受默认实例构造结果影响。
        var entries = new ArrayList<StreamField>();
        int bit = 0;
        for (int i = hierarchy.size() - 1; i >= 0; i--) {
            var owner = hierarchy.get(i);
            boolean required = owner.isAnnotationPresent(DontSkipStream.class);
            var declared = Arrays.stream(owner.getDeclaredFields())
                    .filter(f -> !Modifier.isStatic(f.getModifiers()) && PersistedParser.persistedKey(f) != null)
                    .sorted(Comparator.comparing(PersistedParser::persistedKey).thenComparing(Field::getName))
                    .toList();
            for (var field : declared) {
                field.setAccessible(true);
                var configurable = field.getAnnotation(Configurable.class);
                boolean sub = configurable != null ? configurable.subConfigurable()
                        : field.getAnnotation(Persisted.class).subPersisted();
                int index = required || field.isAnnotationPresent(DontSkipStream.class) ? -1 : bit++;
                entries.add(new StreamField(field, index, sub ? null : ManagedFieldUtils.createKey(field)));
            }
        }
        fields = entries.toArray(StreamField[]::new);
        maskBytes = (bit + 7) / 8;
        unusedBits = (bit & 7) == 0 ? 0 : 0xff << (bit & 7);
    }

    void write(ByteBuf buffer, ISkipDefaultedStream object) {
        if (maskBytes == 0) {
            PersistedParser.writeBuff(buffer, object);
            return;
        }
        var buf = buffer instanceof FriendlyByteBuf friendly ? friendly : new FriendlyByteBuf(buffer);
        var provider = Platform.getFrozenRegistry();
        object.beforeSerialize();
        var defaults = DefaultFieldCache.defaultsFor(object);
        int start = buf.writerIndex();
        buf.writeZero(maskBytes);
        for (var entry : fields) {
            try {
                if (entry.bit >= 0) {
                    var cached = defaults.get(entry.field);
                    if (cached != null && cached.useForStream()
                            && DefaultFieldCache.sameValue(entry.field.get(object), cached.value())) continue;
                    // 单次遍历，回填位图时不改变写指针。
                    int pos = start + entry.byteOffset();
                    buf.setByte(pos, buf.getUnsignedByte(pos) | entry.mask());
                }
                entry.write(buf, object, provider);
            } catch (IllegalAccessException e) {
                throw new EncoderException("无法读取流式字段 " + entry.field, e);
            }
        }
        var additional = object.serializeAdditionalNBT(provider);
        boolean present = additional != null && additional != EndTag.INSTANCE;
        buf.writeBoolean(present);
        if (present) writeTag(buf, additional);
        object.afterSerialize();
    }

    void read(ByteBuf buffer, ISkipDefaultedStream object) {
        if (maskBytes == 0) {
            PersistedParser.readBuff(buffer, object);
            return;
        }
        var buf = buffer instanceof FriendlyByteBuf friendly ? friendly : new FriendlyByteBuf(buffer);
        var provider = Platform.getFrozenRegistry();
        object.beforeDeserialize();
        int start = buf.readerIndex();
        buf.skipBytes(maskBytes);
        if ((buf.getUnsignedByte(start + maskBytes - 1) & unusedBits) != 0) {
            throw new DecoderException("流式字段位图含未知字段 " + object.getClass().getName());
        }
        var setters = Setters.CACHE.get(object.getClass());
        var defaults = DefaultFieldCache.defaultsFor(object);
        IDefaultInstanceCached fresh = null;
        for (var entry : fields) {
            var field = entry.field;
            try {
                if (entry.bit < 0 || (buf.getByte(start + entry.byteOffset()) & entry.mask()) != 0) {
                    entry.read(buf, object, provider);
                } else {
                    var cached = defaults.get(field);
                    if (cached == null || !cached.useForStream()) {
                        throw new DecoderException("无法恢复流式字段的默认值 " + field);
                    }
                    // 新对象通常已是默认值。复用旧对象时，所有需要重置的可变字段共用一个新实例。
                    if (!entry.tryRestoreDefault(object, cached.value())) {
                        if (fresh == null) fresh = object.getDefaultInstance();
                        if (!object.getClass().isInstance(fresh) || fresh == object) {
                            throw new DecoderException("无法创建独立默认实例以恢复 " + field);
                        }
                        entry.restoreMutable(object, fresh, buf, provider);
                    }
                }
                if (entry.key != null) {
                    var setter = setters.get(field.getName());
                    if (setter != null) setter.invoke(object, field.get(object));
                }
            } catch (ReflectiveOperationException e) {
                throw new DecoderException("无法写入流式字段 " + field, e);
            }
        }
        if (buf.readBoolean()) object.deserializeAdditionalNBT(readTag(buf), provider);
        object.afterDeserialize();
    }

    private static void writeSub(FriendlyByteBuf buf, Object value, HolderLookup.Provider provider) {
        buf.writeBoolean(value != null);
        if (value instanceof IProviderAwareNBTSerializable<?> aware) {
            writeTag(buf, aware.serializeNBT(provider));
        } else if (value instanceof INBTSerializable<?> serializable) {
            writeTag(buf, serializable.serializeNBT());
        } else if (value != null) {
            PersistedParser.writeBuff(buf, value);
        }
    }

    /** 子对象按 LDLib2 的约定就地读取，普通字段交给 ManagedKey。 */
    private record StreamField(Field field, int bit, ManagedKey key) {
        int byteOffset() {
            return bit >>> 3;
        }

        int mask() {
            return 1 << (bit & 7);
        }

        /** 已是默认值时保留原引用，只有不可变值可以从缓存直接赋回。 */
        boolean tryRestoreDefault(Object object, Object value) throws IllegalAccessException {
            if (DefaultFieldCache.sameValue(field.get(object), value)) return true;
            if (value == null || field.getType().isPrimitive() || value instanceof String || value instanceof Enum<?>) {
                field.set(object, value);
                return true;
            }
            return false;
        }

        void restoreMutable(Object object, Object fresh, FriendlyByteBuf buf, HolderLookup.Provider provider)
                throws ReflectiveOperationException {
            if (!Modifier.isFinal(field.getModifiers())) {
                field.set(object, field.get(fresh));
                return;
            }
            // final 集合和子对象可能被外部持有，沿用原访问器就地恢复，避免替换引用。
            var local = new FriendlyByteBuf(buf.alloc().buffer());
            try {
                write(local, fresh, provider);
                read(local, object, provider);
            } finally {
                local.release();
            }
        }

        void write(FriendlyByteBuf buf, Object object, HolderLookup.Provider provider) throws IllegalAccessException {
            if (key != null) {
                key.createUntrackedRef(object).readSyncToStream(buf);
            } else {
                writeSub(buf, field.get(object), provider);
            }
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        void read(FriendlyByteBuf buf, Object object, HolderLookup.Provider provider) throws ReflectiveOperationException {
            if (key != null) {
                key.createUntrackedRef(object).writeSyncFromStream(buf);
                return;
            }
            if (!buf.readBoolean()) {
                field.set(object, null);
                return;
            }
            var value = field.get(object);
            if (value == null) {
                value = field.getType().getConstructor().newInstance();
                field.set(object, value);
            }
            if (value instanceof IProviderAwareNBTSerializable aware) {
                aware.deserializeNBT(provider, readTag(buf));
            } else if (value instanceof INBTSerializable serializable) {
                serializable.deserializeNBT(readTag(buf));
            } else {
                PersistedParser.readBuff(buf, value);
            }
        }
    }

    private static void writeTag(FriendlyByteBuf buf, Tag tag) {
        var wrapper = new CompoundTag();
        wrapper.put("value", tag);
        buf.writeNbt(wrapper);
    }

    private static Tag readTag(FriendlyByteBuf buf) {
        var wrapper = buf.readNbt();
        if (wrapper == null || !wrapper.contains("value")) throw new DecoderException("缺少流式 NBT 数据");
        return wrapper.get("value");
    }
}
