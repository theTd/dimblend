package dimblend.experience.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.client.advancement.AdvancementPageLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.advancements.AdvancementTab;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 用 {@link AdvancementPageLayout} 的合成下标替换 NeoForge 的 naive tabs.size()/26 分页：
 * 真实页签按逻辑页分配 {@code index/page}，并同步修正 {@code maxPages} 与翻页按钮。
 */
@Mixin(AdvancementsScreen.class)
public abstract class AdvancementsScreenGuidePaginationMixin {

    @Shadow
    @Final
    private Map<AdvancementHolder, AdvancementTab> tabs;

    @Shadow
    private static int tabPage;

    @Shadow
    private static int maxPages;

    @Shadow
    public int width;

    @Shadow
    public int height;

    @Shadow
    protected abstract <T extends GuiEventListener & Renderable & NarratableEntry> T addRenderableWidget(T widget);

    @WrapOperation(
            method = "onAddAdvancementRoot(Lnet/minecraft/advancements/AdvancementNode;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/screens/advancements/AdvancementTab;"
                            + "create(Lnet/minecraft/client/Minecraft;"
                            + "Lnet/minecraft/client/gui/screens/advancements/AdvancementsScreen;I"
                            + "Lnet/minecraft/advancements/AdvancementNode;)"
                            + "Lnet/minecraft/client/gui/screens/advancements/AdvancementTab;"),
            require = 1,
            allow = 1
    )
    private AdvancementTab dimblend$createWithLogicalPage(Minecraft minecraft, AdvancementsScreen screen,
                                                          int index, AdvancementNode root,
                                                          Operation<AdvancementTab> original) {
        int synthetic = AdvancementPageLayout.syntheticIndex(root.holder().id(), index);
        return original.call(minecraft, screen, synthetic, root);
    }

    @Inject(method = "init()V", at = @At("RETURN"), require = 1, allow = 1)
    private void dimblend$applyLogicalPagination(CallbackInfo ci) {
        List<ResourceLocation> ids = new ArrayList<>(this.tabs.size());
        for (AdvancementHolder holder : this.tabs.keySet()) {
            ids.add(holder.id());
        }
        int logicalMax = AdvancementPageLayout.maxPageFor(ids);
        maxPages = logicalMax;
        if (tabPage > maxPages || tabPage < 0) {
            tabPage = 0;
        }
        if (logicalMax > 0 && this.tabs.size() <= AdvancementPageLayout.PAGE_SIZE) {
            // 极端场景：真实页签 <= 26 个但逻辑仍有多个页（指南页 + 原页签 + 指定末页）。
            // 原版此时不创建翻页按钮，这里补上，保证所有逻辑页都可达。
            int guiLeft = (this.width - 252) / 2;
            int guiTop = (this.height - 140) / 2;
            this.addRenderableWidget(Button.builder(Component.literal("<"),
                            b -> dimblend$setTabPage(Math.max(tabPage - 1, 0)))
                    .pos(guiLeft, guiTop - 50).size(20, 20).build());
            this.addRenderableWidget(Button.builder(Component.literal(">"),
                            b -> dimblend$setTabPage(Math.min(tabPage + 1, maxPages)))
                    .pos(guiLeft + 252 - 20, guiTop - 50).size(20, 20).build());
        }
    }

    @Unique
    private void dimblend$setTabPage(int page) {
        tabPage = page;
    }
}
