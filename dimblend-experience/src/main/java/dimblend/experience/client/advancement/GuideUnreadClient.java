package dimblend.experience.client.advancement;

import dimblend.experience.DimBlend;
import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.advancement.guide.AcknowledgeGuideUnreadPayload;
import dimblend.experience.mixin.client.AdvancementToastAccessor;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.AdvancementToast;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.resources.ResourceLocation;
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
 * cards, hides the HUD while a screen or F1 is active, collapses the HUD (without clearing
 * server unread) when the player actually opens the advancements screen, acknowledges each
 * hover-confirmed card to the server one at a time, and resets on logout.
 *
 * <p>未读生命周期（Blocking #6）：服务端持久未读只在玩家<b>真正悬停确认某张卡</b>时按单卡移除。
 * 打开成就界面只快照未读并收起左上 HUD，不再发送全清包——未悬停确认的卡留在服务端，登出后重连由
 * {@code onLoggedIn} 的权威同步（{@code animateReplace=false}）重新水合
 * {@link GuideAdvancementFocusState#syncFromServer}。悬停确认成功（{@link GuideAdvancementFocusState#onHover}
 * 通过静止指针守卫并真实移除该卡）时，通过本类注册的无 MC 依赖回调发
 * {@link AcknowledgeGuideUnreadPayload} 并清掉 HUD 残留。</p>
 *
 * <p>打开确认时序：{@code ScreenEvent.Opening} 在界面真正显示<b>之前</b>触发（可能被别的模组取消，
 * 或 {@code newScreen} 被换成别的界面），所以这里只登记 {@link GuideUnreadOpenGate#openRequested(Object)}
 * （绑定本次 {@code newScreen} 实例）；只有该实例的 {@link AdvancementsScreen#init()} 真的执行（由
 * {@code AdvancementsScreenFocusMixin} 的 {@code init()V} RETURN 调 {@link #onAdvancementsScreenInit()}）
 * 才快照未读、开启导览会话并收起 HUD——被取消/被替换的打开、以及已打开界面的 resize re-init 都不会丢未读。
 * {@code ScreenEvent.Init.Post} 看到实际界面不是登记实例时撤销登记。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
public final class GuideUnreadClient {
    static {
        GuideAdvancementFocusState.setAcknowledgeCallback(GuideUnreadClient::acknowledgeCard);
    }

    private GuideUnreadClient() {
    }

    /** 悬停确认某张卡后：通知服务端只持久化移除该卡，并同步移除 HUD 里可能残留的同一张。 */
    private static void acknowledgeCard(ResourceLocation cardId) {
        GuideUnreadHud.onCardAcknowledged(cardId);
        if (Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(new AcknowledgeGuideUnreadPayload(cardId));
        }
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
     * 把 HUD 里的未读指南卡（最新在前）交给聚焦会话（并入已有的待悬停确认未看卡，最新在前；
     * {@code current()} 始终是其中最新的未看卡，其余卡片保留待悬停确认高亮与页签未读标记），
     * 再收起左上 HUD。<b>不发送任何服务端清除包</b>——未读只在玩家悬停确认某张卡时按单卡移除。
     */
    public static void onAdvancementsScreenInit() {
        GuideAdvancementFocusState.beginSession(GuideUnreadHud.unreadNewestFirst());
        GuideUnreadHud.onAdvancementsOpened();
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