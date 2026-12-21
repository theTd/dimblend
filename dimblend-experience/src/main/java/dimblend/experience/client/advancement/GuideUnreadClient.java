package dimblend.experience.client.advancement;

import dimblend.experience.DimBlend;
import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.advancement.guide.ClearGuideUnreadPayload;
import dimblend.experience.mixin.client.AdvancementToastAccessor;
import net.minecraft.Util;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.AdvancementToast;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ToastAddEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Client glue for the page-1 guide HUD: suppresses the vanilla top-right toast for the guide
 * cards, hides the HUD while a screen or F1 is active, clears unread when the player
 * actually opens the advancements screen, and resets on logout.
 *
 * <p>未读清空的时序：{@code ScreenEvent.Opening} 在界面真正显示<b>之前</b>触发（可能被别的模组取消，
 * 或 {@code newScreen} 被换成别的界面），所以这里只登记 {@link GuideUnreadOpenGate#openRequested(Object)}
 * （绑定本次 {@code newScreen} 实例）；只有该实例的 {@link AdvancementsScreen#init()} 真的执行（由
 * {@code AdvancementsScreenFocusMixin} 的 {@code init()V} RETURN 调 {@link #onAdvancementsScreenInit()}）
 * 才快照未读、开启导览会话并清空——被取消/被替换的打开、以及已打开界面的 resize re-init 都不会丢未读。
 * {@code ScreenEvent.Init.Post} 看到实际界面不是登记实例时撤销登记。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
public final class GuideUnreadClient {
    private GuideUnreadClient() {
    }

    @SubscribeEvent
    public static void onToastAdd(ToastAddEvent event) {
        if (event.getToast() instanceof AdvancementToast toast) {
            AdvancementHolder holder = ((AdvancementToastAccessor) toast).dimblend$getAdvancement();
            if (GuideAdvancements.isGuideCard(holder)) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (event.isCanceled() || !(event.getNewScreen() instanceof AdvancementsScreen)) {
            // 打开被取消，或本来就是别的界面：本次不可能打开成就界面，撤销任何待确认登记。
            GuideUnreadOpenGate.openAbandoned();
            return;
        }
        // 只登记（并绑定本次 newScreen 实例），不快照/不清空：等该实例的 AdvancementsScreen.init() 真的跑起来再结算。
        GuideUnreadOpenGate.openRequested(event.getNewScreen());
    }

    @SubscribeEvent
    public static void onScreenInitPost(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof AdvancementsScreen)) {
            // Opening 之后实际显示出来的是别的界面（newScreen 被其它监听器替换了）：本次打开作废。
            GuideUnreadOpenGate.openAbandoned();
        } else {
            // newScreen 被换成了另一个成就界面实例：不是登记的待确认实例，撤销陈旧登记。
            GuideUnreadOpenGate.abandonIfNot(event.getScreen());
        }
    }

    /**
     * {@code AdvancementsScreen.init()} 真正执行后（打开已确认，且是本次打开的第一次 init）才结算：
     * 先快照未读（{@code onAdvancementsOpened} 会清空 STATE 并通知服务端清未读），把本次要导览的卡片
     * （最新在前）连同起始时刻交给自动巡览会话（每 2.5 秒推进一张、播完后悬停确认高亮），再清空未读并通知服务端。
     */
    public static void onAdvancementsScreenInit() {
        GuideAdvancementFocusState.beginSession(GuideUnreadHud.unreadNewestFirst(), Util.getMillis());
        GuideUnreadHud.onAdvancementsOpened();
        if (Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(new ClearGuideUnreadPayload());
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        boolean hidden = minecraft.player == null || minecraft.level == null
                || minecraft.screen != null || minecraft.options.hideGui;
        GuideUnreadHud.setObscured(hidden);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        GuideUnreadOpenGate.reset();
        GuideAdvancementFocusState.onLogout();
        GuideUnreadHud.reset();
    }
}