package dimblend.experience.mixin.compat.starlight.alloyfurnace;

import cn.leolezury.eternalstarlight.common.client.gui.screen.AlloyFurnaceScreen;
import cn.leolezury.eternalstarlight.common.item.menu.AlloyFurnaceMenu;
import dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoRules;
import dimblend.experience.compat.starlight.alloyfurnace.client.AlloyFurnaceAutoButton;
import dimblend.experience.compat.starlight.alloyfurnace.client.AlloyFurnaceAutoClient;
import dimblend.experience.compat.starlight.alloyfurnace.client.AlloyFurnaceAutoClientVisuals;
import dimblend.experience.compat.starlight.alloyfurnace.client.AlloyFurnaceAutoOverlay;
import dimblend.experience.compat.starlight.alloyfurnace.client.AlloyFurnaceAutoScreenAccess;
import javax.annotation.Nullable;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 合金炉界面的客户端侧改造（仅 {@code "client"} mixin 列表）：
 * <ul>
 *   <li>{@code AlloyFurnaceScreen} 未覆写 {@code getTitle()} / {@code renderLabels}，这里安全地覆写它们：
 *       自动模式下标题改用 {@link AlloyFurnaceAutoRules#TITLE_KEY}，否则沿用 {@code super.getTitle()}。
 *       （{@code title} 字段声明在祖父类 {@code Screen} 上，不能 {@code @Shadow}——Sponge Mixin 只解析目标类自身成员。）</li>
 *   <li>每帧 {@code render} HEAD 按同步到的自动模式刷新按钮可见性；</li>
 *   <li>在 ES 调 {@code renderTooltip} 之前，对「悬停的空网格槽 + 已设幽灵过滤 + 空手」补一条过滤提示。</li>
 * </ul>
 * 幽灵过滤的绘制、按钮、拖拽涂抹在 {@link AlloyFurnaceAutoOverlay} 里。
 */
@Mixin(value = AlloyFurnaceScreen.class, remap = false)
public abstract class AlloyFurnaceScreenMixin extends AbstractContainerScreen<AlloyFurnaceMenu>
        implements AlloyFurnaceAutoScreenAccess {

    @Unique
    @Nullable
    private AlloyFurnaceAutoButton dimblend$autoButton;

    protected AlloyFurnaceScreenMixin(AlloyFurnaceMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Override
    public Component getTitle() {
        if (AlloyFurnaceAutoClient.autoMode(this.menu.containerId)) {
            return Component.translatable(AlloyFurnaceAutoRules.TITLE_KEY);
        }
        return super.getTitle();
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        guiGraphics.drawString(this.font, this.getTitle(), this.titleLabelX, this.titleLabelY, 0x404040, false);
        guiGraphics.drawString(this.font, this.playerInventoryTitle, this.inventoryLabelX, this.inventoryLabelY,
                0x404040, false);
    }

    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V", at = @At("HEAD"), remap = false,
            require = 1, allow = 1)
    private void dimblend$refreshAutoUi(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick,
            CallbackInfo ci) {
        boolean auto = AlloyFurnaceAutoClient.autoMode(this.menu.containerId);
        AlloyFurnaceAutoButton button = this.dimblend$autoButton;
        if (button != null) {
            button.visible = !auto;
            button.active = !auto;
        }
    }

    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
            at = @At(value = "INVOKE", target = "Lcn/leolezury/eternalstarlight/common/client/gui/screen/AlloyFurnaceScreen;renderTooltip(Lnet/minecraft/client/gui/GuiGraphics;II)V", shift = At.Shift.BEFORE),
            remap = false, require = 1, allow = 1)
    private void dimblend$renderGhostTooltip(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick,
            CallbackInfo ci) {
        int containerId = this.menu.containerId;
        if (!AlloyFurnaceAutoClient.autoMode(containerId)) {
            return;
        }
        if (!this.menu.getCarried().isEmpty()) {
            return;
        }
        int grid = AlloyFurnaceAutoOverlay.gridSlotAt(this, mouseX, mouseY);
        if (grid < 0 || !this.menu.getSlot(grid).getItem().isEmpty()) {
            return;
        }
        ItemStack filter = AlloyFurnaceAutoClient.filter(containerId, grid);
        if (filter.isEmpty()) {
            return;
        }
        guiGraphics.renderTooltip(this.font,
                Component.translatable(AlloyFurnaceAutoRules.GUI_GHOST_TOOLTIP_KEY, filter.getHoverName()),
                mouseX, mouseY);
    }

    /**
     * 自动模式停机冷却期间，把左下角燃料指示按暂停前的百分比改画成冰蓝 sprite：
     * 在 ES {@code renderBg} 末尾（原版橙色 1px 残影之后）同位置叠画，退出停机的下一帧自动恢复原版橙色。
     */
    @Inject(method = "renderBg(Lnet/minecraft/client/gui/GuiGraphics;FII)V", at = @At("TAIL"), remap = false,
            require = 1, allow = 1)
    private void dimblend$renderCoolingBlueFuel(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY,
            CallbackInfo ci) {
        float progress = AlloyFurnaceAutoClient.coolingBlueFuelProgress(this.menu.containerId);
        if (progress <= 0.0F) {
            return;
        }
        int litProgress = Mth.ceil(progress * 13.0F) + 1;
        guiGraphics.blitSprite(AlloyFurnaceAutoClientVisuals.BLUE_LIT_PROGRESS_SPRITE, 14, 14, 0, 14 - litProgress,
                this.leftPos + 10, this.topPos + 50 - litProgress, 14, litProgress);
    }

    @Override
    @Nullable
    public AlloyFurnaceAutoButton dimblend$getAutoButton() {
        return this.dimblend$autoButton;
    }

    @Override
    public void dimblend$setAutoButton(@Nullable AlloyFurnaceAutoButton button) {
        this.dimblend$autoButton = button;
    }
}