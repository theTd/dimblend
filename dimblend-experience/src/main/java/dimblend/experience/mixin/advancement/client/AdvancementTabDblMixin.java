package dimblend.experience.mixin.advancement.client;

import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.advancement.DblClientScatter;
import dimblend.experience.advancement.DblScatterLayout;
import dimblend.experience.advancement.GuideAdvancements;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.advancements.AdvancementTab;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * DBL tab 的客户端呈现三件套：
 *
 * <ol>
 *   <li>{@code create} / {@code addAdvancement} HEAD：先放根节点，每个子节点在自己的 widget
 *       创建前落位。每次打开界面换一个随机 seed，之后同步到的子节点也使用同一份格子表。</li>
 *   <li>{@code drawContents} HEAD：把默认滚动换算成以 (0,0) 为中心的 117/56 偏移——本树坐标
 *       有负数，原版「只往右下长」的居中公式不成立。</li>
 *   <li>{@code scroll} HEAD：滚动钳制改用 {@link DblScatterLayout} 的**固定外接框**
 *       （整条环带瓦片的并集，以格子原点与 234×113 视口中心为基准），不再按当前可见
 *       成就动态变化的 {@code minX/maxX/minY/maxY} 钳制——是否解锁都能稳定拖到外圈
 *       任意方向，也不会因新子项点亮导致外接框变化而回弹。</li>
 * </ol>
 */
@Mixin(AdvancementTab.class)
public abstract class AdvancementTabDblMixin {

    @Shadow
    @Final
    private AdvancementNode rootNode;

    @Shadow
    private double scrollX;

    @Shadow
    private double scrollY;

    @Shadow
    private boolean centered;

    @Unique
    private Map<ResourceLocation, DblScatterLayout.GridPos> dimblend$layout;

    @Inject(
            method = "create(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/gui/screens/advancements/AdvancementsScreen;"
                    + "ILnet/minecraft/advancements/AdvancementNode;)"
                    + "Lnet/minecraft/client/gui/screens/advancements/AdvancementTab;",
            at = @At("HEAD"),
            require = 1,
            allow = 1
    )
    private static void dimblend$scatterOnCreate(Minecraft minecraft, AdvancementsScreen screen, int index,
                                                 AdvancementNode root, CallbackInfoReturnable<AdvancementTab> cir) {
        if (DblAdvancements.isRoot(root)) {
            DblClientScatter.centerRoot(root);
        } else if (GuideAdvancements.isGuideRoot(root)) {
            GuideAdvancements.centerRoot(root);
        }
    }

    @Inject(method = "addAdvancement", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$positionChild(AdvancementNode node, CallbackInfo ci) {
        if (GuideAdvancements.isGuideRoot(this.rootNode)) {
            GuideAdvancements.placeNode(node);
            return;
        }
        if (!DblAdvancements.isRoot(this.rootNode)) {
            return;
        }
        if (this.dimblend$layout == null) {
            this.dimblend$layout = DblScatterLayout.computeLayout(
                    DblAdvancements.ALL_CHILDREN, ThreadLocalRandom.current().nextLong());
        }
        DblClientScatter.placeChild(node, this.dimblend$layout);
    }

    @Inject(
            method = "drawContents(Lnet/minecraft/client/gui/GuiGraphics;II)V",
            at = @At("HEAD"),
            require = 1,
            allow = 1
    )
    private void dimblend$centerDblTab(GuiGraphics graphics, int x, int y, CallbackInfo ci) {
        if (DblAdvancements.isRoot(this.rootNode) && !this.centered) {
            // (0, 0) 是同心散点环的圆心：把 234x113 视口中心对齐到原点，首次打开就能看到整棵环带
            // （原版公式假设成就树只向右下生长，负数坐标会把它丢出视口）。
            this.scrollX = DblScatterLayout.CENTER_SCROLL_X;
            this.scrollY = DblScatterLayout.CENTER_SCROLL_Y;
            this.centered = true;
        }
    }

    @Inject(
            method = "scroll(DD)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private void dimblend$scrollAroundOrigin(double dragX, double dragY, CallbackInfo ci) {
        if (!DblAdvancements.isRoot(this.rootNode)) {
            return;
        }
        // 固定外接框 = 整条环带全部候选格瓦片的并集（不随已解锁子项变化），
        // 因此无论解锁了几个子项，拖动范围都是同一组常数、不会回弹。
        this.scrollX = Mth.clamp(this.scrollX + dragX,
                DblScatterLayout.minScrollX(), DblScatterLayout.maxScrollX());
        this.scrollY = Mth.clamp(this.scrollY + dragY,
                DblScatterLayout.minScrollY(), DblScatterLayout.maxScrollY());
        ci.cancel();
    }
}
