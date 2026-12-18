package dimblend.experience.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.client.advancement.AdvancementPageLayout;
import dimblend.experience.client.advancement.AdvancementTabOrdering;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.advancements.AdvancementTab;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.multiplayer.ClientAdvancements;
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
 *
 * <p>布局的唯一来源是活体 {@code advancements.getTree().roots()}：
 * <ul>
 *   <li>{@code init()} HEAD 在 {@code advancements.setListener(this)} 回放根节点之前全量重建，
 *       保证每次打开界面都用当前世界的全部可见根，而不是某一次同步包里的子集；</li>
 *   <li>界面打开期间若增量同步包带来新根（{@code reset=false} 的 {@code added} 只有新根/子节点），
 *       旧布局不含该根，此时在 {@code onAddAdvancementRoot} 里用活体根重建并同步 {@code maxPages}；</li>
 *   <li>{@code onAdvancementsCleared}（整包 reset 的 {@code tree.clear()}）清空旧布局，
 *       避免重同步时误命中旧世界的槽位。</li>
 * </ul>
 * </p>
 */
@Mixin(AdvancementsScreen.class)
public abstract class AdvancementsScreenGuidePaginationMixin extends Screen {

    protected AdvancementsScreenGuidePaginationMixin(Component title) {
        super(title);
    }

    @Shadow
    @Final
    private Map<AdvancementHolder, AdvancementTab> tabs;

    @Shadow
    @Final
    private ClientAdvancements advancements;

    @Shadow
    private static int tabPage;

    @Shadow
    private static int maxPages;

    @Inject(method = "init()V", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$prepareLayoutFromLiveTree(CallbackInfo ci) {
        // 必须在 advancements.setListener(this) 回放根节点前完成：onAddAdvancementRoot ->
        // AdvancementTab.create 依赖 prepared 计算合成下标。
        AdvancementTabOrdering.prepareFromTreeRoots(this.advancements.getTree().roots());
    }

    @Inject(method = "onAdvancementsCleared()V", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$clearPreparedOnReset(CallbackInfo ci) {
        AdvancementPageLayout.clearPrepared();
    }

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
        if (root.advancement().display().isEmpty()) {
            // 无 display 的根不会创建页签，原样交给 create 返回 null。
            return original.call(minecraft, screen, index, root);
        }
        ResourceLocation rootId = root.holder().id();
        if (AdvancementPageLayout.preparedSlot(rootId) == null) {
            // 界面已打开时收到带新根的增量同步：旧 prepared 不含该根，用活体树的全部可见根重建，
            // 并同步 maxPages，让翻页按钮能到达新根所在的逻辑页。
            List<ResourceLocation> liveIds =
                    AdvancementTabOrdering.prepareFromTreeRoots(this.advancements.getTree().roots());
            if (!liveIds.contains(rootId)) {
                List<ResourceLocation> withRoot = new ArrayList<>(liveIds);
                withRoot.add(rootId);
                AdvancementPageLayout.prepare(withRoot);
                liveIds = withRoot;
            }
            maxPages = Math.max(maxPages, AdvancementPageLayout.maxPageFor(liveIds));
        }
        int synthetic = AdvancementPageLayout.syntheticIndex(rootId, index);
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