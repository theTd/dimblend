package dimblend.experience.mixin.client;

import dimblend.experience.client.advancement.AdvancementTabOrdering;
import java.util.Map;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.client.gui.screens.advancements.AdvancementTab;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.multiplayer.ClientAdvancements;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 打开成就界面时永远回到第 1 页并默认选中 DBL 页签。
 *
 * <p>{@code AdvancementsScreen.tabPage} 是 {@code private static}、全代码从不重置：玩家上次停在
 * 第 2 页（33 个页签时确实存在），下次打开会先渲染第 2 页；而 {@code init()} 的默认选中逻辑
 * 只看 {@code selectedTab == null}，可能选中一个不在当前页的页签，窗口内容与页签栏错位。
 * 这里在 {@code init()} HEAD 把页码归零，TAIL 再确认 DBL 已选中（{@code tellServer = false}：
 * {@code init()} 自己已经发过 openedTab 包，不再重复）。页签顺序本身由
 * {@link AdvancementTreeOrderMixin} 保证 DBL 在 index 0。</p>
 */
@Mixin(AdvancementsScreen.class)
public abstract class AdvancementsScreenDefaultTabMixin {

    @Shadow
    @Final
    private ClientAdvancements advancements;

    @Shadow
    private Map<AdvancementHolder, AdvancementTab> tabs;

    @Shadow
    private static int tabPage;

    @Inject(method = "init()V", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$resetTabPage(CallbackInfo ci) {
        tabPage = 0;
    }

    @Inject(method = "init()V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$selectDefaultTab(CallbackInfo ci) {
        tabPage = 0;
        for (AdvancementHolder holder : tabs.keySet()) {
            if (AdvancementTabOrdering.DEFAULT_TAB.equals(holder.id())) {
                // 只同步客户端选中态；服务端「已看」状态已由 init() 里的 setSelectedTab(..., true) 发过。
                advancements.setSelectedTab(holder, false);
                return;
            }
        }
        // 回退：指南根缺失时仍默认打开旧 DBL 页签。
        for (AdvancementHolder holder : tabs.keySet()) {
            if (AdvancementTabOrdering.DBL_TAB.equals(holder.id())) {
                advancements.setSelectedTab(holder, false);
                return;
            }
        }
    }
}
