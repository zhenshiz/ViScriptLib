package com.viscript_lib.gui.components.search;

import com.lowdragmc.lowdraglib2.networking.rpc.RPCPacketDistributor;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import com.viscript_lib.network.SearchBoxPackets;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * 数据包 JSON 文件自动补全框，值类型为去掉 {@code .json} 后缀的 {@code ResourceLocation}。
 *
 * <p>使用本地服务端资源或向已连接的服务端请求文件 ID。
 *
 * <p>例如路径前缀 {@code chatbox/dialogues} 会匹配
 * {@code data/test/chatbox/dialogues/example.json}，选中值为
 * {@code test:chatbox/dialogues/example}。
 */
public class DataPackFileSearchBox extends JsonFileSearchBox {
    private final ServerSearchRequest request = new ServerSearchRequest(this::updateFileIds);
    private volatile @Nullable List<ResourceLocation> serverFiles;
    private @Nullable String requestedPath;
    private String searchWord = "";
    private boolean requestFromServer;

    public DataPackFileSearchBox(String pathPrefix) {
        this(pathPrefix, null);
    }

    public DataPackFileSearchBox(String pathPrefix, @Nullable ResourceLocation defaultValue) {
        super(pathPrefix, defaultValue, DataPackFileSearchBox::getServerResourceManager);
    }

    /**
     * 在有连接的客户端打开此补全框时，向当前服务端请求目录中的文件 ID。
     *
     * @return 启用服务端查询后的此补全框
     */
    public DataPackFileSearchBox searchOnServer() {
        requestFromServer = true;
        if (isOpen()) onSearchWordChanged(searchWord);
        return this;
    }

    @Override
    public boolean isSearchOnServer() {
        return requestFromServer || super.isSearchOnServer();
    }

    @Override
    protected void onSearchWordChanged(String word) {
        searchWord = word;
        if (isOpen() && !super.isSearchOnServer() && (requestFromServer || getServerResourceManager() == null)) {
            var path = getPathPrefix();
            if (!path.equals(requestedPath)) {
                requestedPath = path;
                serverFiles = List.of();
                if (!request.send(id -> RPCPacketDistributor.rpcToServer(SearchBoxPackets.REQUEST_DATA_PACK_FILES, id, path))) {
                    serverFiles = null;
                }
            }
        }
        super.onSearchWordChanged(word);
    }

    @Override
    public void hide() {
        request.cancel();
        requestedPath = null;
        serverFiles = null;
        super.hide();
    }

    @Override
    protected void search(String word, IResultHandler<ResourceLocation> searchHandler) {
        var files = serverFiles;
        if (files == null) {
            super.search(word, searchHandler);
            return;
        }

        var query = word.toLowerCase(Locale.ROOT);
        for (var id : files) {
            if (Thread.currentThread().isInterrupted()) return;
            if (id.toString().contains(query)) searchHandler.acceptResult(id);
        }
    }

    private void updateFileIds(List<ResourceLocation> ids) {
        if (!isOpen()) return;
        serverFiles = ids;
        onSearchWordChanged(searchWord);
    }

    public static void searchDataPackJsonFiles(String pathPrefix, String word, IResultHandler<ResourceLocation> searchHandler) {
        searchJsonFiles(getServerResourceManager(), pathPrefix, word, searchHandler);
    }

    @Nullable
    static ResourceManager getServerResourceManager() {
        var server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.getResourceManager();
    }
}
