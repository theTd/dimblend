package dimblend.experience.compat.starlight.alloyfurnace;

import javax.annotation.Nullable;

/**
 * Eternal Starlight 合金炉「自动模式」的纯逻辑规则（不引用任何 Minecraft 类，便于纯 JUnit 测试）。
 *
 * <p>槽位编号与 {@code AlloyFurnaceBlockEntity} 的 14 槽一致：0..8 为 3×3 原料网格，9 燃料，
 * 10 冷却物，11 主产物，12/13 为 ES 底部两格副产/废料槽（自动模式下兼作废料兜底槽）。</p>
 */
public final class AlloyFurnaceAutoRules {

    public static final int SLOT_COUNT = 14;
    public static final int GRID_START = 0;
    public static final int GRID_COUNT = 9;
    public static final int FUEL_SLOT = 9;
    public static final int COOLANT_SLOT = 10;
    public static final int MAIN_OUTPUT_SLOT = 11;
    public static final int WASTE_SLOT_A = 12;
    public static final int WASTE_SLOT_B = 13;
    public static final int BUTTON_ID_AUTO_MODE = 0;
    public static final int AUTO_BUTTON_WIDTH = 25;
    public static final int AUTO_BUTTON_HEIGHT = 22;
    public static final int AUTO_BUTTON_OFFSET_X = 147;
    public static final int AUTO_BUTTON_OFFSET_Y = 4;
    public static final int GRID_ORIGIN_X = 30;
    public static final int GRID_ORIGIN_Y = 17;
    public static final int SLOT_PITCH = 18;

    public static final String TITLE_KEY = "container.eternal_starlight.alloy_furnace.auto";
    public static final String GUI_BUTTON_LINE1_KEY = "gui.dimblend_experience.alloy_furnace.auto_mode.line1";
    public static final String GUI_BUTTON_LINE2_KEY = "gui.dimblend_experience.alloy_furnace.auto_mode.line2";
    public static final String GUI_BUTTON_TOOLTIP_KEY = "gui.dimblend_experience.alloy_furnace.auto_mode.tooltip";
    public static final String GUI_GHOST_TOOLTIP_KEY = "gui.dimblend_experience.alloy_furnace.ghost_filter.tooltip";

    public static final String TAG_AUTO_MODE = "dimblend_auto_mode";
    public static final String TAG_STOP_PENDING = "dimblend_stop_pending";
    public static final String TAG_STOPPED = "dimblend_stopped";
    public static final String TAG_PAUSED_LIT_TICKS = "dimblend_paused_lit_ticks";
    public static final String TAG_PAUSED_TOTAL_LIT_TICKS = "dimblend_paused_total_lit_ticks";
    public static final String TAG_RR_START = "dimblend_rr_start";
    public static final String TAG_FILTERS = "dimblend_filters";

    private static final int[] SLOTS_DOWN = {11, 12, 13};
    private static final int[] SLOTS_GRID = {0, 1, 2, 3, 4, 5, 6, 7, 8};
    private static final int[] SLOTS_HORIZONTAL_INPUTS = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
    private static final int[] SLOTS_AUTO_INPUTS = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 13};
    private static final int[] SLOTS_ALL = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13};
    private static final int[] WASTE_SLOTS = {WASTE_SLOT_A, WASTE_SLOT_B};

    private AlloyFurnaceAutoRules() {
    }

    /**
     * 路由/可容纳判定用的槽位视图。{@code kind} 返回物品身份键（可比较对象，空槽返回 null）；
     * {@code filter(grid)} 返回该网格格的幽灵过滤物品身份键（无过滤返回 null）。
     */
    public interface ContainerView {
        boolean isEmpty(int slot);

        @Nullable
        Object kind(int slot);

        int count(int slot);

        /** 该槽可容纳的最大堆叠数：空槽返回容器上限，非空槽返回容器上限与该物品最大堆叠的较小值。 */
        int maxStack(int slot);

        @Nullable
        Object filter(int grid);
    }

    public static boolean isFurnaceSlot(int slot) {
        return slot >= 0 && slot < SLOT_COUNT;
    }

    public static boolean isGridSlot(int slot) {
        return slot >= GRID_START && slot < GRID_START + GRID_COUNT;
    }

    public static boolean isOutputSlot(int slot) {
        return slot >= MAIN_OUTPUT_SLOT && slot < SLOT_COUNT;
    }

    public static int[] slotsDown() {
        return SLOTS_DOWN.clone();
    }

    public static int[] slotsGrid() {
        return SLOTS_GRID.clone();
    }

    public static int[] slotsHorizontalInputs() {
        return SLOTS_HORIZONTAL_INPUTS.clone();
    }

    public static int[] slotsAutoInputs() {
        return SLOTS_AUTO_INPUTS.clone();
    }

    public static int[] slotsAll() {
        return SLOTS_ALL.clone();
    }

    public static int normalizeRrStart(int value) {
        return Math.floorMod(value, GRID_COUNT);
    }

    public static int nextRrStart(int rrStart, int gridSlot) {
        return Math.floorMod(gridSlot + 1, GRID_COUNT);
    }

    public static boolean matchesFilter(ContainerView view, int grid, @Nullable Object incomingKind) {
        if (incomingKind == null || grid < 0 || grid >= GRID_COUNT) {
            return false;
        }
        Object filter = view.filter(grid);
        return filter != null && filter.equals(incomingKind);
    }

    /** 该槽还能塞进多少个 {@code incomingKind}；不同物品或已满返回 0。 */
    public static int room(ContainerView view, int slot, @Nullable Object incomingKind, int incomingMaxStack) {
        if (incomingKind == null || slot < 0 || slot >= SLOT_COUNT || incomingMaxStack <= 0) {
            return 0;
        }
        int cap = Math.min(Math.max(0, view.maxStack(slot)), incomingMaxStack);
        if (view.isEmpty(slot)) {
            return cap;
        }
        if (!incomingKind.equals(view.kind(slot))) {
            return 0;
        }
        return Math.max(0, cap - view.count(slot));
    }

    public static boolean canAccept(ContainerView view, int slot, @Nullable Object incomingKind, int incomingMaxStack) {
        return room(view, slot, incomingKind, incomingMaxStack) > 0;
    }

    /**
     * 自动模式路由：① 从 {@code rrStart} 起循环扫描 3×3，命中幽灵过滤且有空位的格；② 燃料→槽 9；
     * ③ 冷却物→槽 10；④ 其余（或对应槽已满）→ 废料槽 12/13（先并入同类未满，再取第一个空槽）。
     *
     * @return 目标物理槽位；无处可去返回 -1
     */
    public static int route(ContainerView view, @Nullable Object incomingKind, int incomingMaxStack, boolean burnable,
            boolean coolant, int rrStart) {
        if (incomingKind == null) {
            return -1;
        }
        int start = normalizeRrStart(rrStart);
        for (int step = 0; step < GRID_COUNT; step++) {
            int grid = (start + step) % GRID_COUNT;
            if (!matchesFilter(view, grid, incomingKind)) {
                continue;
            }
            if (room(view, grid, incomingKind, incomingMaxStack) > 0) {
                return grid;
            }
        }
        if (burnable && room(view, FUEL_SLOT, incomingKind, incomingMaxStack) > 0) {
            return FUEL_SLOT;
        }
        if (coolant && room(view, COOLANT_SLOT, incomingKind, incomingMaxStack) > 0) {
            return COOLANT_SLOT;
        }
        return pickWasteSlot(view, incomingKind, incomingMaxStack);
    }

    public static int pickWasteSlot(ContainerView view, @Nullable Object incomingKind, int incomingMaxStack) {
        if (incomingKind == null) {
            return -1;
        }
        for (int slot : WASTE_SLOTS) {
            if (!view.isEmpty(slot) && incomingKind.equals(view.kind(slot))
                    && room(view, slot, incomingKind, incomingMaxStack) > 0) {
                return slot;
            }
        }
        for (int slot : WASTE_SLOTS) {
            if (view.isEmpty(slot) && room(view, slot, incomingKind, incomingMaxStack) > 0) {
                return slot;
            }
        }
        return -1;
    }

    /**
     * 自动模式停机冷却期间，界面左下角燃料指示保持停机前百分比（{@code pausedLitTicks / pausedTotalLitTicks}）
     * 并改画蓝色。仅在自动模式已开启、已停机且存在暂停燃料时生效；否则返回 0 表示照常画原版橙色/不画。
     */
    public static float coolingBlueFuelProgress(boolean autoMode, boolean stopped, int pausedLitTicks,
            int pausedTotalLitTicks) {
        if (!autoMode || !stopped || pausedLitTicks <= 0 || pausedTotalLitTicks <= 0) {
            return 0.0F;
        }
        return Math.min(1.0F, (float) pausedLitTicks / (float) pausedTotalLitTicks);
    }

    /** 3×3 网格在 GUI 内的槽位左上角 X（相对 leftPos）。 */
    public static int gridLocalX(int gridSlot) {
        return GRID_ORIGIN_X + SLOT_PITCH * (gridSlot % 3);
    }

    /** 3×3 网格在 GUI 内的槽位左上角 Y（相对 topPos）。 */
    public static int gridLocalY(int gridSlot) {
        return GRID_ORIGIN_Y + SLOT_PITCH * (gridSlot / 3);
    }
}