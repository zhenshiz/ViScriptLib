package com.viscript_lib.network;

import com.lowdragmc.lowdraglib2.networking.rpc.RPCPacket;
import com.lowdragmc.lowdraglib2.networking.rpc.RPCPacketDistributor;
import com.lowdragmc.lowdraglib2.syncdata.rpc.RPCSender;
import com.viscript_lib.ViScriptLib;
import com.viscript_lib.gui.components.search.ServerSearchRequest;
import net.minecraft.commands.Commands;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

public final class AdvancementSearchPackets {
    public static final String REQUEST = ViScriptLib.MOD_ID + ":request_advancement_ids";
    private static final String REPLY = ViScriptLib.MOD_ID + ":reply_advancement_ids";

    private AdvancementSearchPackets() {
    }

    @RPCPacket(REQUEST)
    private static void requestAdvancementIds(RPCSender sender, int requestId) {
        var player = sender.asPlayer();
        if (player == null) return;

        // 使用与 /advancement 相同的服务端进度集合和权限。
        var ids = new ListTag();
        if (player.hasPermissions(Commands.LEVEL_GAMEMASTERS)) {
            for (var advancement : player.server.getAdvancements().getAllAdvancements()) {
                ids.add(StringTag.valueOf(advancement.getId().toString()));
            }
        }
        RPCPacketDistributor.rpcToPlayer(player, REPLY, requestId, ids);
    }

    @RPCPacket(REPLY)
    private static void replyAdvancementIds(RPCSender sender, int requestId, Tag ids) {
        if (sender.isServer() && ids instanceof ListTag idList) {
            ServerSearchRequest.complete(requestId, idList);
        }
    }
}
