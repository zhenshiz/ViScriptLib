package com.viscript_lib.gui.components.search;

import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.networking.both.PacketRPCPacket;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** 跟踪客户端补全框请求的资源 ID 列表。 */
public final class ServerSearchRequest {
    private static final Map<ServerSearchRequest, Integer> PENDING = new WeakHashMap<>();
    private static int nextRequestId;

    private final Consumer<List<ResourceLocation>> onReply;

    ServerSearchRequest(Consumer<List<ResourceLocation>> onReply) {
        this.onReply = onReply;
    }

    boolean send(IntConsumer sendPacket) {
        cancel();
        var client = Platform.getMinecraftClient();
        var connection = client == null ? null : client.getConnection();
        if (connection == null || !NetworkRegistry.hasChannel(connection, PacketRPCPacket.ID)) return false;

        int requestId = nextRequestId++;
        PENDING.put(this, requestId);
        sendPacket.accept(requestId);
        return true;
    }

    void cancel() {
        PENDING.remove(this);
    }

    /**
     * 将服务端回复交给仍在等待该请求的补全框。
     *
     * @param requestId 服务端回复对应的请求编号
     * @param ids 以字符串保存的资源 ID 列表
     */
    public static void complete(int requestId, ListTag ids) {
        var request = PENDING.entrySet().stream()
                .filter(entry -> entry.getValue() == requestId)
                .map(Map.Entry::getKey)
                .findFirst().orElse(null);
        if (request == null) return;

        PENDING.remove(request);
        request.onReply.accept(ids.stream()
                .map(Tag::getAsString)
                .map(ResourceLocation::tryParse)
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(ResourceLocation::toString))
                .toList());
    }
}
