package dimblend.experience.compat.starlight.alloyfurnace;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic unit tests for the Eternal Starlight alloy furnace auto mode:
 * {@link AlloyFurnaceAutoRules} (routing cascade / round-robin / filters / waste picking) and
 * {@link AlloyFurnaceAutoState} (coolant gate / overheat stop-pending / finish-then-stop / resume),
 * plus the face mapping in {@link AlloyFurnaceAutoService#slotsForFace(Direction, boolean)}.
 */
class AlloyFurnaceAutoRulesTest {

    private static final int GRID = AlloyFurnaceAutoRules.GRID_COUNT;
    private static final int CONTAINER_LIMIT = 64;

    // ------------------------------------------------------------------ routing helpers

    private static final class FakeView implements AlloyFurnaceAutoRules.ContainerView {
        private final String[] kinds = new String[AlloyFurnaceAutoRules.SLOT_COUNT];
        private final int[] counts = new int[AlloyFurnaceAutoRules.SLOT_COUNT];
        private final int[] stackMax = new int[AlloyFurnaceAutoRules.SLOT_COUNT];
        private final String[] filters = new String[GRID];

        FakeView() {
            Arrays.fill(stackMax, CONTAINER_LIMIT);
        }

        FakeView put(int slot, String kind, int count, int max) {
            this.kinds[slot] = kind;
            this.counts[slot] = count;
            this.stackMax[slot] = max;
            return this;
        }

        FakeView put(int slot, String kind, int count) {
            return put(slot, kind, count, CONTAINER_LIMIT);
        }

        FakeView fill(int slot, String kind) {
            return put(slot, kind, CONTAINER_LIMIT, CONTAINER_LIMIT);
        }

        FakeView filter(int grid, String kind) {
            this.filters[grid] = kind;
            return this;
        }

        @Override
        public boolean isEmpty(int slot) {
            return this.kinds[slot] == null || this.counts[slot] <= 0;
        }

        @Override
        public Object kind(int slot) {
            return this.isEmpty(slot) ? null : this.kinds[slot];
        }

        @Override
        public int count(int slot) {
            return this.isEmpty(slot) ? 0 : this.counts[slot];
        }

        @Override
        public int maxStack(int slot) {
            return this.isEmpty(slot) ? CONTAINER_LIMIT : Math.min(CONTAINER_LIMIT, this.stackMax[slot]);
        }

        @Override
        public Object filter(int grid) {
            return this.filters[grid];
        }
    }

    // ------------------------------------------------------------------ routing tests

    @Test
    void emptyFiltersNeverAcceptAnyItem() {
        FakeView view = new FakeView();
        // 没有任何幽灵过滤；非燃料非冷却物不得进 3×3 网格，而是直接落到废料槽 12
        assertEquals(AlloyFurnaceAutoRules.WASTE_SLOT_A,
                AlloyFurnaceAutoRules.route(view, "iron", 64, false, false, 0));
    }

    @Test
    void singleGridMatchRoutesToFilteredSlot() {
        FakeView view = new FakeView().filter(4, "iron");
        assertEquals(4, AlloyFurnaceAutoRules.route(view, "iron", 64, false, false, 0));
        assertEquals(4, AlloyFurnaceAutoRules.route(view, "iron", 64, false, false, 8));
    }

    @Test
    void differentKindDoesNotMatchFilterAndCascadesToWaste() {
        FakeView view = new FakeView().filter(4, "iron");
        assertEquals(AlloyFurnaceAutoRules.WASTE_SLOT_A,
                AlloyFurnaceAutoRules.route(view, "gold", 64, false, false, 0));
    }

    @Test
    void roundRobinCyclesThroughAllMatchingGridSlots() {
        FakeView view = new FakeView().filter(2, "iron").filter(6, "iron");
        assertEquals(2, AlloyFurnaceAutoRules.route(view, "iron", 64, false, false, 0));
        assertEquals(6, AlloyFurnaceAutoRules.route(view, "iron", 64, false, false, 3));
        // 从 7 开始绕回:7,8,0,1,2 → 命中 2
        assertEquals(2, AlloyFurnaceAutoRules.route(view, "iron", 64, false, false, 7));
        assertEquals(6, AlloyFurnaceAutoRules.route(view, "iron", 64, false, false, 6));
    }

    @Test
    void roundRobinCursorAdvancesToSlotAfterChosen() {
        assertEquals(3, AlloyFurnaceAutoRules.nextRrStart(0, 2));
        assertEquals(7, AlloyFurnaceAutoRules.nextRrStart(3, 6));
        assertEquals(0, AlloyFurnaceAutoRules.nextRrStart(8, 8));
        assertEquals(1, AlloyFurnaceAutoRules.nextRrStart(3, 0));
        assertEquals(8, AlloyFurnaceAutoRules.normalizeRrStart(-1));
        assertEquals(0, AlloyFurnaceAutoRules.normalizeRrStart(9));
        assertEquals(3, AlloyFurnaceAutoRules.normalizeRrStart(12));
    }

    @Test
    void roundRobinSkipsFullMatchingSlot() {
        FakeView view = new FakeView().filter(2, "iron").filter(6, "iron")
                .fill(2, "iron").put(6, "iron", 10);
        assertEquals(6, AlloyFurnaceAutoRules.route(view, "iron", 64, false, false, 2));
    }

    @Test
    void matchingSlotsWithWrongOccupantAreSkipped() {
        // 过滤命中 0 和 3,但 0 被别的物品占着;应走 3
        FakeView view = new FakeView().filter(0, "iron").filter(3, "iron").put(0, "dirt", 5);
        assertEquals(3, AlloyFurnaceAutoRules.route(view, "iron", 64, false, false, 0));
    }

    @Test
    void fullGridCascadesToFuelSlot() {
        FakeView view = new FakeView().filter(0, "coal").fill(0, "coal");
        assertEquals(AlloyFurnaceAutoRules.FUEL_SLOT,
                AlloyFurnaceAutoRules.route(view, "coal", 64, true, false, 0));
    }

    @Test
    void burnableWithoutFilterGoesToFuelSlot() {
        FakeView view = new FakeView();
        assertEquals(AlloyFurnaceAutoRules.FUEL_SLOT,
                AlloyFurnaceAutoRules.route(view, "coal", 64, true, false, 0));
    }

    @Test
    void fuelOccupiedByOtherItemCascadesToCoolantThenWaste() {
        FakeView view = new FakeView().put(AlloyFurnaceAutoRules.FUEL_SLOT, "dirt", 10);
        assertEquals(AlloyFurnaceAutoRules.COOLANT_SLOT,
                AlloyFurnaceAutoRules.route(view, "ice_coal", 64, true, true, 0));
        // 冷却槽也满了 → 废料兜底
        view.fill(AlloyFurnaceAutoRules.COOLANT_SLOT, "ice");
        assertEquals(AlloyFurnaceAutoRules.WASTE_SLOT_A,
                AlloyFurnaceAutoRules.route(view, "ice_coal", 64, true, true, 0));
    }

    @Test
    void fullFuelSlotCascadesToCoolant() {
        FakeView view = new FakeView().fill(AlloyFurnaceAutoRules.FUEL_SLOT, "coal");
        assertEquals(AlloyFurnaceAutoRules.COOLANT_SLOT,
                AlloyFurnaceAutoRules.route(view, "coal", 64, true, true, 0));
    }

    @Test
    void nonBurnableNonCoolantCascadesToWaste() {
        FakeView view = new FakeView();
        assertEquals(AlloyFurnaceAutoRules.WASTE_SLOT_A,
                AlloyFurnaceAutoRules.route(view, "slag", 64, false, false, 0));
        // 12 已并入同类未满时优先并入 12,不占 13
        view.put(AlloyFurnaceAutoRules.WASTE_SLOT_A, "slag", 30);
        assertEquals(AlloyFurnaceAutoRules.WASTE_SLOT_A,
                AlloyFurnaceAutoRules.route(view, "slag", 64, false, false, 0));
    }

    @Test
    void wasteMergesIntoSameKindBeforeTakingFirstEmptySlot() {
        FakeView view = new FakeView();
        view.put(AlloyFurnaceAutoRules.WASTE_SLOT_B, "slag", 5);
        // 12 是空的、13 有同类未满 → 并入 13
        assertEquals(AlloyFurnaceAutoRules.WASTE_SLOT_B,
                AlloyFurnaceAutoRules.route(view, "slag", 64, false, false, 0));
        // 12 被别的物品占着、13 空 → 取第一个空槽 13
        FakeView other = new FakeView().put(AlloyFurnaceAutoRules.WASTE_SLOT_A, "dirt", 3);
        assertEquals(AlloyFurnaceAutoRules.WASTE_SLOT_B,
                AlloyFurnaceAutoRules.route(other, "slag", 64, false, false, 0));
    }

    @Test
    void fullWasteSlotFallsThroughToSecondWasteSlot() {
        FakeView view = new FakeView().fill(AlloyFurnaceAutoRules.WASTE_SLOT_A, "slag");
        assertEquals(AlloyFurnaceAutoRules.WASTE_SLOT_B,
                AlloyFurnaceAutoRules.route(view, "slag", 64, false, false, 0));
    }

    @Test
    void bothWasteSlotsFullRejectsInsertion() {
        FakeView view = new FakeView()
                .fill(AlloyFurnaceAutoRules.WASTE_SLOT_A, "slag")
                .fill(AlloyFurnaceAutoRules.WASTE_SLOT_B, "dirt");
        assertEquals(-1, AlloyFurnaceAutoRules.route(view, "iron", 64, false, false, 0));
        assertEquals(-1, AlloyFurnaceAutoRules.route(view, "slag", 64, false, false, 0));
        assertEquals(-1, AlloyFurnaceAutoRules.pickWasteSlot(view, "iron", 64));
        assertEquals(-1, AlloyFurnaceAutoRules.route(view, null, 64, false, false, 0));
    }

    @Test
    void incomingMaxStackLimitsRoomAndCausesCascade() {
        // 16 可堆叠物品:过滤格 0 已有 16 → 视为满,级联到废料 12
        FakeView view = new FakeView().filter(0, "ender_pearl").put(0, "ender_pearl", 16, 16);
        assertEquals(AlloyFurnaceAutoRules.WASTE_SLOT_A,
                AlloyFurnaceAutoRules.route(view, "ender_pearl", 16, false, false, 0));
        // 空过滤格容量 = min(容器 64, 来物 16) = 16
        FakeView empty = new FakeView();
        assertEquals(16, AlloyFurnaceAutoRules.room(empty, 0, "ender_pearl", 16));
        assertEquals(0, AlloyFurnaceAutoRules.room(empty, 0, "ender_pearl", 0));
    }

    @Test
    void roomRespectsDifferentKindAndBounds() {
        FakeView view = new FakeView().put(3, "iron", 40);
        assertEquals(24, AlloyFurnaceAutoRules.room(view, 3, "iron", 64));
        assertEquals(0, AlloyFurnaceAutoRules.room(view, 3, "gold", 64));
        assertEquals(0, AlloyFurnaceAutoRules.room(view, -1, "iron", 64));
        assertEquals(0, AlloyFurnaceAutoRules.room(view, 14, "iron", 64));
        assertTrue(AlloyFurnaceAutoRules.canAccept(view, 3, "iron", 64));
        assertFalse(AlloyFurnaceAutoRules.canAccept(view, 3, "gold", 64));
    }

    @Test
    void matchesFilterRejectsNullIncomingAndOutOfRangeGrid() {
        FakeView view = new FakeView().filter(0, "iron");
        assertTrue(AlloyFurnaceAutoRules.matchesFilter(view, 0, "iron"));
        assertFalse(AlloyFurnaceAutoRules.matchesFilter(view, 0, null));
        assertFalse(AlloyFurnaceAutoRules.matchesFilter(view, -1, "iron"));
        assertFalse(AlloyFurnaceAutoRules.matchesFilter(view, GRID, "iron"));
    }

    @Test
    void gridGeometryMatchesGuiSlots() {
        assertEquals(30, AlloyFurnaceAutoRules.gridLocalX(0));
        assertEquals(17, AlloyFurnaceAutoRules.gridLocalY(0));
        assertEquals(48, AlloyFurnaceAutoRules.gridLocalX(1));
        assertEquals(17, AlloyFurnaceAutoRules.gridLocalY(1));
        assertEquals(66, AlloyFurnaceAutoRules.gridLocalX(2));
        assertEquals(66, AlloyFurnaceAutoRules.gridLocalX(8));
        assertEquals(53, AlloyFurnaceAutoRules.gridLocalY(8));
        for (int grid = 0; grid < GRID; grid++) {
            assertTrue(AlloyFurnaceAutoRules.isGridSlot(grid));
            assertEquals(AlloyFurnaceAutoRules.GRID_ORIGIN_X + AlloyFurnaceAutoRules.SLOT_PITCH * (grid % 3),
                    AlloyFurnaceAutoRules.gridLocalX(grid));
            assertEquals(AlloyFurnaceAutoRules.GRID_ORIGIN_Y + AlloyFurnaceAutoRules.SLOT_PITCH * (grid / 3),
                    AlloyFurnaceAutoRules.gridLocalY(grid));
        }
        assertFalse(AlloyFurnaceAutoRules.isGridSlot(AlloyFurnaceAutoRules.FUEL_SLOT));
        assertTrue(AlloyFurnaceAutoRules.isOutputSlot(11));
        assertTrue(AlloyFurnaceAutoRules.isOutputSlot(13));
        assertFalse(AlloyFurnaceAutoRules.isOutputSlot(10));
    }

    @Test
    void nbtAndLangKeyConstants() {
        for (String tag : new String[] {
                AlloyFurnaceAutoRules.TAG_AUTO_MODE,
                AlloyFurnaceAutoRules.TAG_STOP_PENDING,
                AlloyFurnaceAutoRules.TAG_STOPPED,
                AlloyFurnaceAutoRules.TAG_PAUSED_LIT_TICKS,
                AlloyFurnaceAutoRules.TAG_PAUSED_TOTAL_LIT_TICKS,
                AlloyFurnaceAutoRules.TAG_RR_START,
                AlloyFurnaceAutoRules.TAG_FILTERS}) {
            assertTrue(tag.startsWith("dimblend_"), "NBT key must be dimblend_ prefixed: " + tag);
        }
        assertEquals("container.eternal_starlight.alloy_furnace.auto", AlloyFurnaceAutoRules.TITLE_KEY);
        assertEquals(0, AlloyFurnaceAutoRules.BUTTON_ID_AUTO_MODE);
        assertEquals(147, AlloyFurnaceAutoRules.AUTO_BUTTON_OFFSET_X);
        assertEquals(4, AlloyFurnaceAutoRules.AUTO_BUTTON_OFFSET_Y);
        assertEquals(25, AlloyFurnaceAutoRules.AUTO_BUTTON_WIDTH);
        assertEquals(22, AlloyFurnaceAutoRules.AUTO_BUTTON_HEIGHT);
    }

    // ------------------------------------------------------------------ face mapping

    @Test
    void slotsForFaceAutoOnMapping() {
        assertArrayEquals(new int[] {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13},
                AlloyFurnaceAutoService.slotsForFace(null, true));
        assertArrayEquals(new int[] {11, 12, 13}, AlloyFurnaceAutoService.slotsForFace(Direction.DOWN, true));
        int[] expected = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 13};
        for (Direction side : new Direction[] {
                Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            assertArrayEquals(expected, AlloyFurnaceAutoService.slotsForFace(side, true), "side " + side);
        }
    }

    @Test
    void slotsForFaceAutoOffMapping() {
        assertArrayEquals(new int[] {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13},
                AlloyFurnaceAutoService.slotsForFace(null, false));
        assertArrayEquals(new int[] {11, 12, 13}, AlloyFurnaceAutoService.slotsForFace(Direction.DOWN, false));
        assertArrayEquals(new int[] {0, 1, 2, 3, 4, 5, 6, 7, 8}, AlloyFurnaceAutoService.slotsForFace(Direction.UP, false));
        int[] horizontal = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
        for (Direction side : new Direction[] {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            assertArrayEquals(horizontal, AlloyFurnaceAutoService.slotsForFace(side, false), "side " + side);
        }
    }

    // ------------------------------------------------------------------ state machine

    private static final class FakeFurnace implements AlloyFurnaceAutoState.Furnace {
        int lit;
        int totalLit;
        int burn;
        int totalBurn;
        int overheat;
        int cooling;
        int totalCooling;
        int coolingEfficiency;
        boolean recipeReady;
        boolean coolant;
        boolean waste;
        // 以下字段只供忠实复刻 ES tick 顺序的 {@link #tick(AlloyFurnaceAutoState)} 使用。
        boolean fuelSlot;
        int fuelItemLitTicks = 100;
        boolean coolantSlot;
        int coolantItemTicks = 100;
        int coolantEfficiency = 3;
        int batchesLeft;
        int completed;
        int visualUpdates;

        @Override
        public int litTicks() {
            return this.lit;
        }

        @Override
        public void setLitTicks(int value) {
            this.lit = value;
        }

        @Override
        public int totalLitTicks() {
            return this.totalLit;
        }

        @Override
        public void setTotalLitTicks(int value) {
            this.totalLit = value;
        }

        @Override
        public int burnTicks() {
            return this.burn;
        }

        @Override
        public int totalBurnTicks() {
            return this.totalBurn;
        }

        @Override
        public int overheatTicks() {
            return this.overheat;
        }

        @Override
        public int coolingTicks() {
            return this.cooling;
        }

        @Override
        public boolean recipeReady() {
            return this.recipeReady;
        }

        @Override
        public boolean hasCoolant() {
            return this.coolant || this.cooling > 0 || this.coolantSlot;
        }

        @Override
        public boolean hasWaste() {
            return this.waste;
        }

        /**
         * 忠实复刻 ES {@code AlloyFurnaceBlockEntity.tick} 的字段更新顺序（按 javap 字节码）：
         * HEAD → lit--/cooling-- → 清 totalLit/冷却 → 点火门(canBurn ordinal 0) → 消耗冷却物 →
         * 进度门(canBurn ordinal 1) → 过热增长 → 过热衰减 → 完工门(canBurn ordinal 2，每 tick 先求值)
         * → 完工体（completed++ / batchesLeft-- / burnTicks=0）→ RETURN。
         */
        void tick(AlloyFurnaceAutoState state) {
            state.onTickHead(this);
            boolean oldLit = this.lit > 0;
            if (this.lit > 0) {
                this.lit--;
            }
            if (this.cooling > 0) {
                this.cooling--;
            }
            if (this.lit <= 0) {
                this.totalLit = 0;
            }
            if (this.cooling <= 0) {
                this.totalCooling = 0;
                this.coolingEfficiency = 0;
            }
            this.recipeReady = this.batchesLeft > 0;
            // 点火门（ordinal 0）：canBurn 先求值，再判 litTicks<=0，再消耗槽 9 燃料
            if (state.filterIgnition(this, this.recipeReady) && this.lit <= 0 && this.fuelSlot) {
                this.fuelSlot = false;
                this.lit = this.fuelItemLitTicks;
                this.totalLit = this.fuelItemLitTicks;
            }
            // 冷却物消耗：仅当已过热且冷却计时耗尽时，消耗槽 10 冷却物
            if (this.overheat > 0 && this.cooling <= 0 && this.coolantSlot) {
                this.coolantSlot = false;
                this.totalCooling = this.coolantItemTicks;
                this.cooling = this.totalCooling;
                this.coolingEfficiency = this.coolantEfficiency;
            }
            // 进度门（ordinal 1）
            int delta = this.lit > 0 && state.filterProgress(this, this.recipeReady) ? 1 : -1;
            this.burn = Math.max(0, Math.min(this.totalBurn, this.burn + delta));
            // 过热增长：tick 1（coolingTicks==0）以及之后每 coolingEfficiency tick（litTicks 整除）
            if (this.lit > 0 && (this.cooling <= 0
                    || (this.coolingEfficiency > 0 && this.lit % this.coolingEfficiency == 0))) {
                this.overheat++;
            }
            // 过热衰减
            if (this.lit <= 0) {
                this.overheat = Math.max(0,
                        this.overheat - (1 + (this.cooling > 0 ? this.coolingEfficiency : 0)));
            }
            // 完工门（ordinal 2）：ES 每 tick 都会先求值 canBurn，再判 burnTicks == totalBurnTicks
            if (state.filterCompletion(this, this.recipeReady) && this.burn == this.totalBurn
                    && this.batchesLeft > 0) {
                this.completed++;
                this.batchesLeft--;
                this.burn = 0;
            }
            state.onTickReturn(this);
            if (oldLit != (this.lit > 0)) {
                this.visualUpdates++;
            }
        }
    }

    private static AlloyFurnaceAutoState enabledState() {
        AlloyFurnaceAutoState state = new AlloyFurnaceAutoState();
        assertTrue(state.tryEnableAutoMode(), "first enable must succeed");
        assertFalse(state.tryEnableAutoMode(), "auto mode is one-way");
        assertTrue(state.isAutoMode());
        return state;
    }

    @Test
    void autoModeIsOneWay() {
        AlloyFurnaceAutoState disabled = new AlloyFurnaceAutoState();
        assertFalse(disabled.isAutoMode());
        assertTrue(disabled.tryEnableAutoMode());
        assertFalse(disabled.tryEnableAutoMode());
        assertTrue(disabled.isAutoMode());
    }

    @Test
    void disabledStateLeavesAllGatesUntouched() {
        AlloyFurnaceAutoState state = new AlloyFurnaceAutoState();
        FakeFurnace furnace = new FakeFurnace();
        furnace.lit = 20;
        furnace.totalLit = 40;
        furnace.overheat = 5;
        state.onTickHead(furnace);
        furnace.overheat = 6;
        furnace.waste = true;
        state.onTickReturn(furnace);
        assertFalse(state.isStopped());
        assertFalse(state.isStopPending());
        assertEquals(0, state.pausedLitTicks());
        assertEquals(20, furnace.lit);
        assertTrue(state.filterIgnition(furnace, true));
        assertFalse(state.filterIgnition(furnace, false));
        assertTrue(state.filterProgress(furnace, true));
        assertFalse(state.filterProgress(furnace, false));
        assertTrue(state.filterCompletion(furnace, true));
        assertFalse(state.filterCompletion(furnace, false));
    }

    @Test
    void missingCoolantBlocksIgnitionButNotProgress() {
        AlloyFurnaceAutoState state = enabledState();
        FakeFurnace furnace = new FakeFurnace();
        furnace.coolant = false;
        assertFalse(state.filterIgnition(furnace, true));
        assertFalse(state.filterIgnition(furnace, false));
        // 中途断冷却时进度门不额外拦截:让 ES 原版过热增长来触发 stopPending
        assertTrue(state.filterProgress(furnace, true));
        assertFalse(state.filterProgress(furnace, false));
    }

    @Test
    void presentCoolantKeepsOriginalIgnitionResult() {
        AlloyFurnaceAutoState state = enabledState();
        FakeFurnace furnace = new FakeFurnace();
        furnace.coolant = true;
        assertTrue(state.filterIgnition(furnace, true));
        assertFalse(state.filterIgnition(furnace, false));
    }

    @Test
    void missingCoolantDoesNotResumePausedFuel() {
        AlloyFurnaceAutoState state = new AlloyFurnaceAutoState();
        state.load(true, false, false, 50, 80, 0);
        FakeFurnace furnace = new FakeFurnace();
        furnace.recipeReady = true;
        furnace.coolant = false;
        state.onTickHead(furnace);
        assertEquals(0, furnace.lit);
        assertEquals(0, furnace.totalLit);
        assertEquals(50, state.pausedLitTicks());
        assertEquals(80, state.pausedTotalLitTicks());

        furnace.coolant = true;
        state.onTickHead(furnace);
        assertEquals(50, furnace.lit);
        assertEquals(80, furnace.totalLit);
        assertEquals(0, state.pausedLitTicks());
        assertEquals(0, state.pausedTotalLitTicks());
    }

    @Test
    void pausedFuelResumesOnlyWhenRecipeReady() {
        AlloyFurnaceAutoState state = new AlloyFurnaceAutoState();
        state.load(true, false, false, 30, 90, 0);
        FakeFurnace furnace = new FakeFurnace();
        furnace.coolant = true;
        furnace.recipeReady = false;
        state.onTickHead(furnace);
        assertEquals(0, furnace.lit);
        assertEquals(30, state.pausedLitTicks());
        assertEquals(90, state.pausedTotalLitTicks());

        furnace.recipeReady = true;
        state.onTickHead(furnace);
        assertEquals(30, furnace.lit);
        assertEquals(90, furnace.totalLit);
        assertEquals(0, state.pausedLitTicks());
        assertEquals(0, state.pausedTotalLitTicks());
    }

    @Test
    void overheatIncrementWhileIdleStopsImmediatelyAndPausesFuel() {
        AlloyFurnaceAutoState state = enabledState();
        FakeFurnace furnace = new FakeFurnace();
        furnace.lit = 20;
        furnace.totalLit = 40;
        furnace.recipeReady = true;
        furnace.coolant = true;
        state.onTickHead(furnace);
        // ES 原版 tick:litTicks--,overheat++
        furnace.lit = 19;
        furnace.overheat = 1;
        state.onTickReturn(furnace);

        assertTrue(state.isStopped());
        assertFalse(state.isStopPending());
        assertEquals(19, state.pausedLitTicks());
        // NB-3：pausedTotalLitTicks 保留炉子本 tick 的 totalLitTicks（40），恢复时火焰进度不会退回 100%
        assertEquals(40, state.pausedTotalLitTicks());
        assertEquals(0, furnace.lit);
        assertEquals(0, furnace.totalLit);
    }

    @Test
    void overheatIncrementDuringSmeltWaitsThenCompletionPausesFuel() {
        AlloyFurnaceAutoState state = enabledState();
        FakeFurnace furnace = new FakeFurnace();
        furnace.lit = 20;
        furnace.totalLit = 40;
        furnace.burn = 5;
        furnace.totalBurn = 100;
        furnace.recipeReady = true;
        furnace.coolant = true;
        state.onTickHead(furnace);
        // ES 原版 tick:litTicks--,burnTicks++(进度门放行),overheat++
        furnace.lit = 19;
        furnace.burn = 6;
        furnace.overheat = 1;
        state.onTickReturn(furnace);

        assertTrue(state.isStopPending(), "overheat growth must arm stopPending");
        assertFalse(state.isStopped(), "must let the in-flight smelt finish first");
        assertTrue(state.filterProgress(furnace, true), "progress gate stays open while finishing");

        // B3：完工门虽每 tick 都求值，但未完工（burnTicks != totalBurnTicks）时绝不能停机，只保持 stopPending
        assertTrue(state.filterCompletion(furnace, true));
        assertFalse(state.isStopped(), "mid-smelt completion gate must not abort smelting");
        assertTrue(state.isStopPending());

        // 走到真正完工那一 tick：先暂停燃料并停机，仍返回 true 让 ES 完工体照常产出/耗料/清 burnTicks
        furnace.burn = furnace.totalBurn;
        assertTrue(state.filterCompletion(furnace, true));
        assertTrue(state.isStopped());
        assertFalse(state.isStopPending());
        assertEquals(19, state.pausedLitTicks());
        assertEquals(40, state.pausedTotalLitTicks());
        assertEquals(0, furnace.lit);
        assertEquals(0, furnace.totalLit);

        // tick RETURN 在已停机时清掉 stopPending 并立即返回
        furnace.burn = 0;
        state.onTickReturn(furnace);
        assertFalse(state.isStopPending());
        assertTrue(state.isStopped());
    }

    @Test
    void wasteDuringSmeltWaitsForCompletionToo() {
        AlloyFurnaceAutoState state = enabledState();
        FakeFurnace furnace = new FakeFurnace();
        furnace.lit = 30;
        furnace.totalLit = 60;
        furnace.burn = 10;
        furnace.totalBurn = 100;
        furnace.recipeReady = true;
        furnace.coolant = true;
        furnace.waste = true;
        state.onTickHead(furnace);
        furnace.lit = 29;
        furnace.burn = 11;
        // 无过热增长,仅废料触发
        state.onTickReturn(furnace);

        assertTrue(state.isStopPending());
        assertFalse(state.isStopped());
        assertTrue(state.filterCompletion(furnace, true));
        assertFalse(state.isStopped(), "waste must not abort an in-flight smelt");
        furnace.burn = furnace.totalBurn;
        assertTrue(state.filterCompletion(furnace, true));
        assertTrue(state.isStopped());
        assertEquals(29, state.pausedLitTicks());
        assertEquals(60, state.pausedTotalLitTicks());
        assertEquals(0, furnace.lit);
        assertEquals(0, furnace.totalLit);
    }

    @Test
    void wasteOrLostRecipeWithNoActiveSmeltStopsImmediately() {
        AlloyFurnaceAutoState state = enabledState();
        FakeFurnace furnace = new FakeFurnace();
        furnace.lit = 15;
        furnace.totalLit = 40;
        furnace.burn = 20;
        furnace.totalBurn = 100;
        furnace.recipeReady = false;
        furnace.coolant = true;
        furnace.waste = true;
        state.onTickHead(furnace);
        furnace.lit = 14;
        furnace.burn = 19;
        state.onTickReturn(furnace);

        // B3：仍有冶炼进度（burnTicks > 0）时只登记 stopPending，绝不中途打断
        assertFalse(state.isStopped(), "must not abort smelting while progress remains");
        assertTrue(state.isStopPending());

        // 配方丢失后 ES 进度每 tick 回落，直到 burnTicks 归零才真正停机
        furnace.lit = 13;
        furnace.burn = 0;
        state.onTickHead(furnace);
        state.onTickReturn(furnace);
        assertTrue(state.isStopped(), "once progress decays to 0 the pending stop must engage");
        assertFalse(state.isStopPending());
        assertEquals(13, state.pausedLitTicks());
        assertEquals(40, state.pausedTotalLitTicks());
        assertEquals(0, furnace.lit);
        assertEquals(0, furnace.totalLit);
    }

    @Test
    void wasteWithNoSmeltStopsImmediately() {
        AlloyFurnaceAutoState state = enabledState();
        FakeFurnace furnace = new FakeFurnace();
        furnace.lit = 12;
        furnace.totalLit = 40;
        furnace.recipeReady = true;
        furnace.coolant = true;
        furnace.waste = true;
        state.onTickHead(furnace);
        furnace.lit = 11;
        state.onTickReturn(furnace);

        assertTrue(state.isStopped());
        assertFalse(state.isStopPending());
        assertEquals(11, state.pausedLitTicks());
        assertEquals(0, furnace.lit);
    }

    @Test
    void stoppedStateForcesAllThreeGatesClosed() {
        AlloyFurnaceAutoState state = enabledState();
        FakeFurnace furnace = new FakeFurnace();
        furnace.lit = 10;
        furnace.recipeReady = true;
        furnace.coolant = true;
        state.enterStopped(furnace);
        assertTrue(state.isStopped());
        assertFalse(state.filterIgnition(furnace, true));
        assertFalse(state.filterProgress(furnace, true));
        assertFalse(state.filterCompletion(furnace, true));
    }

    @Test
    void completionGatePassesWhenNoStopCondition() {
        AlloyFurnaceAutoState state = enabledState();
        FakeFurnace furnace = new FakeFurnace();
        furnace.totalBurn = 20;
        furnace.burn = 5;
        state.onTickHead(furnace);
        // 未完工且无停机条件：放行（返回 true）但不停机
        assertTrue(state.filterCompletion(furnace, true));
        assertFalse(state.isStopped());
        assertFalse(state.filterCompletion(furnace, false));
        // 真正完工且无停机条件：同样放行且不停机
        furnace.burn = furnace.totalBurn;
        assertTrue(state.filterCompletion(furnace, true));
        assertFalse(state.isStopped());
        assertFalse(state.isStopPending());
    }

    @Test
    void stoppedClearsOnlyWhenOverheatZeroAndNoWasteThenResumesFuel() {
        AlloyFurnaceAutoState state = enabledState();
        FakeFurnace furnace = new FakeFurnace();
        furnace.lit = 12;
        furnace.totalLit = 40;
        furnace.overheat = 3;
        furnace.recipeReady = true;
        furnace.coolant = true;
        state.enterStopped(furnace);
        assertTrue(state.isStopped());
        assertEquals(12, state.pausedLitTicks());
        assertEquals(40, state.pausedTotalLitTicks());
        assertEquals(0, furnace.lit);
        assertEquals(0, furnace.totalLit);

        // 还有过热:保持停机,不恢复暂停燃料
        state.onTickHead(furnace);
        assertTrue(state.isStopped());
        assertEquals(0, furnace.lit);
        assertEquals(12, state.pausedLitTicks());

        // 过热归零但仍有废料:仍保持停机
        furnace.overheat = 0;
        furnace.waste = true;
        state.onTickHead(furnace);
        assertTrue(state.isStopped());
        assertEquals(0, furnace.lit);
        state.onTickReturn(furnace);
        assertTrue(state.isStopped());
        assertFalse(state.isStopPending());

        // 过热 0 且废料清空:解除停机,并在有冷却+配方就绪时恢复暂停燃料（totalLit 保留 40）
        furnace.waste = false;
        state.onTickHead(furnace);
        assertFalse(state.isStopped());
        assertEquals(12, furnace.lit);
        assertEquals(40, furnace.totalLit);
        assertEquals(0, state.pausedLitTicks());
        assertEquals(0, state.pausedTotalLitTicks());
    }

    @Test
    void enterStoppedPreservesFurnaceTotalLitAndZeroLitKeepsOldPause() {
        AlloyFurnaceAutoState state = new AlloyFurnaceAutoState();
        state.load(true, false, false, 10, 70, 0);
        FakeFurnace furnace = new FakeFurnace();
        furnace.lit = 25;
        furnace.totalLit = 30;
        state.enterStopped(furnace);
        assertEquals(25, state.pausedLitTicks());
        // NB-3：pausedTotalLitTicks = max(furnace.totalLitTicks(), pausedLitTicks) = max(30, 25)
        assertEquals(30, state.pausedTotalLitTicks());
        assertEquals(0, furnace.lit);
        assertEquals(0, furnace.totalLit);

        // litTicks 为 0 时进入停机不得覆盖已有的暂停燃料
        state.load(true, false, false, 25, 70, 0);
        furnace.lit = 0;
        furnace.totalLit = 0;
        state.enterStopped(furnace);
        assertEquals(25, state.pausedLitTicks());
        assertEquals(70, state.pausedTotalLitTicks());
    }

    @Test
    void loadNormalizesAndClampsPersistedFields() {
        AlloyFurnaceAutoState state = new AlloyFurnaceAutoState();
        state.load(true, true, true, -5, -10, 20);
        assertTrue(state.isAutoMode());
        assertTrue(state.isStopPending());
        assertTrue(state.isStopped());
        assertEquals(0, state.pausedLitTicks());
        assertEquals(0, state.pausedTotalLitTicks());
        assertEquals(2, state.rrStart());

        state.load(true, false, false, 30, 10, -1);
        assertEquals(30, state.pausedLitTicks());
        assertEquals(30, state.pausedTotalLitTicks());
        assertEquals(8, state.rrStart());

        state.setRrStart(11);
        assertEquals(2, state.rrStart());
        state.setRrStart(-4);
        assertEquals(5, state.rrStart());
    }

    // ------------------------------------------------------------------ B3 regressions (faithful ES tick harness)

    private static FakeFurnace newTwoBatchFurnace(int coolantTicks, int efficiency) {
        FakeFurnace furnace = new FakeFurnace();
        furnace.totalBurn = 20;
        furnace.batchesLeft = 2;
        furnace.fuelSlot = true;
        furnace.fuelItemLitTicks = 100;
        furnace.coolantSlot = true;
        furnace.coolantItemTicks = coolantTicks;
        furnace.coolantEfficiency = efficiency;
        return furnace;
    }

    @Test
    void multiBatchSmeltWithCoolingEfficiencyThreeFinishesEachBatchWithoutMidSmeltAbort() {
        AlloyFurnaceAutoState state = enabledState();
        FakeFurnace furnace = newTwoBatchFurnace(100, 3);
        for (int tick = 1; tick <= 19; tick++) {
            furnace.tick(state);
            assertEquals(0, furnace.completed, "batch 1 must not be aborted at tick " + tick);
            assertFalse(state.isStopped(), "must not stop mid-smelt at tick " + tick);
            assertEquals(tick, furnace.burn, "progress must advance every tick (tick " + tick + ")");
        }
        furnace.tick(state); // tick 20: completion tick
        assertEquals(1, furnace.completed, "batch 1 must finish exactly at tick 20");
        assertEquals(1, furnace.batchesLeft);
        assertTrue(state.isStopped(), "overheat protection must engage on the completion tick");
        assertTrue(state.pausedLitTicks() > 0, "remaining fuel must be paused on completion");
        assertEquals(100, state.pausedTotalLitTicks(), "flame total must be preserved for resume");
        assertEquals(0, furnace.lit);
        assertEquals(0, furnace.totalLit);
        assertEquals(0, furnace.burn, "completion body resets burnTicks");

        boolean sawOverheatZero = false;
        boolean sawResumedFuel = false;
        int guard = 0;
        while (furnace.completed < 2 && guard++ < 200) {
            furnace.tick(state);
            if (furnace.overheat == 0) {
                sawOverheatZero = true;
            }
            if (!state.isStopped() && furnace.lit > 0) {
                sawResumedFuel = true;
            }
        }
        assertTrue(sawOverheatZero, "overheatTicks must cool down to 0 while stopped");
        assertTrue(sawResumedFuel, "paused fuel must resume once cooldown completes");
        assertEquals(2, furnace.completed, "batch 2 must complete after resume");
        assertEquals(0, furnace.batchesLeft);
    }

    @Test
    void wasteInsertedMidSmeltLetsCurrentBatchFinishThenStopsUntilWasteRemoved() {
        AlloyFurnaceAutoState state = enabledState();
        FakeFurnace furnace = newTwoBatchFurnace(500, 1000);
        // 预先铺满冷却计时并让效率大到 lit 不会整除，使这轮没有过热增长，只考察废料
        furnace.coolantSlot = false;
        furnace.cooling = 500;
        furnace.totalCooling = 500;
        furnace.coolingEfficiency = 1000;
        for (int tick = 1; tick <= 9; tick++) {
            furnace.tick(state);
            assertEquals(0, furnace.completed);
            assertFalse(state.isStopped());
        }
        furnace.waste = true; // tick 10 前插入废料
        for (int tick = 10; tick <= 19; tick++) {
            furnace.tick(state);
            assertEquals(0, furnace.completed, "waste must not abort batch 1 mid-smelt (tick " + tick + ")");
            assertFalse(state.isStopped(), "waste must only arm stopPending mid-smelt");
            assertTrue(state.isStopPending());
        }
        furnace.tick(state); // tick 20
        assertEquals(1, furnace.completed, "batch 1 must still finish on tick 20");
        assertEquals(1, furnace.batchesLeft);
        assertTrue(state.isStopped(), "must stop right after the in-flight batch completes");
        assertTrue(state.pausedLitTicks() > 0);

        for (int i = 0; i < 5; i++) {
            furnace.tick(state);
            assertTrue(state.isStopped(), "must stay stopped while waste remains");
            assertEquals(1, furnace.completed);
            assertEquals(0, furnace.lit);
        }

        furnace.waste = false;
        furnace.tick(state);
        assertFalse(state.isStopped(), "removing waste must clear the stopped state");
        assertTrue(furnace.lit > 0, "paused fuel must resume after waste is removed");
        int guard = 0;
        while (furnace.completed < 2 && guard++ < 100) {
            furnace.tick(state);
        }
        assertEquals(2, furnace.completed, "batch 2 must complete after waste is removed");
    }

    @Test
    void zeroTotalBurnTicksIsNeverTreatedAsCompletion() {
        AlloyFurnaceAutoState state = enabledState();
        FakeFurnace furnace = new FakeFurnace();
        furnace.totalBurn = 0;
        furnace.burn = 0;
        furnace.recipeReady = true;
        furnace.coolant = true;
        state.onTickHead(furnace);
        assertFalse(state.filterCompletion(furnace, true),
                "totalBurnTicks == 0 must never be treated as a completed smelt");
        assertFalse(state.isStopped());

        FakeFurnace ticking = new FakeFurnace();
        ticking.totalBurn = 0;
        ticking.batchesLeft = 1;
        ticking.fuelSlot = true;
        ticking.fuelItemLitTicks = 100;
        ticking.cooling = 500;
        ticking.coolingEfficiency = 1000;
        ticking.totalCooling = 500;
        for (int i = 0; i < 5; i++) {
            ticking.tick(state);
        }
        assertEquals(0, ticking.completed, "zero-length recipe must not trigger a free smelt");
        assertEquals(1, ticking.batchesLeft);
    }

    @Test
    void idleWithoutOverheatOrWasteNeverStopsOrWastesPausedFuel() {
        AlloyFurnaceAutoState state = new AlloyFurnaceAutoState();
        state.load(true, false, false, 40, 60, 0);
        FakeFurnace furnace = new FakeFurnace();
        furnace.coolant = true;
        furnace.recipeReady = false;
        for (int tick = 0; tick < 5; tick++) {
            state.onTickHead(furnace);
            state.onTickReturn(furnace);
        }
        assertFalse(state.isStopped());
        assertFalse(state.isStopPending());
        assertEquals(0, furnace.lit);
        assertEquals(40, state.pausedLitTicks());
        assertEquals(60, state.pausedTotalLitTicks());
    }

    @Test
    void coolingBlueFuelProgressKeepsPausedPercentageOnlyWhenAutoStoppedWithPausedFuel() {
        assertEquals(0.0F, AlloyFurnaceAutoRules.coolingBlueFuelProgress(false, true, 40, 60), 1e-6F,
                "manual mode never draws blue");
        assertEquals(0.0F, AlloyFurnaceAutoRules.coolingBlueFuelProgress(true, false, 40, 60), 1e-6F,
                "auto mode without stopped keeps the vanilla orange bar");
        assertEquals(0.0F, AlloyFurnaceAutoRules.coolingBlueFuelProgress(true, true, 0, 0), 1e-6F,
                "stopped without paused fuel has nothing to tint");
        assertEquals(0.0F, AlloyFurnaceAutoRules.coolingBlueFuelProgress(true, true, 40, 0), 1e-6F,
                "zero total must not divide by zero");
        assertEquals(40.0F / 60.0F, AlloyFurnaceAutoRules.coolingBlueFuelProgress(true, true, 40, 60), 1e-6F,
                "stopped keeps the pre-stop percentage");
        assertEquals(1.0F, AlloyFurnaceAutoRules.coolingBlueFuelProgress(true, true, 70, 60), 1e-6F,
                "ratio is clamped to 1");

        // 状态机联动：进入停机后暂停槽里的燃料百分比直接驱动蓝条进度。
        AlloyFurnaceAutoState state = enabledState();
        FakeFurnace furnace = new FakeFurnace();
        furnace.coolant = true;
        furnace.recipeReady = true;
        furnace.lit = 40;
        furnace.totalLit = 60;
        state.enterStopped(furnace);
        assertTrue(state.isStopped());
        assertEquals(40.0F / 60.0F, AlloyFurnaceAutoRules.coolingBlueFuelProgress(state.isAutoMode(),
                state.isStopped(), state.pausedLitTicks(), state.pausedTotalLitTicks()), 1e-6F);
        assertTrue(AlloyFurnaceAutoRules.coolingBlueFuelProgress(state.isAutoMode(), state.isStopped(),
                state.pausedLitTicks(), state.pausedTotalLitTicks()) > 0.0F,
                "auto + stopped + paused fuel must produce a blue bar progress");
    }
}