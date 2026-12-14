package dimblend.experience.mixin.compat.create.stockkeeperrequest;

import com.mojang.blaze3d.platform.Window;
import com.simibubi.create.content.logistics.AddressEditBox;
import com.simibubi.create.content.logistics.BigItemStack;
import com.simibubi.create.content.logistics.packager.InventorySummary;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderRequestPacket;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderWithCrafts;
import com.simibubi.create.content.logistics.stockTicker.StockKeeperRequestMenu;
import com.simibubi.create.content.logistics.stockTicker.StockKeeperRequestScreen;
import com.simibubi.create.content.logistics.stockTicker.StockTickerBlockEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlockEntity;
import dimblend.experience.compat.create.stockkeeperrequest.StockKeeperAddressHold;
import dimblend.experience.compat.create.stockkeeperrequest.StockKeeperDraftRules;
import dimblend.experience.compat.create.stockkeeperrequest.StockKeeperOrderDraft;
import dimblend.experience.compat.create.stockkeeperrequest.StockKeeperRevalidateAware;
import dimblend.experience.compat.create.stockkeeperrequest.client.StockKeeperDraftBanner;
import dimblend.experience.compat.create.stockkeeperrequest.client.StockKeeperDraftClient;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 仓库管理员订货界面（{@code StockKeeperRequestScreen}）的两块客户端行为：
 *
 * <ol>
 *   <li><b>订货草稿缓存</b>：打开面板按 {@code pos + menu.containerId} 向服务端查询同一管理员的订货缓存；
 *       命中后恢复底部 {@code itemsToOrder} 并在管理员图标上方显示「已加载缓存」横幅；经
 *       {@link StockKeeperRevalidateAware#dimblend$onOrdersRevalidated()} 在系统库存重校验（含宽松组件回写与
 *       数量夹取）后同步刷新基线，避免误撤横幅；玩家手动编辑或点击发送后撤掉并同步/清空服务端缓存。</li>
 *   <li><b>送达地址栏长按 3 秒编辑</b>：锁定态将 {@code addressBox.active = false} +
 *       {@code setEditable(false)} + 灰字 {@code 0xFF9A9A9A}（同时阻断 Tab 键盘聚焦与左/右键交互）；
 *       左键连续按住满 60 tick（3 秒）解锁进入编辑态，每 tick 同时校验 GLFW 窗口激活态、物理左键按下态与
 *       指针坐标（免疫 Deployer 等三方鼠标 mixin 吞掉释放/拖动事件）；按住期间在管理员图标上方显示「长按编辑」；
 *       回车、Shift+回车、点击别处失焦、窗口缩放或关屏时统一提交地址并重新锁死变灰。</li>
 * </ol>
 */
@Mixin(StockKeeperRequestScreen.class)
public abstract class StockKeeperRequestScreenDraftAndAddressMixin
        extends AbstractContainerScreen<StockKeeperRequestMenu>
        implements StockKeeperRevalidateAware {

    @Shadow private StockTickerBlockEntity blockEntity;
    @Shadow private WeakReference<LivingEntity> stockKeeper;
    @Shadow private WeakReference<BlazeBurnerBlockEntity> blaze;
    @Shadow private int windowHeight;
    @Shadow private List<BigItemStack> itemsToOrder;
    @Shadow private AddressEditBox addressBox;

    // ---- 草稿 ----
    @Unique private StockKeeperOrderDraft dimblend$draftKey;
    @Unique private StockKeeperOrderDraft dimblend$baseline;
    @Unique private StockKeeperOrderDraft dimblend$lastSaved = StockKeeperOrderDraft.EMPTY;
    @Unique private boolean dimblend$loadedFromCache;
    @Unique private boolean dimblend$bannerDismissed;
    @Unique private boolean dimblend$draftAdopted;
    @Unique private boolean dimblend$saveEnabled;
    @Unique private boolean dimblend$restoring;
    @Unique private boolean dimblend$initialized;
    @Unique private boolean dimblend$revalidatingAfterPlayerEdit;
    @Unique private int dimblend$ticks;
    @Unique private int dimblend$saveCooldown;

    // ---- 地址框 ----
    @Unique private final StockKeeperAddressHold dimblend$addressHold = new StockKeeperAddressHold();
    @Unique private String dimblend$addressCommitted;
    @Unique private boolean dimblend$addressLocked;
    @Unique private boolean dimblend$addressNeedsFocus;

    private StockKeeperRequestScreenDraftAndAddressMixin(StockKeeperRequestMenu menu, Inventory inventory,
            Component title) {
        super(menu, inventory, title);
    }

    // ------------------------------------------------------------------
    // 地址框：长按 3 秒解锁 / 失焦即确认上锁
    // ------------------------------------------------------------------

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$onMouseClicked(double mouseX, double mouseY, int button,
            CallbackInfoReturnable<Boolean> cir) {
        if (addressBox == null || !dimblend$overAddressBox(mouseX, mouseY) || dimblend$addressHold.canEdit()) {
            return;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            dimblend$addressHold.press();
            setDragging(true);
        }
        cir.setReturnValue(true);
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$onMouseReleased(double mouseX, double mouseY, int button,
            CallbackInfoReturnable<Boolean> cir) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT || !dimblend$addressHold.armed()) {
            return;
        }
        dimblend$addressHold.release();
        dimblend$syncAddressEditableState();
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$onMouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY,
            CallbackInfoReturnable<Boolean> cir) {
        if (!dimblend$addressHold.armed() || dimblend$overAddressBox(mouseX, mouseY)) {
            return;
        }
        dimblend$addressHold.leave();
        dimblend$syncAddressEditableState();
    }

    /**
     * 键盘拦截：编辑地址时按 Shift+Enter 优先确认地址并上锁（不要误触 Create 的订单发送快捷键）；
     * 锁定态兜底防止任何路径让地址框抢焦点。
     */
    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$beforeKeyPressed(int keyCode, int scanCode, int modifiers,
            CallbackInfoReturnable<Boolean> cir) {
        if (addressBox == null) {
            return;
        }
        if (dimblend$addressHold.canEdit() && addressBox.isFocused()
                && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)
                && hasShiftDown()) {
            setFocused(null);
            dimblend$releaseAddress(true);
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "keyPressed", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$afterKeyPressed(int keyCode, int scanCode, int modifiers,
            CallbackInfoReturnable<Boolean> cir) {
        if (addressBox == null) {
            return;
        }
        if (!dimblend$addressHold.canEdit() && addressBox.isFocused()) {
            setFocused(null);
            return;
        }
        if (dimblend$addressHold.canEdit() && !addressBox.isFocused()) {
            dimblend$releaseAddress(true);
        }
    }

    /** 界面关闭：先补推尚未落盘的订单改动（Create 自己的 removed() 负责落盘地址）。 */
    @Inject(method = "removed", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$onRemoved(CallbackInfo ci) {
        dimblend$flushDraftOnClose();
        dimblend$releaseAddress(false);
        StockKeeperDraftClient.clear();
    }

    /** 仅在 Create 校验完非空订单、真正发包前清空草稿缓存并隐藏横幅（被夹空提前返回时不误清）。 */
    @Inject(
            method = "sendIt",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/createmod/catnip/platform/services/NetworkHelper;sendToServer(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V"),
            require = 1,
            allow = 1)
    private void dimblend$onSendIt(CallbackInfo ci) {
        dimblend$loadedFromCache = false;
        dimblend$bannerDismissed = true;
        dimblend$baseline = null;
        dimblend$lastSaved = dimblend$draftKey == null ? StockKeeperOrderDraft.EMPTY : dimblend$draftKey;
        dimblend$saveCooldown = StockKeeperDraftRules.SAVE_INTERVAL_TICKS;
        if (blockEntity != null) {
            StockKeeperDraftClient.pushDraft(blockEntity.getBlockPos(), menu.containerId,
                    dimblend$frequency(), List.of());
        }
        // Create 的 PackageOrderRequestPacket 已带当前 addressBox 文本；若处于编辑态则同步记录并上锁
        if (dimblend$addressHold.canEdit()) {
            dimblend$addressCommitted = dimblend$currentAddress();
            dimblend$releaseAddress(false);
        }
    }

    @Unique
    private void dimblend$releaseAddress(boolean commit) {
        boolean wasEditable = dimblend$addressHold.canEdit();
        dimblend$addressHold.focusLost();
        if (commit) {
            dimblend$commitAddress(wasEditable);
        }
        dimblend$syncAddressEditableState();
    }

    @Unique
    private void dimblend$commitAddress(boolean wasEditable) {
        String current = dimblend$currentAddress();
        if (!StockKeeperAddressHold.needsCommit(wasEditable, current, dimblend$addressCommitted)) {
            return;
        }
        dimblend$addressCommitted = current;
        if (blockEntity == null || minecraft == null || minecraft.getConnection() == null) {
            return;
        }
        PacketDistributor.sendToServer(new PackageOrderRequestPacket(blockEntity.getBlockPos(),
                PackageOrderWithCrafts.empty(), current, false));
    }

    @Unique
    private String dimblend$currentAddress() {
        return addressBox == null ? "" : addressBox.getValue();
    }

    @Unique
    private void dimblend$syncAddressEditableState() {
        if (addressBox == null) {
            dimblend$addressLocked = false;
            return;
        }
        boolean editable = dimblend$addressHold.canEdit();
        boolean shouldLock = !editable;
        if (shouldLock != dimblend$addressLocked) {
            // AddressEditBox.setBordered(false)，因此 active=false 不影响边框渲染，
            // 同时原生封死 AbstractWidget#nextFocusPath 的 Tab 聚焦绕路与鼠标直击。
            addressBox.active = editable;
            addressBox.setEditable(editable);
            addressBox.setTextColorUneditable(0xFF9A9A9A);
            dimblend$addressLocked = shouldLock;
            if (editable) {
                dimblend$addressNeedsFocus = true;
            } else if (addressBox.isFocused()) {
                setFocused(null);
            }
        }
        if (dimblend$addressNeedsFocus && editable) {
            dimblend$addressNeedsFocus = false;
            if (!addressBox.isFocused()) {
                setFocused(addressBox);
            }
        }
    }

    @Unique
    private boolean dimblend$overAddressBox(double mouseX, double mouseY) {
        return addressBox != null && StockKeeperAddressHold.within(mouseX, mouseY, addressBox.getX(),
                addressBox.getY(), addressBox.getWidth(), addressBox.getHeight());
    }

    /**
     * 每 tick 物理校验左键仍按下、窗口激活且光标仍在地址框内，
     * 防止 Deployer 等三方鼠标 HEAD 注入吞掉 release/drag 或玩家切窗导致长按卡死解锁。
     */
    @Unique
    private boolean dimblend$isPhysicallyHoldingAddressBox() {
        if (minecraft == null || addressBox == null || !minecraft.isWindowActive()) {
            return false;
        }
        Window window = minecraft.getWindow();
        if (GLFW.glfwGetMouseButton(window.getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS) {
            return false;
        }
        int screenWidth = window.getScreenWidth();
        int screenHeight = window.getScreenHeight();
        if (screenWidth <= 0 || screenHeight <= 0) {
            return false;
        }
        double guiX = minecraft.mouseHandler.xpos() * (double) window.getGuiScaledWidth() / (double) screenWidth;
        double guiY = minecraft.mouseHandler.ypos() * (double) window.getGuiScaledHeight() / (double) screenHeight;
        return dimblend$overAddressBox(guiX, guiY);
    }

    // ------------------------------------------------------------------
    // 草稿缓存
    // ------------------------------------------------------------------

    @Inject(method = "init", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$onInit(CallbackInfo ci) {
        // 缩放重建控件前，若此前处于编辑态，先提交已输入的地址文本再重新上锁
        if (dimblend$addressHold.canEdit()) {
            dimblend$commitAddress(true);
        }
        dimblend$addressLocked = false;
        dimblend$addressNeedsFocus = false;
        dimblend$addressHold.resize();
        dimblend$syncAddressEditableState();
        if (dimblend$addressCommitted == null) {
            dimblend$addressCommitted = dimblend$currentAddress();
        }
        if (blockEntity == null) {
            return;
        }
        dimblend$draftKey = dimblend$currentKey();
        if (dimblend$initialized) {
            return;
        }
        dimblend$initialized = true;
        dimblend$lastSaved = dimblend$draftKey;
        dimblend$saveCooldown = 0;
        StockKeeperDraftClient.requestDraft(blockEntity.getBlockPos(), menu.containerId);
        dimblend$consumeSyncedDraft();
    }

    @Inject(method = "containerTick", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$tickDraft(CallbackInfo ci) {
        if (blockEntity == null) {
            return;
        }
        dimblend$ticks++;
        if (dimblend$addressHold.armed() && !dimblend$isPhysicallyHoldingAddressBox()) {
            dimblend$addressHold.leave();
        } else {
            dimblend$addressHold.tick();
        }
        dimblend$syncAddressEditableState();
        // 锁定态兜底防焦点残留；解锁态纯读 isFocused()（绝不调 getFocused() 以防重置光标闪烁）
        if (addressBox != null) {
            if (!dimblend$addressHold.canEdit() && addressBox.isFocused()) {
                setFocused(null);
            } else if (dimblend$addressHold.canEdit() && !addressBox.isFocused()) {
                dimblend$releaseAddress(true);
            }
        }
        dimblend$consumeSyncedDraft();
        dimblend$tickBaseline();
        dimblend$tickSave();
    }

    /**
     * 系统库存重校验开始前：先判定在进入 {@code revalidateOrders()} 之前玩家是否已经手改过订单。
     * Create 在 {@code containerTick()} 内先调重校验、再走本 Mixin 的 TAIL，若不提前识别，
     * 同一 tick 收到快照时重校验回调会把玩家手改吞进 {@code baseline}/{@code lastSaved}。
     */
    @Override
    public void dimblend$beforeOrdersRevalidated() {
        dimblend$revalidatingAfterPlayerEdit = false;
        if (dimblend$restoring || blockEntity == null) {
            return;
        }
        StockKeeperOrderDraft before = dimblend$currentKey().withEntries(itemsToOrder);
        if (dimblend$loadedFromCache && dimblend$baseline != null && !dimblend$bannerDismissed
                && !before.sameEntries(dimblend$baseline)) {
            dimblend$bannerDismissed = true;
            dimblend$revalidatingAfterPlayerEdit = true;
            return;
        }
        if (!before.sameEntries(dimblend$lastSaved)) {
            dimblend$revalidatingAfterPlayerEdit = true;
        }
    }

    /**
     * 系统库存重校验（{@code StockKeeperRequestScreenOrderMixin#dimblend$revalidateOrders}）
     * 完成后：仅在重校验前确认「玩家未手改」的前提下刷新基线；无论是数量夹取、全夹归零还是宽松匹配组件回写，
     * 都属于系统行为，绝不误判为玩家手改而撤掉「已加载缓存」横幅，也不把系统夹取覆盖回服务端草稿。
     */
    @Override
    public void dimblend$onOrdersRevalidated() {
        boolean hadPlayerEdit = dimblend$revalidatingAfterPlayerEdit;
        dimblend$revalidatingAfterPlayerEdit = false;
        if (hadPlayerEdit || !dimblend$loadedFromCache || dimblend$bannerDismissed
                || dimblend$restoring || blockEntity == null) {
            return;
        }
        StockKeeperOrderDraft revalidated = dimblend$currentKey().withEntries(itemsToOrder);
        dimblend$baseline = revalidated;
        dimblend$lastSaved = revalidated;
    }

    @Unique
    private void dimblend$consumeSyncedDraft() {
        if (blockEntity == null || dimblend$restoring || dimblend$draftAdopted) {
            return;
        }
        List<BigItemStack> synced = StockKeeperDraftClient.consumeFor(blockEntity.getBlockPos(), menu.containerId);
        if (synced == null) {
            return;
        }
        dimblend$draftAdopted = true;
        dimblend$saveEnabled = true;
        if (synced.isEmpty()) {
            dimblend$loadedFromCache = false;
            dimblend$baseline = null;
            return;
        }
        if (!itemsToOrder.isEmpty()) {
            return;
        }
        dimblend$restoring = true;
        try {
            itemsToOrder.clear();
            for (BigItemStack entry : synced) {
                itemsToOrder.add(new BigItemStack(entry.stack.copy(), entry.count));
            }
        } finally {
            dimblend$restoring = false;
        }
        dimblend$loadedFromCache = true;
        dimblend$baseline = dimblend$currentKey().withEntries(itemsToOrder);
        dimblend$lastSaved = dimblend$baseline;
        dimblend$bannerDismissed = false;
    }

    @Unique
    private void dimblend$tickBaseline() {
        InventorySummary summary = blockEntity.getLastClientsideStockSnapshotAsSummary();
        if (!dimblend$saveEnabled && (summary != null || dimblend$draftAdopted || dimblend$ticks >= 100)) {
            dimblend$saveEnabled = true;
        }
        if (!dimblend$loadedFromCache || dimblend$baseline == null || dimblend$bannerDismissed || dimblend$restoring) {
            return;
        }
        StockKeeperOrderDraft current = dimblend$currentKey().withEntries(itemsToOrder);
        if (current.sameEntries(dimblend$baseline)) {
            return;
        }
        if (StockKeeperOrderDraft.isInventoryClamp(dimblend$baseline.entries(), itemsToOrder, summary)) {
            dimblend$baseline = current;
            dimblend$lastSaved = current;
            return;
        }
        dimblend$bannerDismissed = true;
    }

    @Unique
    private void dimblend$tickSave() {
        if (!dimblend$saveEnabled || dimblend$restoring || blockEntity == null) {
            return;
        }
        StockKeeperOrderDraft current = dimblend$currentKey().withEntries(itemsToOrder);
        if (current.sameEntries(dimblend$lastSaved)) {
            dimblend$saveCooldown = StockKeeperDraftRules.SAVE_INTERVAL_TICKS;
            return;
        }
        if (--dimblend$saveCooldown > 0) {
            return;
        }
        StockKeeperDraftClient.pushDraft(blockEntity.getBlockPos(), menu.containerId,
                dimblend$frequency(), itemsToOrder);
        dimblend$lastSaved = current;
        dimblend$saveCooldown = StockKeeperDraftRules.SAVE_INTERVAL_TICKS;
    }

    @Unique
    private void dimblend$flushDraftOnClose() {
        if (dimblend$restoring || blockEntity == null) {
            return;
        }
        if (!dimblend$saveEnabled && itemsToOrder.isEmpty()) {
            return;
        }
        StockKeeperOrderDraft current = dimblend$currentKey().withEntries(itemsToOrder);
        if (current.sameEntries(dimblend$lastSaved)) {
            return;
        }
        StockKeeperDraftClient.pushDraft(blockEntity.getBlockPos(), menu.containerId,
                dimblend$frequency(), itemsToOrder);
        dimblend$lastSaved = current;
    }

    @Unique
    private StockKeeperOrderDraft dimblend$currentKey() {
        if (blockEntity == null) {
            return StockKeeperOrderDraft.EMPTY;
        }
        return StockKeeperOrderDraft.keyOf(blockEntity.getLevel(), blockEntity.getBlockPos(),
                dimblend$frequency().orElse(null));
    }

    @Unique
    private Optional<UUID> dimblend$frequency() {
        if (blockEntity == null || blockEntity.behaviour == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(blockEntity.behaviour.freqId);
    }

    // ------------------------------------------------------------------
    // 渲染：管理员图标上方横幅（「长按编辑」优先于「已加载缓存」）
    // ------------------------------------------------------------------

    @Inject(method = "renderBg", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$renderOverlay(GuiGraphics graphics, float partialTick, int mouseX, int mouseY,
            CallbackInfo ci) {
        Component bannerMessage = null;
        if (dimblend$addressHold.holding()) {
            bannerMessage = Component.translatable(StockKeeperDraftBanner.HOLD_TO_EDIT_LANG_KEY);
        } else if (dimblend$shouldShowBanner()) {
            bannerMessage = Component.translatable(StockKeeperDraftBanner.LANG_KEY);
        }
        if (bannerMessage != null) {
            int[] anchor = dimblend$bannerAnchor();
            int left = Math.max(10, anchor[0] - StockKeeperDraftBanner.widthFor(font, bannerMessage) / 2);
            StockKeeperDraftBanner.render(graphics, font, bannerMessage, left, anchor[1] - StockKeeperDraftBanner.HEIGHT);
        }
    }

    @Unique
    private boolean dimblend$shouldShowBanner() {
        return dimblend$loadedFromCache && dimblend$baseline != null
                && !dimblend$bannerDismissed && blockEntity != null && !dimblend$restoring
                && dimblend$currentKey().withEntries(itemsToOrder).sameEntries(dimblend$baseline);
    }

    @Unique
    private int[] dimblend$bannerAnchor() {
        int guiLeft = getGuiLeft();
        int guiTop = getGuiTop();
        int centerX = guiLeft - 35;
        int bottom;
        LivingEntity keeper = stockKeeper == null ? null : stockKeeper.get();
        BlazeBurnerBlockEntity burner = blaze == null ? null : blaze.get();
        if (keeper != null && keeper.isAlive()) {
            double dx = Math.max(0.0D, keeper.getBoundingBox().getXsize() - 1.0D) * 50.0D;
            double dy = Math.max(0.0D, keeper.getBoundingBox().getYsize() - 1.0D) * 25.0D;
            int entityX = guiLeft - 35 - (int) dx;
            int entityY = guiTop + windowHeight - 47 - (int) dy;
            float scale = 50.0F / Math.max(0.01F, keeper.getScale());
            centerX = entityX;
            bottom = entityY - (int) (keeper.getBbHeight() * 0.5F * scale) - 6;
        } else if (burner != null && !burner.isRemoved()) {
            bottom = guiTop + windowHeight - 91 - 6;
        } else {
            bottom = guiTop + imageHeight - 63 - 6;
        }
        return new int[] {centerX, Math.max(bottom, guiTop + 20)};
    }
}
