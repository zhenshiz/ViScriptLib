package com.viscript_lib.gui.components.search;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 保存当前服务端发来的结构 ID、结构类型 ID 和结构标签。 */
@OnlyIn(Dist.CLIENT)
public final class StructureSearchData {
    private static volatile @Nullable Snapshot current;

    private StructureSearchData() {
    }

    static @Nullable Snapshot get() {
        var snapshot = current;
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && snapshot != null && snapshot.connection().get() == connection ? snapshot : null;
    }

    /**
     * 更新当前连接的结构补全数据。
     *
     * @param structureTypes 以结构 ID 为键、结构类型 ID 为值的映射
     * @param tags 以字符串保存的结构标签 ID 列表
     */
    public static void update(CompoundTag structureTypes, ListTag tags) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null) return;

        var types = new HashMap<ResourceKey<Structure>, ResourceLocation>();
        for (String key : structureTypes.getAllKeys()) {
            var id = ResourceLocation.tryParse(key);
            if (id != null) {
                var typeId = structureTypes.getString(key);
                types.put(ResourceKey.create(Registries.STRUCTURE, id),
                        typeId.isEmpty() ? null : ResourceLocation.tryParse(typeId));
            }
        }
        var tagKeys = new ArrayList<TagKey<Structure>>();
        for (int i = 0; i < tags.size(); i++) {
            var id = ResourceLocation.tryParse(tags.getString(i));
            if (id != null) tagKeys.add(TagKey.create(Registries.STRUCTURE, id));
        }
        current = new Snapshot(new WeakReference<>(connection), Collections.unmodifiableMap(types), List.copyOf(tagKeys));
    }

    record Snapshot(WeakReference<ClientPacketListener> connection,
                    Map<ResourceKey<Structure>, ResourceLocation> types,
                    List<TagKey<Structure>> tags) {
    }
}
