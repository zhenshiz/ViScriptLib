package com.viscript_lib.syncdata;

import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import com.viscript_lib.annotation.DontSkipPersisted;
import com.viscript_lib.annotation.DontSkipStream;
import com.viscript_lib.util.ISkipDefaultedSerialize;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;

/** 为 NBT 和流式编码提供同一组按运行时类型缓存的默认值。 */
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

    /** 只保留参与比较的字段，两个接口共享一次初始化，分别应用各自的注解。 */
    final class DefaultFieldCache {
        private static final ClassValue<DefaultFieldCache> CACHES = new ClassValue<>() {
            @Override
            protected DefaultFieldCache computeValue(@NotNull Class<?> type) {
                return new DefaultFieldCache(type);
            }
        };

        // 缺少记录表示没有可用的默认值，记录中的 null 则是有效的流式默认值。
        record FieldDefault(@Nullable Object value, boolean useForNbt, boolean useForStream) {}

        private final boolean nbt;
        private final boolean stream;
        private volatile Map<Field, FieldDefault> defaults;
        private boolean initializing;

        private DefaultFieldCache(Class<?> type) {
            nbt = ISkipDefaultedSerialize.class.isAssignableFrom(type) && !type.isAnnotationPresent(DontSkipPersisted.class);
            stream = ISkipDefaultedStream.class.isAssignableFrom(type) && !type.isAnnotationPresent(DontSkipStream.class);
        }

        public static boolean matches(ISkipDefaultedSerialize object, Field field) {
            var cache = CACHES.get(object.getClass());
            if (!cache.nbt) return false;
            var entry = cache.get(object).get(field);
            if (entry == null || !entry.useForNbt()) return false;
            try {
                // LDLib2 2.2.53 在缓存持久化字段时已设置访问权限。
                return sameValue(field.get(object), entry.value());
            } catch (IllegalAccessException ignored) {
                return false;
            }
        }

        static Map<Field, FieldDefault> defaultsFor(IDefaultInstanceCached object) {
            return CACHES.get(object.getClass()).get(object);
        }

        static boolean sameValue(Object value, Object defaultValue) {
            if (value == defaultValue) return true;
            if (value instanceof ItemStack item && defaultValue instanceof ItemStack other) {
                return ItemStack.matches(item, other);
            }
            return value != null && value.equals(defaultValue);
        }

        private Map<Field, FieldDefault> get(IDefaultInstanceCached object) {
            var values = defaults;
            return values != null ? values : initialize(object);
        }

        private synchronized Map<Field, FieldDefault> initialize(IDefaultInstanceCached object) {
            if (defaults != null) return defaults;
            // 构造默认实例时可能重入同类序列化，本次写全字段，外层初始化仍可正常完成。
            if (initializing) return Map.of();
            initializing = true;
            try {
                return defaults = collectFields(object);
            } finally {
                initializing = false;
            }
        }

        private Map<Field, FieldDefault> collectFields(IDefaultInstanceCached object) {
            var type = object.getClass();
            var instance = object.getDefaultInstance();
            if (instance == object || !type.isInstance(instance)) return Map.of();

            var fields = new HashMap<Field, FieldDefault>();
            for (Class<?> owner = type; owner != Object.class; owner = owner.getSuperclass()) {
                boolean save = nbt && !owner.isAnnotationPresent(DontSkipPersisted.class);
                boolean send = stream && !owner.isAnnotationPresent(DontSkipStream.class);
                if (!save && !send) continue;
                for (var field : owner.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || PersistedParser.persistedKey(field) == null) continue;
                    try {
                        if (!field.trySetAccessible()) continue;
                        var value = field.get(instance);
                        // NBT 的 null 保留 LDLib2 的编码。流式位图可以区分默认 null 与缺少默认实例。
                        boolean useForNbt = save && value != null && !field.isAnnotationPresent(DontSkipPersisted.class);
                        boolean useForStream = send && !field.isAnnotationPresent(DontSkipStream.class);
                        if (useForNbt || useForStream) {
                            fields.put(field, new FieldDefault(value, useForNbt, useForStream));
                        }
                    } catch (IllegalAccessException | SecurityException ignored) {
                        // 无法读取默认值时始终编码该字段。
                    }
                }
            }
            return Map.copyOf(fields);
        }
    }
}
