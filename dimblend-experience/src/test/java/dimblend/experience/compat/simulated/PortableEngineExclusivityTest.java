package dimblend.experience.compat.simulated;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F2 同类识别与“物理转向架整网全毁”判定（纯函数，不启动游戏、不碰注册表）。
 *
 * <p>注册表明细以 bundled jar 实测为准：16 色
 * {@code simulated:<color>_portable_engine}（blockstates/models/loot/lang 全只有
 * 带颜色版本），裸 {@code simulated:portable_engine} 是 BlockEntityType id、
 * 不是方块——识别以后缀为准恰好容下 16 色、排除裸名与其他 simulated 方块。</p>
 *
 * <p>物理转向架只有 {@code simurail:physics_bogey} 一个方块 id（{@code inverted}
 * 是方块状态、样式/轨距是同一方块的选项），故按注册表名精确比对。</p>
 *
 * <p>后半段是投影掉落路径的燃料搬运（{@link PortableEngineFuelDrop}）：Sable 载具上的
 * 引擎自毁时，燃料必须从 BE 的 {@code inventory} 取进掉落表，而不是被
 * {@code Clearable.tryClear} 抹掉（P1 审计）。这一段要真 {@link ItemStack}，故
 * {@code Bootstrap.bootStrap()} 起最小注册表——同 {@code WaterBoundaryTest} 的口径。</p>
 */
class PortableEngineExclusivityTest {

    @BeforeAll
    static void bootMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void matchesAllSixteenDyedEngines() {
        for (String color : new String[]{"white", "orange", "magenta", "light_blue", "yellow", "lime",
                "pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"}) {
            assertTrue(PortableEngineExclusivity.isPortableEngineId("simulated", color + "_portable_engine"),
                    "漏识别: " + color);
        }
    }

    @Test
    void rejectsBareIdAssemblerAndAssembly() {
        // 裸 portable_engine（BET id）、physics_assembler、engine_assembly 都不是 16 色引擎
        assertFalse(PortableEngineExclusivity.isPortableEngineId("simulated", "portable_engine"));
        assertFalse(PortableEngineExclusivity.isPortableEngineId("simulated", "physics_assembler"));
        assertFalse(PortableEngineExclusivity.isPortableEngineId("simulated", "engine_assembly"));
        // 其他命名空间同名路径也不中
        assertFalse(PortableEngineExclusivity.isPortableEngineId("create", "red_portable_engine"));
        assertFalse(PortableEngineExclusivity.isPortableEngineId("minecraft", "stone"));
    }

    @Test
    void identifiesPhysicsBogeyByRegistryId() {
        assertTrue(PortableEngineExclusivity.isPhysicsBogeyId("simurail", "physics_bogey"));
        // 只认方块 id：样式/轨距/inverted 都是同一方块的属性，注册名不变
        assertFalse(PortableEngineExclusivity.isPhysicsBogeyId("simurail", "automatic_coupler"));
        assertFalse(PortableEngineExclusivity.isPhysicsBogeyId("simurail", "physics_bogey_inverted"));
        // 其他命名空间的同名路径不是物理转向架
        assertFalse(PortableEngineExclusivity.isPhysicsBogeyId("create", "physics_bogey"));
        assertFalse(PortableEngineExclusivity.isPhysicsBogeyId("simulated", "physics_bogey"));
        assertFalse(PortableEngineExclusivity.isPhysicsBogeyId("", ""));
        // 引擎与转向架互不误判
        assertFalse(PortableEngineExclusivity.isPhysicsBogeyId("simulated", "red_portable_engine"));
        assertFalse(PortableEngineExclusivity.isPortableEngineId("simurail", "physics_bogey"));
    }

    @Test
    void wholeNetworkConvergesToOne() {
        // 整网唯一：N≥2 一次收敛只剩 1 台——幸存者之外全拆，幸存者本身不在拆除表里
        assertEquals(List.of("a", "c"), PortableEngineExclusivity.victimsKeepingOne(List.of("a", "b", "c"), 1));
        assertEquals(List.of("b"), PortableEngineExclusivity.victimsKeepingOne(List.of("a", "b"), 0));
        List<Integer> sixteen = IntStream.range(0, 16).boxed().toList();
        List<Integer> victims = PortableEngineExclusivity.victimsKeepingOne(sixteen, 15);
        assertEquals(15, victims.size());
        assertFalse(victims.contains(15));
    }

    @Test
    void singleOrNoEngineIsNeverDestroyed() {
        assertTrue(PortableEngineExclusivity.victimsKeepingOne(List.of("a"), 0).isEmpty());
        assertTrue(PortableEngineExclusivity.victimsKeepingOne(List.<String>of(), 0).isEmpty());
        assertTrue(PortableEngineExclusivity.victimsForComponent(List.<String>of(), true, 0).isEmpty());
        assertTrue(PortableEngineExclusivity.victimsForComponent(List.<String>of(), false, 0).isEmpty());
    }

    @Test
    void physicsBogeyDestroysEvenTheOnlyEngine() {
        // 用户口径：便携引擎所在网络不能有任何物理转向架 → 单台引擎也自毁，不存在幸存者豁免
        assertEquals(List.of("engine"),
                PortableEngineExclusivity.victimsForComponent(List.of("engine"), true, 0));
        assertTrue(PortableEngineExclusivity.victimsForComponent(List.of("engine"), false, 0).isEmpty());
    }

    @Test
    void physicsBogeyDestroysEveryEngineInTheComponent() {
        // 3 台 + 转向架：全 3 台都毁（连“随机留一台”都不留）
        assertEquals(List.of("a", "b", "c"),
                PortableEngineExclusivity.victimsForComponent(List.of("a", "b", "c"), true, 1));
        // 结果是与入参解耦的快照：结算时边拆边迭代不会因入参变化而错位
        List<String> engines = new ArrayList<>(List.of("a", "b"));
        List<String> victims = PortableEngineExclusivity.victimsForComponent(engines, true, 0);
        engines.clear();
        assertEquals(List.of("a", "b"), victims);
    }

    @Test
    void withoutPhysicsBogeyOnlyOneEngineSurvives() {
        // 1 台 + 无转向架：不拆（只有“同网多台”才互斥）
        assertTrue(PortableEngineExclusivity.victimsForComponent(List.of("a"), false, 0).isEmpty());
        // 3 台 + 无转向架：随机留 1 台，其余 2 台拆
        assertEquals(List.of("a", "c"),
                PortableEngineExclusivity.victimsForComponent(List.of("a", "b", "c"), false, 1));
        assertEquals(List.of("b"),
                PortableEngineExclusivity.victimsForComponent(List.of("a", "b"), false, 0));
    }

    @Test
    void intervalConstantDocumentsRemovedPolling() {
        // 8 秒轮询已砍：常量只留文档/换算引用，值恒 160 tick；若将来重加轮询，
        // 此单测会提醒同步更新 PortableEngineExclusivity 的注释与实现
        assertEquals(160, PortableEngineExclusivity.INTERVAL_TICKS);
    }

    // ---- 投影掉落路径的燃料搬运（P1：Sable 载具上自毁的引擎不能丢燃料） ----

    @Test
    void takeStacksCopiesTheFuelStackAndClearsTheSlot() {
        SimpleContainer inventory = new SimpleContainer(1);
        ItemStack fuel = new ItemStack(Items.COAL, 4);
        inventory.setItem(0, fuel);

        List<ItemStack> taken = PortableEngineFuelDrop.takeStacks(inventory);

        assertEquals(1, taken.size());
        assertEquals(Items.COAL, taken.get(0).getItem());
        assertEquals(4, taken.get(0).getCount());
        assertNotSame(fuel, taken.get(0), "取走的是副本：掉落表不能挂在即将被清空的容器栈上");
        assertTrue(inventory.getItem(0).isEmpty(),
                "取走必须清空容器，否则 onRemove 会再在 plot 坐标丢一次（重复且捡不到）");
    }

    @Test
    void takeStacksSkipsEmptySlotsAndToleratesNull() {
        SimpleContainer inventory = new SimpleContainer(3);
        inventory.setItem(2, new ItemStack(Items.COAL, 2));

        List<ItemStack> taken = PortableEngineFuelDrop.takeStacks(inventory);

        assertEquals(1, taken.size(), "空槽不进掉落表");
        assertEquals(2, taken.get(0).getCount());
        assertTrue(PortableEngineFuelDrop.takeStacks(null).isEmpty());
        assertTrue(PortableEngineFuelDrop.takeStacks(new SimpleContainer(0)).isEmpty());
    }

    @Test
    void itemContainerOfReadsTheEngineInventoryField() {
        SimpleContainer inventory = new SimpleContainer(1);
        EngineHolder holder = new EngineHolder();
        holder.inventory = inventory;

        assertSame(inventory, PortableEngineFuelDrop.itemContainerOf(holder),
                "便携引擎的 public inventory 字段必须被认出来（Simulated 1.3.0："
                        + "PortableEngineInventory → SingleSlotContainer → AbstractContainer → Container）");
        assertSame(inventory, PortableEngineFuelDrop.itemContainerOf(inventory),
                "自身实现 Container 的方块实体走通用回退");
        assertNull(PortableEngineFuelDrop.itemContainerOf(null));
        assertNull(PortableEngineFuelDrop.itemContainerOf(new Object()), "没有容器字段就是没有");
    }

    @Test
    void itemContainerOfFallsBackToASingleContainerFieldAndRefusesAmbiguity() {
        SimpleContainer tank = new SimpleContainer(1);
        SingleTank single = new SingleTank();
        single.tank = tank;
        assertSame(tank, PortableEngineFuelDrop.itemContainerOf(single),
                "字段名变了也要能认出唯一的 Container 字段");

        TwoTanks ambiguous = new TwoTanks();
        ambiguous.left = new SimpleContainer(1);
        ambiguous.right = new SimpleContainer(1);
        assertNull(PortableEngineFuelDrop.itemContainerOf(ambiguous),
                "多个候选不猜：宁可少丢，也不要丢错容器");
    }

    @Test
    void withInventoryDropsKeepsLootThenFuelAndLeavesInputsAlone() {
        ItemStack loot = new ItemStack(Items.MINECART);
        List<ItemStack> blockDrops = new ArrayList<>(List.of(loot));
        List<ItemStack> fuel = new ArrayList<>(List.of(new ItemStack(Items.COAL, 4), ItemStack.EMPTY));

        List<ItemStack> drops = PortableEngineFuelDrop.withInventoryDrops(blockDrops, fuel);

        assertEquals(2, drops.size(), "方块 loot 与燃料都要在表里，空栈跳过");
        assertSame(loot, drops.get(0), "方块自身掉落排在前（与原版 destroyBlock 的掉落顺序一致）");
        assertEquals(Items.COAL, drops.get(1).getItem());
        assertEquals(4, drops.get(1).getCount(), "燃料整叠搬走，不按槽位截断");
        assertEquals(1, blockDrops.size());
        assertEquals(2, fuel.size(), "入参不得被改写");
    }

    @Test
    void withInventoryDropsOfNothingIsEmpty() {
        assertTrue(PortableEngineFuelDrop.withInventoryDrops(List.of(), List.of(ItemStack.EMPTY)).isEmpty());
    }

    @Test
    void automatedActorRejectsNullAndFakePlayerOnly() {
        // B7 回归：机械手 FakePlayer 与 null 玩家在燃料操作入口被拒绝，真人放行
        assertTrue(PortableEngineAutomationRules.isAutomatedActor(true, false));
        assertTrue(PortableEngineAutomationRules.isAutomatedActor(false, true));
        assertTrue(PortableEngineAutomationRules.isAutomatedActor(true, true));
        assertFalse(PortableEngineAutomationRules.isAutomatedActor(false, false));
        assertTrue(PortableEngineAutomationRules.isAutomatedPlayer(null));
    }

    /** 便携引擎的替身：只有 public inventory 一个字段（不引 simulated）。 */
    private static final class EngineHolder {
        @SuppressWarnings("unused")
        public Container inventory;
    }

    /** 字段名不是 inventory 的唯一容器字段（走通用字段扫描）。 */
    private static final class SingleTank {
        @SuppressWarnings("unused")
        public SimpleContainer tank;
    }

    /** 两个容器字段：不属于已知契约，必须放弃而不是随便挑一个。 */
    private static final class TwoTanks {
        @SuppressWarnings("unused")
        public SimpleContainer left;
        @SuppressWarnings("unused")
        public SimpleContainer right;
    }
}
