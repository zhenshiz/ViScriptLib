package com.viscript_lib.gui.components.search;

import com.lowdragmc.lowdraglib2.gui.ui.elements.SearchComponent;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.networking.rpc.RPCPacketDistributor;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import com.viscript_lib.network.AdvancementSearchPackets;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

@OnlyIn(Dist.CLIENT)
public final class AdvancementSearchBox extends SearchComponent<ResourceLocation> {
    private final ServerSearchRequest request = new ServerSearchRequest(this::updateAdvancementIds);
    private volatile List<ResourceLocation> advancementIds = List.of();
    private String searchWord = "";

    public AdvancementSearchBox(@Nullable ResourceLocation defaultValue) {
        setSearchUI(new ISearchUI<>() {
            @Override
            public String resultText(ResourceLocation value) {
                return value.toString();
            }

            @Override
            public void onResultSelected(@Nullable ResourceLocation value) {
            }

            @Override
            public void search(String word, IResultHandler<ResourceLocation> handler) {
                String query = word.toLowerCase(Locale.ROOT);
                for (ResourceLocation id : advancementIds) {
                    if (Thread.currentThread().isInterrupted()) return;
                    if (id.toString().contains(query)) handler.acceptResult(id);
                }
            }
        });
        setCandidateUIProvider(UIElementProvider.text(id -> Component.literal(id.toString())));
        setValue(defaultValue, false);
    }

    @Override
    public void show() {
        if (isOpen()) return;
        super.show();
        if (isOpen()) request.send(id -> RPCPacketDistributor.rpcToServer(AdvancementSearchPackets.REQUEST, id));
    }

    @Override
    public void hide() {
        request.cancel();
        advancementIds = List.of();
        super.hide();
    }

    @Override
    protected void onSearchWordChanged(String word) {
        searchWord = word;
        super.onSearchWordChanged(word);
    }

    private void updateAdvancementIds(List<ResourceLocation> ids) {
        if (!isOpen()) return;
        advancementIds = ids;
        onSearchWordChanged(searchWord);
    }
}
