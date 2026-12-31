package com.viscript_lib.syncdata;

import com.google.common.base.Suppliers;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.syncdata.ManagedFieldUtils;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.lowdragmc.lowdraglib2.syncdata.annotation.SkipPersistedValue;
import com.lowdragmc.lowdraglib2.syncdata.field.ManagedKey;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import com.viscript_lib.annotation.DontSkipPersisted;
import com.viscript_lib.annotation.DontSkipStream;
import com.viscript_lib.util.ISkipDefaultedSerialize;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.EndTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/** 只扫描实现了 ViScript 接口的数据类，字段键和编解码器使用 LDLib2 的公开 API。 */
public final class DefaultFieldCache {
    private static final ClassValue<DefaultFieldCache> CACHE = new ClassValue<>() {
        @Override
        protected DefaultFieldCache computeValue(@NotNull Class<?> type) {
            return new DefaultFieldCache(type);
        }
    };
    private static final ClassValue<Map<String, Method>> SKIPS = methods(SkipPersistedValue.class, SkipPersistedValue::field);
    static final ClassValue<Map<String, Method>> SETTERS = methods(ConfigSetter.class, ConfigSetter::field);

    // 方法参数可能包含另一侧没有的类。仅在写 NBT 或读流时分别解析，子类优先。
    private static <A extends Annotation> ClassValue<Map<String, Method>> methods(Class<A> annotation, Function<A, String> name) {
        return new ClassValue<>() {
            @Override
            protected Map<String, Method> computeValue(@NotNull Class<?> type) {
                var methods = new HashMap<String, Method>();
                for (Class<?> owner = type; owner != Object.class; owner = owner.getSuperclass()) {
                    for (var method : owner.getDeclaredMethods()) {
                        var marker = method.getAnnotation(annotation);
                        if (marker == null || methods.putIfAbsent(name.apply(marker), method) != null) continue;
                        method.setAccessible(true);
                    }
                }
                return Map.copyOf(methods);
            }
        };
    }

    /** 跳过字段时无需加载其泛型参数。子对象直接走自身的序列化方法。 */
    record Property(int index, int depth, Field field, String key, @Nullable Supplier<ManagedKey> managed,
                    boolean canSkipNbt, boolean canSkipStream) {}

    static DefaultFieldCache forType(Class<?> type) {
        return CACHE.get(type);
    }

    final List<Property> fields;
    private static final Object[] NO_DEFAULTS = {};
    private volatile Object[] defaults;
    private boolean initializing;

    private DefaultFieldCache(Class<?> type) {
        var hierarchy = new ArrayList<Class<?>>();
        for (Class<?> owner = type; owner != Object.class; owner = owner.getSuperclass()) hierarchy.add(owner);
        var properties = new ArrayList<Property>();
        boolean nbt = ISkipDefaultedSerialize.class.isAssignableFrom(type) && !type.isAnnotationPresent(DontSkipPersisted.class);
        boolean stream = ISkipDefaultedStream.class.isAssignableFrom(type) && !type.isAnnotationPresent(DontSkipStream.class);
        int depth = 0;
        for (var owner : hierarchy.reversed()) {
            boolean save = nbt && !owner.isAnnotationPresent(DontSkipPersisted.class);
            boolean send = stream && !owner.isAnnotationPresent(DontSkipStream.class);
            for (var field : owner.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                String key = PersistedParser.persistedKey(field);
                if (key == null) continue;
                field.setAccessible(true);
                var config = field.getAnnotation(Configurable.class);
                boolean sub = config != null ? config.subConfigurable() : field.getAnnotation(Persisted.class).subPersisted();
                properties.add(new Property(properties.size(), depth, field, key,
                        sub ? null : Suppliers.memoize(() -> ManagedFieldUtils.createKey(field)),
                        save && !field.isAnnotationPresent(DontSkipPersisted.class),
                        send && !field.isAnnotationPresent(DontSkipStream.class)));
            }
            depth++;
        }
        fields = List.copyOf(properties);
    }

    Object[] defaultsFor(IDefaultInstanceCached object) {
        var values = defaults;
        return values != null ? values : initialize(object);
    }

    private synchronized Object[] initialize(IDefaultInstanceCached object) {
        if (defaults != null) return defaults;
        // 构造默认实例时可能重入；该次写全字段，避免把不完整的实例缓存下来。
        if (initializing) return NO_DEFAULTS;
        initializing = true;
        try {
            var instance = object.getDefaultInstance();
            if (instance == object || !object.getClass().isInstance(instance)) return defaults = NO_DEFAULTS;
            var values = new Object[fields.size()];
            for (var property : fields) {
                if (property.canSkipNbt || property.canSkipStream) values[property.index] = property.field.get(instance);
            }
            return defaults = values;
        } catch (IllegalAccessException ignored) {
            return defaults = NO_DEFAULTS;
        } finally {
            initializing = false;
        }
    }

    static boolean sameValue(Object value, Object initial) {
        if (value instanceof ItemStack item && initial instanceof ItemStack other) return ItemStack.matches(item, other);
        return Objects.equals(value, initial);
    }

    /**
     * 流中的子对象是完整快照。LDLib2 读 NBT 时只更新已有键，因此复用对象时要补回省略的默认值。
     * 仅在旧值不同的时候编码一份独立默认实例，保留原来的 setter 和 final 字段引用。
     */
    static void completeStreamTag(ISkipDefaultedSerialize object, CompoundTag tag, HolderLookup.Provider provider)
            throws IllegalAccessException {
        var type = object.getClass();
        if (type.isAnnotationPresent(DontSkipPersisted.class)) return;
        var cache = forType(type);
        var values = cache.defaultsFor(object);
        if (values.length == 0) return;
        var skips = SKIPS.get(type);
        CompoundTag full = null;
        for (var entry : cache.fields) {
            if (!entry.canSkipNbt || values[entry.index] == null || tag.contains(entry.key)
                    || skips.containsKey(entry.field.getName()) || sameValue(entry.field.get(object), values[entry.index])) {
                continue;
            }
            if (full == null) {
                var fresh = object.getDefaultInstance();
                if (fresh == object || !type.isInstance(fresh)) {
                    throw new IllegalStateException("无法恢复子对象的默认值 " + type.getName());
                }
                // 静态入口保留默认字段，避免再次被对象的 serializeNBT 省略。
                full = PersistedParser.serializeNBT(fresh, provider);
            }
            if (full.contains(entry.key)) tag.put(entry.key, full.get(entry.key));
        }
    }

    /** 在调用字段访问器前跳过默认值，避免先完整编码再删除标签。 */
    public static CompoundTag serializeNBT(ISkipDefaultedSerialize object, HolderLookup.Provider provider) {
        var type = object.getClass();
        if (type.isAnnotationPresent(DontSkipPersisted.class)) return PersistedParser.serializeNBT(object, provider);
        var cache = forType(type);
        var values = cache.defaultsFor(object);
        if (values.length == 0) return PersistedParser.serializeNBT(object, provider);

        object.beforeSerialize();
        var skips = SKIPS.get(type);
        var ops = provider.createSerializationContext(NbtOps.INSTANCE);
        var result = new CompoundTag();
        for (var entry : cache.fields) {
            var field = entry.field;
            try {
                var skip = skips.get(field.getName());
                if (skip != null) {
                    if (Boolean.TRUE.equals(skip.invoke(object, field.get(object)))) continue;
                } else if (entry.canSkipNbt && values[entry.index] != null && sameValue(field.get(object), values[entry.index])) {
                    continue;
                }

                Tag data;
                if (entry.managed != null) {
                    data = entry.managed.get().createUntrackedRef(object).readPersisted(ops);
                } else {
                    var child = field.get(object);
                    if (child == null) continue;
                    data = child instanceof INBTSerializable<?> nbt ? nbt.serializeNBT(provider)
                            : PersistedParser.serializeNBT(child, provider);
                    if (data instanceof CompoundTag tag && PersistedParser.isPersistedFlat(field)) {
                        for (var key : tag.getAllKeys()) result.put(key, tag.get(key));
                        continue;
                    }
                }
                if (data != null) result.put(entry.key, data);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("无法序列化字段 " + field, e);
            }
        }
        var extra = object.serializeAdditionalNBT(provider);
        if (extra != null && extra != EndTag.INSTANCE) result.put("_additional", NbtOps.INSTANCE.convertTo(ops, extra));
        object.afterSerialize();
        return result;
    }
}
