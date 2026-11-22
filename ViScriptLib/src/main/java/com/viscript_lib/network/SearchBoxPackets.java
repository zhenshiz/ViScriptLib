package com.viscript_lib.network;

import com.lowdragmc.lowdraglib2.networking.both.PacketRPCPacket;
import com.lowdragmc.lowdraglib2.networking.rpc.RPCPacket;
import com.lowdragmc.lowdraglib2.networking.rpc.RPCPacketDistributor;
import com.lowdragmc.lowdraglib2.syncdata.rpc.RPCSender;
import com.viscript_lib.ViScriptLib;
import com.viscript_lib.gui.components.search.JsonFileSearchBox;
import com.viscript_lib.gui.components.search.ServerSearchRequest;
import com.viscript_lib.gui.components.search.StructureSearchData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** 回传数据包 JSON 文件列表，并同步服务端加载的结构和结构标签。 */
@EventBusSubscriber(modid = ViScriptLib.MOD_ID)
public final class SearchBoxPackets {
    public static final String REQUEST_DATA_PACK_FILES = ViScriptLib.MOD_ID + ":request_data_pack_files";
    private static final String REPLY_DATA_PACK_FILES = ViScriptLib.MOD_ID + ":reply_data_pack_files";
    private static final String SYNC_STRUCTURES = ViScriptLib.MOD_ID + ":sync_search_structures";

    private SearchBoxPackets() {
    }

    @RPCPacket(REQUEST_DATA_PACK_FILES)
    private static void requestDataPackFiles(RPCSender sender, int requestId, String pathPrefix) {
        var player = sender.asPlayer();
        if (player == null) return;

        var ids = new ListTag();
        try {
            JsonFileSearchBox.searchJsonFiles(player.server.getResourceManager(), pathPrefix, "",
                    id -> ids.add(StringTag.valueOf(id.toString())));
        } catch (IllegalArgumentException ignored) {
            // 无效目录返回空列表。
        }
        RPCPacketDistributor.rpcToPlayer(player, REPLY_DATA_PACK_FILES, requestId, ids);
    }

    @RPCPacket(REPLY_DATA_PACK_FILES)
    private static void replyDataPackFiles(RPCSender sender, int requestId, Tag ids) {
        if (sender.isServer() && ids instanceof ListTag list) ServerSearchRequest.complete(requestId, list);
    }

    /**
     * 向正在登录或重载数据包的客户端发送当前结构补全数据。
     *
     * @param event 确定服务端和同步玩家的数据包同步事件
     */
    @SubscribeEvent
    public static void syncStructures(OnDatapackSyncEvent event) {
        var players = event.getRelevantPlayers()
                .filter(player -> NetworkRegistry.hasChannel(player.connection, PacketRPCPacket.ID)).toList();
        if (players.isEmpty()) return;

        var types = new CompoundTag();
        var tags = new ListTag();
        var registries = event.getPlayerList().getServer().registryAccess();
        registries.registry(Registries.STRUCTURE).ifPresent(registry -> {
            registry.holders().forEach(holder -> {
                var type = BuiltInRegistries.STRUCTURE_TYPE.getKey(holder.value().type());
                types.putString(holder.key().location().toString(), type == null ? "" : type.toString());
            });
            registry.getTagNames().forEach(tag -> tags.add(StringTag.valueOf(tag.location().toString())));
        });
        players.forEach(player -> RPCPacketDistributor.rpcToPlayer(player, SYNC_STRUCTURES, types, tags));
    }

    @RPCPacket(SYNC_STRUCTURES)
    private static void receiveStructures(RPCSender sender, CompoundTag structureTypes, Tag tags) {
        if (sender.isServer() && tags instanceof ListTag list) StructureSearchData.update(structureTypes, list);
    }
}
