package dimblend.experience.compat.starlight.alloyfurnace.client;

import cn.leolezury.eternalstarlight.common.client.gui.screen.AlloyFurnaceScreen;
import cn.leolezury.eternalstarlight.common.item.menu.AlloyFurnaceMenu;
import dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoRules;
import dimblend.experience.compat.starlight.alloyfurnace.network.AlloyFurnaceFilterPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 合金炉界面的自动模式覆盖层（仅客户端）：初始化时挂按钮、前景层画 3×3 幽灵过滤与角标、
 * 从 3×3 网格内起手的拖拽划过网格时涂抹过滤（同时取消原版 quick-craft 拖拽分配）、
 * 自动模式下槽 9..13 上的拖拽分配一律拦截；松开鼠标结束涂抹。
 */
public final class AlloyFurnaceAutoOverlay {

    private static final int TINT_COLOR = 0x33E0A020;
    private static final int GHOST_VEIL_COLOR = 0x808B8B8B;
    private static final float TINT_Z = 200.0F;
    private static final float BADGE_Z = 170.0F;
    private static final float BADGE_SCALE = 0.5F;

    /** 本次拖拽已涂抹的最后一格（每格每轮拖拽只发一次包）。 */
    private static int lastPaintedGrid = -1;
    /** 本次拖拽是否从 3×3 网格内起手（只有这种拖拽才涂抹过滤，避免抢走玩家背包的 quick-craft）。 */
    private static boolean dragStartedInGrid = false;

    private AlloyFurnaceAutoOverlay() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(AlloyFurnaceAutoOverlay::onScreenInit);
        NeoForge.EVENT_BUS.addListener(AlloyFurnaceAutoOverlay::onRenderForeground);
        NeoForge.EVENT_BUS.addListener(AlloyFurnaceAutoOverlay::onMousePressed);
        NeoForge.EVENT_BUS.addListener(AlloyFurnaceAutoOverlay::onMouseDragged);
        NeoForge.EVENT_BUS.addListener(AlloyFurnaceAutoOverlay::onMouseReleased);
    }

    private static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof AlloyFurnaceScreen screen)) {
            return;
        }
        if (!(screen instanceof AlloyFurnaceAutoScreenAccess access)) {
            return;
        }
        lastPaintedGrid = -1;
        dragStartedInGrid = false;
        AlloyFurnaceAutoButton button = access.dimblend$getAutoButton();
        if (button == null) {
            button = new AlloyFurnaceAutoButton(screen);
            access.dimblend$setAutoButton(button);
        }
        button.setX(screen.getGuiLeft() + AlloyFurnaceAutoRules.AUTO_BUTTON_OFFSET_X);
        button.setY(screen.getGuiTop() + AlloyFurnaceAutoRules.AUTO_BUTTON_OFFSET_Y);
        boolean auto = AlloyFurnaceAutoClient.autoMode(screen.getMenu().containerId);
        button.visible = !auto;
        button.active = !auto;
        event.addListener(button);
    }

    private static void onRenderForeground(ContainerScreenEvent.Render.Foreground event) {
        if (!(event.getContainerScreen() instanceof AlloyFurnaceScreen screen)) {
            return;
        }
        AlloyFurnaceMenu menu = screen.getMenu();
        int containerId = menu.containerId;
        if (!AlloyFurnaceAutoClient.autoMode(containerId)) {
            return;
        }
        GuiGraphics guiGraphics = event.getGuiGraphics();
        // Foreground 事件触发时 AbstractContainerScreen 已把 pose 平移到 (leftPos, topPos),
        // 因此这里必须使用 GUI 局部坐标(与 Slot.x / Slot.y 同一坐标系),不能再加 guiLeft / guiTop。
        for (int grid = 0; grid < AlloyFurnaceAutoRules.GRID_COUNT; grid++) {
            ItemStack filter = AlloyFurnaceAutoClient.filter(containerId, grid);
            if (filter.isEmpty()) {
                continue;
            }
            int x = AlloyFurnaceAutoRules.gridLocalX(grid);
            int y = AlloyFurnaceAutoRules.gridLocalY(grid);
            ItemStack real = menu.getSlot(grid).getItem();
            if (real.isEmpty()) {
                // NB-2：正常画物品，再使用 RenderType.guiOverlay()（NO_DEPTH_TEST）盖一层半透明灰罩模拟 JEI/Create 幽灵槽。
                guiGraphics.renderItem(filter, x, y);
                guiGraphics.pose().pushPose();
                guiGraphics.pose().translate(0.0F, 0.0F, TINT_Z);
                guiGraphics.fill(RenderType.guiOverlay(), x, y, x + 16, y + 16, GHOST_VEIL_COLOR);
                guiGraphics.pose().popPose();
                continue;
            }
            if (!ItemStack.isSameItemSameComponents(real, filter)) {
                // R2-1：真实槽位物品在 z=250±8，使用 RenderType.guiOverlay()（NO_DEPTH_TEST）确保琥珀警示盖在物品像素上。
                guiGraphics.pose().pushPose();
                guiGraphics.pose().translate(0.0F, 0.0F, TINT_Z);
                guiGraphics.fill(RenderType.guiOverlay(), x, y, x + 16, y + 16, TINT_COLOR);
                guiGraphics.pose().popPose();
            }
            renderCornerBadge(guiGraphics, filter, x, y);
        }
    }

    private static void renderCornerBadge(GuiGraphics guiGraphics, ItemStack filter, int x, int y) {
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(x + 16.0F, y + 16.0F, BADGE_Z);
        guiGraphics.pose().scale(BADGE_SCALE, BADGE_SCALE, 1.0F);
        // NB-1：16×16 物品在 0.5 缩放下要填满槽位右下 8×8，局部偏移必须是 -16（原来 -8 会溢出 4px）。
        guiGraphics.renderItem(filter, -16, -16);
        guiGraphics.pose().popPose();
    }

    private static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        dragStartedInGrid = false;
        if (!(event.getScreen() instanceof AlloyFurnaceScreen screen)) {
            return;
        }
        int button = event.getButton();
        if (button != 0 && button != 1) {
            return;
        }
        AlloyFurnaceMenu menu = screen.getMenu();
        if (!AlloyFurnaceAutoClient.autoMode(menu.containerId)) {
            return;
        }
        if (menu.getCarried().isEmpty()) {
            return;
        }
        dragStartedInGrid = gridSlotAt(screen, event.getMouseX(), event.getMouseY()) >= 0;
    }

    private static void onMouseDragged(ScreenEvent.MouseDragged.Pre event) {
        if (!(event.getScreen() instanceof AlloyFurnaceScreen screen)) {
            return;
        }
        int button = event.getMouseButton();
        if (button != 0 && button != 1) {
            return;
        }
        AlloyFurnaceMenu menu = screen.getMenu();
        int containerId = menu.containerId;
        if (!AlloyFurnaceAutoClient.autoMode(containerId)) {
            return;
        }
        double mouseX = event.getMouseX();
        double mouseY = event.getMouseY();
        if (dragStartedInGrid) {
            // 从 3×3 网格内起手：整段拖拽由覆盖层接管（取消原版 quick-craft），划过网格格时涂抹过滤。
            event.setCanceled(true);
            int grid = gridSlotAt(screen, mouseX, mouseY);
            ItemStack carried = menu.getCarried();
            if (grid < 0 || carried.isEmpty() || grid == lastPaintedGrid) {
                return;
            }
            lastPaintedGrid = grid;
            ItemStack desired = carried.copyWithCount(1);
            AlloyFurnaceAutoClient.setFilterLocal(containerId, grid, desired);
            PacketDistributor.sendToServer(new AlloyFurnaceFilterPayload(containerId, grid, desired));
            return;
        }
        // NB-4：自动模式下槽 9..13（燃料/冷却/产物/废料）上的拖拽分配一律拦截（手动塞入被禁止）。
        if (isFurnaceNonGridSlotAt(screen, mouseX, mouseY)) {
            event.setCanceled(true);
        }
    }

    private static void onMouseReleased(ScreenEvent.MouseButtonReleased.Post event) {
        lastPaintedGrid = -1;
        dragStartedInGrid = false;
    }

    /** 鼠标命中的 3×3 网格格编号（0..8），未命中返回 -1。 */
    public static int gridSlotAt(AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
        int left = screen.getGuiLeft();
        int top = screen.getGuiTop();
        for (int grid = 0; grid < AlloyFurnaceAutoRules.GRID_COUNT; grid++) {
            int x = left + AlloyFurnaceAutoRules.gridLocalX(grid);
            int y = top + AlloyFurnaceAutoRules.gridLocalY(grid);
            if (mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) {
                return grid;
            }
        }
        return -1;
    }

    /** 鼠标是否命中的炉内非网格槽（9..13）。 */
    private static boolean isFurnaceNonGridSlotAt(AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
        int left = screen.getGuiLeft();
        int top = screen.getGuiTop();
        for (Slot slot : screen.getMenu().slots) {
            if (!AlloyFurnaceAutoRules.isFurnaceSlot(slot.index) || AlloyFurnaceAutoRules.isGridSlot(slot.index)) {
                continue;
            }
            int x = left + slot.x;
            int y = top + slot.y;
            if (mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) {
                return true;
            }
        }
        return false;
    }
}