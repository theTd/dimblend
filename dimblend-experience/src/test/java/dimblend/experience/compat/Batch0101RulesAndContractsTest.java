package dimblend.experience.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.advancement.GuideVisibilityContext;
import dimblend.experience.advancement.guide.GuideAdvancementData;
import dimblend.experience.advancement.guide.GuideTriggerRules;
import dimblend.experience.compat.coldsweat.ColdSweatItemCapabilities;
import dimblend.experience.compat.coldsweat.PumpDrivenHvacAccess;
import dimblend.experience.compat.firefightingadd.PipelineTurbineFlowTracker;
import dimblend.experience.compat.firefightingadd.PipelineTurbineFluidRules;
import dimblend.experience.compat.simulated.AnalogTransmissionClampRules;
import dimblend.experience.compat.simurail.TrainCoastingGuideRules;
import dimblend.experience.compat.simurail.TrainDeadmanMath;
import dimblend.experience.compat.tacz.TaczLaserCatRules;
import dimblend.experience.curse.CurseDescriptionRules;
import dimblend.experience.exploration.DepthCurseRules;
import dimblend.experience.exploration.StructureBedGuard;
import dimblend.experience.exploration.VillagerWorkstationReuseRules;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Batch 0101 全量核心规则与数据契约单测（含 R1 审查 B1–B5 回归断言）：
 * <ul>
 *   <li>B1：村民职业砖块复用完整生命周期（3 零经验村民 + 同站防竞争/防截胡/拆装不重抢/死亡不扣他人名额）</li>
 *   <li>B2：TaCZ 激光逗猫棒专用 Goal 规则（持续稳照到达后保持坐姿、移点再追、仅可达路径授成就、不改 orderedToSit）</li>
 *   <li>B3：管道叶轮机零宽限精确刻输液判据（首刻无流即清零、网络重置/换液即刻失效、多分支与循环单缸）</li>
 *   <li>B4：原版末影龙常规击杀与直接 kill()/EndDragonFight 权威路径、排除非原版龙型</li>
 *   <li>B5：列车第 7 行 4 卡在 {@code PlayerAdvancements#award} 权威入口拦截与龙息前后态转换</li>
 * </ul>
 */
class Batch0101RulesAndContractsTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void pipelineTurbineFluidWhitelistAndZeroStaleFlowReconciliation() {
        var defaultPolicy = PipelineTurbineFluidRules.FluidPolicy.WATER_AND_BURNABLE_FUELS;
        // 水与精炼燃料全部放行（含 flowing 变体）
        assertTrue(PipelineTurbineFluidRules.isAllowedFluid("minecraft:water", true, false, false, false, defaultPolicy));
        assertTrue(PipelineTurbineFluidRules.isAllowedFluid("minecraft:flowing_water", true, false, false, false, defaultPolicy));
        assertTrue(PipelineTurbineFluidRules.isAllowedFluid("createdieselgenerators:diesel", false, false, true, false, defaultPolicy));
        assertTrue(PipelineTurbineFluidRules.isAllowedFluid("createdieselgenerators:flowing_biodiesel", false, false, true, false, defaultPolicy));
        assertTrue(PipelineTurbineFluidRules.isAllowedFluid("createdieselgenerators:gasoline", false, false, true, false, defaultPolicy));
        assertTrue(PipelineTurbineFluidRules.isAllowedFluid("createdieselgenerators:ethanol", false, false, true, false, defaultPolicy));
        assertTrue(PipelineTurbineFluidRules.isAllowedFluid("createaddition:bioethanol", false, false, true, false, defaultPolicy));
        assertTrue(PipelineTurbineFluidRules.isAllowedFluid("createpropulsion:turpentine", false, false, false, false, defaultPolicy));
        assertTrue(PipelineTurbineFluidRules.isAllowedFluid("createdieselgenerators:plant_oil", false, false, false, true, defaultPolicy));
        assertTrue(PipelineTurbineFluidRules.isAllowedFluid("createaddition:seed_oil", false, false, false, true, defaultPolicy));

        // 严格排除高粘度与多杂质流体（即使被误标 tag 也不得放行）
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("createdieselgenerators:crude_oil", false, false, true, false, defaultPolicy));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("minecraft:lava", false, true, true, false, defaultPolicy));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("create_dragons_plus:red_dye", false, false, false, false, defaultPolicy));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("some_mod:white_cement", false, false, false, false, defaultPolicy));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("voidscape:voidic_source", false, false, false, false, defaultPolicy));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("create:chocolate", false, false, false, false, defaultPolicy));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("create:honey", false, false, false, false, defaultPolicy));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("fluid:quicksand_fluid", false, false, false, false, defaultPolicy));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("fluid:powder_snow", false, false, false, false, defaultPolicy));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("fluid:slime_fluid", false, false, false, false, defaultPolicy));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("sophisticatedcore:experience", false, false, false, false, defaultPolicy));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("creatorsword:ominous_essence", false, false, false, false, defaultPolicy));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("createpropulsion:oxidizer", false, false, false, false, defaultPolicy));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("create:tea", false, false, false, false, defaultPolicy));

        // Q1 定稿（2027-01-01）：默认策略锁定为仅水 + 轻质精炼燃料（排除植物油/种子油）
        assertEquals(PipelineTurbineFluidRules.FluidPolicy.WATER_AND_LIGHT_REFINED_ONLY,
                PipelineTurbineFluidRules.POLICY);
        var activePolicy = PipelineTurbineFluidRules.POLICY;
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("createdieselgenerators:plant_oil", false, false, false, true, activePolicy));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("createaddition:seed_oil", false, false, false, true, activePolicy));
        assertTrue(PipelineTurbineFluidRules.isAllowedFluid("createdieselgenerators:diesel", false, false, true, false, activePolicy));
        assertTrue(PipelineTurbineFluidRules.isAllowedFluid("minecraft:water", true, false, false, false, activePolicy));

        // Q1 备选 C：放行稀薄清液与推进器氧化剂，仍拦原油/混凝土/染料/晶体
        var thinToo = PipelineTurbineFluidRules.FluidPolicy.WATER_FUELS_AND_THIN_LIQUIDS;
        assertTrue(PipelineTurbineFluidRules.isAllowedFluid("create:tea", false, false, false, false, thinToo));
        assertTrue(PipelineTurbineFluidRules.isAllowedFluid("createpropulsion:oxidizer", false, false, false, false, thinToo));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("createdieselgenerators:crude_oil", false, false, true, false, thinToo));
        assertFalse(PipelineTurbineFluidRules.isAllowedFluid("voidscape:voidic_source", false, false, false, false, thinToo));

        // B3 回归：无 5-tick 宽限；BE tick 仅容忍同刻/上一刻且受本刻失效立即阻断；刻尾严格零宽限
        // 1) 同刻刚输液 → BE 期与刻尾均活跃
        assertTrue(PipelineTurbineFlowTracker.isActiveForBlockEntityRead(100L, 100L, Long.MIN_VALUE));
        assertTrue(PipelineTurbineFlowTracker.isActiveAtTickEnd(100L, 100L));
        // 2) 叶轮机先于源头管道 tick（last=99, now=100，尚未失效）→ BE 期暂放行；若本刻无流则刻尾立刻判停
        assertTrue(PipelineTurbineFlowTracker.isActiveForBlockEntityRead(100L, 99L, Long.MIN_VALUE));
        assertFalse(PipelineTurbineFlowTracker.isActiveAtTickEnd(100L, 99L),
                "first no-transfer tick must reconcile to zero at tick end");
        // 3) 源头管道先于叶轮机 tick 且本刻缸满/换液/reset 失效（invalidated=100, last=99）→ BE 期立刻判停
        assertFalse(PipelineTurbineFlowTracker.isActiveForBlockEntityRead(100L, 99L, 100L),
                "explicit invalidation on current tick must block immediately");
        // 4) 同刻另一网络仍输液（last=100, invalidated=100）→ 以本刻真实输液为准
        assertTrue(PipelineTurbineFlowTracker.isActiveForBlockEntityRead(100L, 100L, 100L));
        // 5) 超过 1 刻（例如旧的 2..5 刻宽限）一律禁止
        assertFalse(PipelineTurbineFlowTracker.isActiveForBlockEntityRead(102L, 100L, Long.MIN_VALUE));
        assertFalse(PipelineTurbineFlowTracker.isActiveForBlockEntityRead(105L, 100L, Long.MIN_VALUE));
        assertFalse(PipelineTurbineFlowTracker.isActiveForBlockEntityRead(99L, 100L, Long.MIN_VALUE));
        assertFalse(PipelineTurbineFlowTracker.isActiveForBlockEntityRead(100L, Long.MIN_VALUE, Long.MIN_VALUE));
        assertFalse(PipelineTurbineFlowTracker.isActiveAtTickEnd(100L, Long.MIN_VALUE));
    }

    @Test
    void boilerAndIceboxSixSidedLogisticsWorksOnAllSixFacesAndPreservesPumpLock() {
        StubSixSidedMachine normal = new StubSixSidedMachine(false);
        for (Direction face : Direction.values()) {
            var handler = new ColdSweatItemCapabilities.ColdSweatSidedItemHandler(normal, face);
            assertEquals(10, handler.getSlots(), "normal mode exposes all 10 slots on " + face);
            assertTrue(handler.isItemValid(0, new ItemStack(Items.COAL)), "fuel accepted on " + face);
            assertTrue(handler.isItemValid(1, new ItemStack(Items.GLASS_BOTTLE)), "item accepted on " + face);
        }
        var upHandler = new ColdSweatItemCapabilities.ColdSweatSidedItemHandler(normal, Direction.UP);
        assertTrue(upHandler.insertItem(0, new ItemStack(Items.COAL, 2), false).isEmpty());
        assertEquals(2, normal.getItem(0).getCount());
        assertTrue(upHandler.extractItem(0, 1, false).isEmpty(), "fuel slot still non-extractable");
        assertTrue(upHandler.insertItem(1, new ItemStack(Items.GLASS_BOTTLE, 3), false).isEmpty());
        assertEquals(1, upHandler.extractItem(1, 1, false).getCount());

        StubSixSidedMachine pumpDriven = new StubSixSidedMachine(true);
        pumpDriven.setItem(1, new ItemStack(Items.GLASS_BOTTLE, 1));
        for (Direction face : Direction.values()) {
            var handler = new ColdSweatItemCapabilities.ColdSweatSidedItemHandler(pumpDriven, face);
            assertEquals(1, handler.getSlots(), "pump-driven mode exposes fuel slot 0 on " + face);
            assertTrue(handler.isItemValid(0, new ItemStack(Items.COAL)));
            assertTrue(handler.extractItem(0, 1, false).isEmpty());
        }
        assertEquals(1, pumpDriven.getItem(1).getCount(), "item slot stays untouched in pump-driven mode");
    }

    @Test
    void analogTransmissionClampsOverspeedCleanlyWithoutExceedingMaxSpeed() {
        assertEquals(2.0f, AnalogTransmissionClampRules.clampModifier(64.0f, 2.0f, 256), 1e-6f);
        assertEquals(1.0f, AnalogTransmissionClampRules.clampModifier(-128.0f, 1.0f, 256), 1e-6f);

        float mod1 = AnalogTransmissionClampRules.clampModifier(32.0f, 16.0f, 256);
        assertEquals(8.0f, mod1, 1e-6f);
        assertEquals(256.0f, 32.0f * mod1, 1e-4f);

        float modNeg = AnalogTransmissionClampRules.clampModifier(-64.0f, 8.0f, 256);
        assertEquals(4.0f, modNeg, 1e-6f);
        assertEquals(-256.0f, -64.0f * modNeg, 1e-4f);

        for (int speed : new int[] { 17, 37, 49, 73, 113, 199, 255 }) {
            float m = AnalogTransmissionClampRules.clampModifier(speed, 16.0f, 256);
            assertTrue(Math.abs(speed * m) <= 256.0f, "must never exceed 256 for speed=" + speed);
            assertTrue(Math.abs(speed * m) >= 255.999f, "must stay tightly clamped at 256 for speed=" + speed);
        }

        assertEquals(4.0f, AnalogTransmissionClampRules.clampModifier(0.0f, 4.0f, 256), 1e-6f);
        assertEquals(0.0f, AnalogTransmissionClampRules.clampModifier(Float.NaN, 4.0f, 256), 1e-6f);
    }

    @Test
    void depthCurseFirstDragonKillCoversVanillaDirectKillAndExcludesNonVanillaSubtypes() {
        // 未杀龙：tier 0/1/2/3 全部原样生效
        assertEquals(0, DepthCurseRules.effectiveCurseTier(0, false));
        assertEquals(1, DepthCurseRules.effectiveCurseTier(1, false));
        assertEquals(2, DepthCurseRules.effectiveCurseTier(2, false));

        // 首杀末影龙后：tier 1（256..511 格）跳过为 0，tier 2（512..767 格）吃第一档 -25%（tier 1）
        assertEquals(0, DepthCurseRules.effectiveCurseTier(0, true));
        assertEquals(0, DepthCurseRules.effectiveCurseTier(1, true));
        assertEquals(1, DepthCurseRules.effectiveCurseTier(2, true));
        assertEquals(2, DepthCurseRules.effectiveCurseTier(3, true));

        // 通知条件：首杀后跨过 256 格（effective 0→0）不弹扣血提示；跨过 512 格（0→1）才弹
        assertFalse(DepthCurseRules.shouldNotifyPenaltyIncrease(0, 0));
        assertTrue(DepthCurseRules.shouldNotifyPenaltyIncrease(0, 1));
        assertTrue(DepthCurseRules.shouldNotifyRecovery(1, 0));
        assertFalse(DepthCurseRules.shouldNotifyRecovery(0, 0));

        // Q2 世界共享 vs 个人口径
        assertTrue(DepthCurseRules.shouldSkipFirstPenalty(true, false, DepthCurseRules.FirstKillScope.WORLD_SHARED));
        assertFalse(DepthCurseRules.shouldSkipFirstPenalty(true, false, DepthCurseRules.FirstKillScope.PER_PLAYER));
        assertTrue(DepthCurseRules.shouldSkipFirstPenalty(false, true, DepthCurseRules.FirstKillScope.PER_PLAYER));

        // B4 回归：原版末影龙身份校验与 EndDragonFight 权威胜利转换
        assertTrue(DepthCurseRules.isVanillaEnderDragonType(EntityType.ENDER_DRAGON));
        assertFalse(DepthCurseRules.isVanillaEnderDragonType(EntityType.WITHER));
        assertFalse(DepthCurseRules.isVanillaEnderDragonType(null));
        assertTrue(DepthCurseRules.shouldSettleVanillaDragonFightVictory(true, true, true));
        assertFalse(DepthCurseRules.shouldSettleVanillaDragonFightVictory(false, true, true),
                "non-vanilla dragon subtype must not trigger vanilla fight settlement");
        assertFalse(DepthCurseRules.shouldSettleVanillaDragonFightVictory(true, false, true),
                "mismatched dragon UUID must not settle fight");
        assertFalse(DepthCurseRules.shouldSettleVanillaDragonFightVictory(true, true, false),
                "fight not marked killed must not settle");
    }

    @Test
    void curseDescriptionsAndSewingTableJeiAndGuide10LangAndMixinContractsMatchSpec() throws Exception {
        JsonObject zhCn = readJson("assets/dimblend_experience/lang/zh_cn.json");
        JsonObject zhTw = readJson("assets/dimblend_experience/lang/zh_tw.json");
        JsonObject enUs = readJson("assets/dimblend_experience/lang/en_us.json");

        // Item #7：诅咒改版描述
        assertEquals("从盔甲栏移除会承受诅咒", zhCn.get(CurseDescriptionRules.BINDING_DESC_KEY).getAsString());
        assertEquals("从盔甲栏移除会承受诅咒", zhCn.get(CurseDescriptionRules.BINDING_DESCRIPTION_KEY).getAsString());
        assertEquals("随时可能突然消失", zhCn.get(CurseDescriptionRules.VANISHING_DESC_KEY).getAsString());
        assertEquals("随时可能突然消失", zhCn.get(CurseDescriptionRules.VANISHING_DESCRIPTION_KEY).getAsString());
        assertFalse(enUs.get(CurseDescriptionRules.BINDING_DESC_KEY).getAsString().isBlank());
        assertFalse(enUs.get(CurseDescriptionRules.VANISHING_DESC_KEY).getAsString().isBlank());

        assertTrue(CurseDescriptionRules.shouldAppendTooltip(false, false, false,
                CurseDescriptionRules.DisplayMode.ALWAYS_ON_BOOK_AND_GEAR));
        assertFalse(CurseDescriptionRules.shouldAppendTooltip(true, true, true,
                CurseDescriptionRules.DisplayMode.ALWAYS_ON_BOOK_AND_GEAR));
        assertFalse(CurseDescriptionRules.shouldAppendTooltip(false, false, false,
                CurseDescriptionRules.DisplayMode.SHIFT_TO_SHOW));
        assertTrue(CurseDescriptionRules.shouldAppendTooltip(false, false, true,
                CurseDescriptionRules.DisplayMode.SHIFT_TO_SHOW));
        assertTrue(CurseDescriptionRules.shouldAppendTooltip(false, true, false,
                CurseDescriptionRules.DisplayMode.BOOKS_ONLY));
        assertFalse(CurseDescriptionRules.shouldAppendTooltip(false, false, false,
                CurseDescriptionRules.DisplayMode.BOOKS_ONLY));

        // Item #12（Batch 0101b 升级为柴油机风格隔热材料 JEI 列表）：标题/移除/提示三语齐全
        for (String key : List.of(
                dimblend.experience.compat.jei.ColdSweatSewingJeiFormatting.TITLE_KEY,
                dimblend.experience.compat.jei.ColdSweatSewingJeiFormatting.REMOVE_SHORT_KEY,
                dimblend.experience.compat.jei.ColdSweatSewingJeiFormatting.TOOLTIP_APPLY_KEY,
                dimblend.experience.compat.jei.ColdSweatSewingJeiFormatting.TOOLTIP_REMOVE_KEY)) {
            assertTrue(zhCn.has(key) && !zhCn.get(key).getAsString().isBlank(), "missing zh_cn: " + key);
            assertTrue(zhTw.has(key) && !zhTw.get(key).getAsString().isBlank(), "missing zh_tw: " + key);
            assertTrue(enUs.has(key) && !enUs.get(key).getAsString().isBlank(), "missing en_us: " + key);
        }

        // Item #13：DBL 成就「逗猫棒」文案与米利泰克小型激光指示器图标
        assertEquals("逗猫棒", zhCn.get("advancement.dimblend_experience.dbl.cat_teaser.title").getAsString());
        assertEquals("可爱捏", zhCn.get("advancement.dimblend_experience.dbl.cat_teaser.desc").getAsString());
        JsonObject catTeaser = readJson("data/dimblend_experience/advancement/dbl/cat_teaser.json");
        JsonObject icon = catTeaser.getAsJsonObject("display").getAsJsonObject("icon");
        assertEquals("tacz:attachment", icon.get("id").getAsString());
        assertEquals("tacz:laser_compact",
                icon.getAsJsonObject("components").getAsJsonObject("minecraft:custom_data")
                        .get("AttachmentId").getAsString());
        assertTrue(DblAdvancements.ALL_CHILDREN.contains(DblAdvancements.CAT_TEASER));

        // Achievement Guide (10) 精确中文文案校验
        assertEquals("远行限制II", zhCn.get("advancement.dimblend_experience.guide.survival.travel_limit_2.title").getAsString());
        assertEquals("你证明了你的强大", zhCn.get("advancement.dimblend_experience.guide.survival.travel_limit_2.desc").getAsString());
        assertEquals("龙息", zhCn.get("advancement.dimblend_experience.guide.threats.end_ender_brake.title").getAsString());
        assertEquals("？？？ 玩不起了是吧！", zhCn.get("advancement.dimblend_experience.guide.threats.end_ender_brake.desc").getAsString());
        assertEquals("手边的刹车", zhCn.get("advancement.dimblend_experience.guide.train.handy_brake.title").getAsString());
        assertEquals("也许我该让刹车触手可及 以应对突发情况", zhCn.get("advancement.dimblend_experience.guide.train.handy_brake.desc").getAsString());
        assertEquals("可以断开的动力", zhCn.get("advancement.dimblend_experience.guide.train.disconnectable_power.title").getAsString());
        assertEquals("保护引擎 应对可能到来的过载", zhCn.get("advancement.dimblend_experience.guide.train.disconnectable_power.desc").getAsString());
        assertEquals("空档滑行", zhCn.get("advancement.dimblend_experience.guide.train.coasting.title").getAsString());
        assertEquals("越重的车 惯性越大", zhCn.get("advancement.dimblend_experience.guide.train.coasting.desc").getAsString());
        assertEquals("其他动力", zhCn.get("advancement.dimblend_experience.guide.train.other_power.title").getAsString());
        assertEquals("如果不通过转向架提供动力?……", zhCn.get("advancement.dimblend_experience.guide.train.other_power.desc").getAsString());

        // B1–B5 新增 Mixin 必须全部登记在 mixins.json 的 common mixins 数组内
        JsonObject mixinCfg = readJson("dimblend_experience.mixins.json");
        JsonArray commonMixins = mixinCfg.getAsJsonArray("mixins");
        Set<String> registered = new HashSet<>();
        commonMixins.forEach(e -> registered.add(e.getAsString()));
        for (String expected : List.of(
                "VillagerGoalPackagesMixin",
                "PoiCompetitorScanMixin",
                "YieldJobSiteMixin",
                "CatLaserGoalMixin",
                "SitWhenOrderedToGoalLaserMixin",
                "EndDragonFightMixin",
                "EnderDragonKillMixin",
                "compat.firefightingadd.PipelineTurbineReconcileMixin")) {
            assertTrue(registered.contains(expected), "Missing mixin in mixins.json: " + expected);
        }
    }

    @Test
    void laserCatTeaserGoalRulesAndSteadyArrivalDeadzoneAndAchievementGate() {
        // Item #13 / B2 回归：默认主手持枪触发，稳照到达后不再反复起身，仅可达路径授成就
        assertFalse(TaczLaserCatRules.REQUIRE_ADS);
        assertEquals(32.0D, TaczLaserCatRules.MAX_POINT_DISTANCE);
        assertTrue(TaczLaserCatRules.canTeaseWithGun(true, false, true, true, false));
        assertFalse(TaczLaserCatRules.canTeaseWithGun(true, false, true, false, true));
        assertFalse(TaczLaserCatRules.canTeaseWithGun(true, true, true, true, true));

        // 未到达且距离 > 1.5 格 → 启动追光
        assertTrue(TaczLaserCatRules.shouldArmPursuit(false, 25.0D, Double.POSITIVE_INFINITY));
        // 猫已在光点 1.5 格内 → 不打断坐姿
        assertFalse(TaczLaserCatRules.shouldArmPursuit(false, 1.0D, Double.POSITIVE_INFINITY));
        // 到达后玩家继续稳照原处或轻微抖动（位移 < 1 格）→ 保持坐姿，绝不反复起身
        assertFalse(TaczLaserCatRules.shouldArmPursuit(true, 4.5D, 0.25D),
                "steady illumination after arrival must keep cat seated");
        assertFalse(TaczLaserCatRules.shouldArmPursuit(true, 3.0D, 2.0D),
                "cat still within re-engage deadzone must stay seated");
        // 光点明显移动（位移 >= 1 格且距猫 > 2 格）→ 再次起身追光
        assertTrue(TaczLaserCatRules.shouldArmPursuit(true, 9.0D, 4.0D));

        // 超时失效与成就仅在 moveTo 成功时授予
        assertFalse(TaczLaserCatRules.isDirectiveExpired(119L, 100L));
        assertTrue(TaczLaserCatRules.isDirectiveExpired(120L, 100L));
        assertTrue(TaczLaserCatRules.isDirectiveExpired(99L, 100L));
        assertTrue(TaczLaserCatRules.shouldAwardAchievement(true));
        assertFalse(TaczLaserCatRules.shouldAwardAchievement(false),
                "failed navigation moveTo must not award cat teaser achievement");

        // Item #14：点击床头或床尾均可解析到床头坐标
        BlockPos head = new BlockPos(10, 64, 20);
        BlockPos foot = new BlockPos(10, 64, 21);
        BlockState headState = Blocks.RED_BED.defaultBlockState()
                .setValue(BedBlock.FACING, Direction.NORTH)
                .setValue(BedBlock.PART, BedPart.HEAD);
        BlockState footState = Blocks.RED_BED.defaultBlockState()
                .setValue(BedBlock.FACING, Direction.NORTH)
                .setValue(BedBlock.PART, BedPart.FOOT);
        assertEquals(head, StructureBedGuard.resolveBedHead(head, headState));
        assertEquals(head, StructureBedGuard.resolveBedHead(foot, footState));
    }

    @Test
    void villagerWorkstationReuseLifecyclePreventsCompetitionReacquisitionAndDoubleRelease() {
        var immediate = VillagerWorkstationReuseRules.ReusePolicy.RELEASE_IMMEDIATELY_ON_PROFESSION;
        var afterLock = VillagerWorkstationReuseRules.ReusePolicy.RELEASE_AFTER_LOCK_ONLY;

        // 1) 三名零经验无业村民依次从同一工作站获取职业：每次都释放名额且释放后全部退出竞争与重抢
        assertTrue(VillagerWorkstationReuseRules.shouldReleaseWorkstationTicket(
                VillagerProfession.LIBRARIAN, false, false, 0, 1, immediate));
        assertFalse(VillagerWorkstationReuseRules.shouldReleaseWorkstationTicket(
                VillagerProfession.LIBRARIAN, true, false, 0, 1, immediate));
        assertFalse(VillagerWorkstationReuseRules.shouldReleaseWorkstationTicket(
                VillagerProfession.NONE, false, false, 0, 1, immediate));
        assertFalse(VillagerWorkstationReuseRules.shouldReleaseWorkstationTicket(
                VillagerProfession.NITWIT, false, false, 0, 1, immediate));

        // 2) B1 回归：已释放名额的零经验在职村民必须阻断 ResetProfession、跳过 AcquirePoi、退出 PoiCompetitorScan/YieldJobSite、死亡禁止二次 release
        assertTrue(VillagerWorkstationReuseRules.shouldBlockProfessionReset(
                false, VillagerProfession.LIBRARIAN, true, false, immediate));
        assertFalse(VillagerWorkstationReuseRules.shouldBlockProfessionReset(
                false, VillagerProfession.LIBRARIAN, false, false, immediate));
        assertFalse(VillagerWorkstationReuseRules.shouldBlockProfessionReset(
                false, VillagerProfession.LIBRARIAN, true, false, afterLock));
        assertTrue(VillagerWorkstationReuseRules.shouldBlockProfessionReset(
                false, VillagerProfession.LIBRARIAN, false, true, afterLock));
        assertFalse(VillagerWorkstationReuseRules.shouldBlockProfessionReset(
                true, VillagerProfession.LIBRARIAN, true, false, immediate));

        assertTrue(VillagerWorkstationReuseRules.shouldSkipJobSiteAcquisition(
                false, VillagerProfession.LIBRARIAN, true),
                "released employed villager must not reacquire POI ticket via AcquirePoi");
        assertFalse(VillagerWorkstationReuseRules.shouldSkipJobSiteAcquisition(
                false, VillagerProfession.NONE, false));
        assertFalse(VillagerWorkstationReuseRules.shouldSkipJobSiteAcquisition(
                false, VillagerProfession.LIBRARIAN, false));

        assertTrue(VillagerWorkstationReuseRules.shouldIgnoreWorkstationCompetition(
                VillagerProfession.LIBRARIAN, true),
                "released villager must not compete in PoiCompetitorScan or hijack YieldJobSite");
        assertFalse(VillagerWorkstationReuseRules.shouldIgnoreWorkstationCompetition(
                VillagerProfession.LIBRARIAN, false));
        assertFalse(VillagerWorkstationReuseRules.shouldIgnoreWorkstationCompetition(
                VillagerProfession.NONE, true));

        assertTrue(VillagerWorkstationReuseRules.shouldSuppressJobSitePoiRelease(true));
        assertFalse(VillagerWorkstationReuseRules.shouldSuppressJobSitePoiRelease(false));

        // 3) B1 R2 回归：在职已释放村民带有远距（5 格）POTENTIAL_JOB_SITE 时，失败认领绝不可清掉释放标记；
        //    到位成功认领后才复位并精确释放一次新名额；首次无业转职路径则保持幂等不二次释放
        assertFalse(VillagerWorkstationReuseRules.shouldResetAndReleaseAfterReassignment(
                false, true, false, false, VillagerProfession.LIBRARIAN),
                "failed assignment (>2 blocks away) must NOT clear WORKSTATION_POI_RELEASED");
        assertTrue(VillagerWorkstationReuseRules.shouldBlockProfessionReset(
                false, VillagerProfession.LIBRARIAN, true, false, immediate),
                "profession and release marker must survive failed distant assignment");
        assertTrue(VillagerWorkstationReuseRules.shouldResetAndReleaseAfterReassignment(
                true, true, true, true, VillagerProfession.LIBRARIAN),
                "successful in-range reassignment for existing profession must release newly claimed ticket once");
        assertFalse(VillagerWorkstationReuseRules.shouldResetAndReleaseAfterReassignment(
                true, true, true, true, VillagerProfession.NONE),
                "initial NONE->profession path already released via setVillagerData and must stay idempotent");
        assertFalse(VillagerWorkstationReuseRules.shouldResetAndReleaseAfterReassignment(
                true, true, true, false, VillagerProfession.LIBRARIAN),
                "mismatched JOB_SITE after tryStart must not trigger reset/release");

        // 4) Q6 备选 B：锁定/交易后才释放
        assertFalse(VillagerWorkstationReuseRules.shouldReleaseWorkstationTicket(
                VillagerProfession.LIBRARIAN, false, false, 0, 1, afterLock));
        assertTrue(VillagerWorkstationReuseRules.shouldReleaseWorkstationTicket(
                VillagerProfession.LIBRARIAN, false, true, 0, 1, afterLock));
        assertTrue(VillagerWorkstationReuseRules.shouldReleaseWorkstationTicket(
                VillagerProfession.LIBRARIAN, false, false, 1, 1, afterLock));
    }

    @Test
    void guide10VisibilityGatingAuthoritativeAwardGateCoastingAndEnderReleaseRules() {
        // 隐藏卡（远行限制II）：未完成不可见，完成后可见
        assertFalse(GuideVisibilityContext.isGuideNodeVisible(true, false, true, false, false, false));
        assertTrue(GuideVisibilityContext.isGuideNodeVisible(true, false, true, true, false, false));

        // 龙息前置卡（列车第 7 行 4 卡）：完成龙息前完全不可见；完成后以未完成态可见
        assertFalse(GuideVisibilityContext.isGuideNodeVisible(true, false, false, false, true, false));
        assertTrue(GuideVisibilityContext.isGuideNodeVisible(true, false, false, false, true, true));

        // B5 回归：权威 PlayerAdvancements#award 门控必须拒绝所有 4 张列车卡在龙息前的直接判据授予
        assertEquals(4, GuideAdvancementData.DRAGON_BREATH_GATED_CARDS.size());
        for (ResourceLocation gated : GuideAdvancementData.DRAGON_BREATH_GATED_CARDS) {
            assertTrue(GuideAdvancements.isDragonBreathGated(gated));
            assertTrue(GuideAdvancements.shouldBlockDirectAward(gated, false),
                    "direct award must be blocked before 龙息 for " + gated);
            assertFalse(GuideAdvancements.shouldBlockDirectAward(gated, true),
                    "direct award must succeed after 龙息 for " + gated);
        }
        // 非门控卡（包括龙息本身与远行限制II）不受阻断
        assertFalse(GuideAdvancements.shouldBlockDirectAward(GuideAdvancements.END_ENDER_BRAKE, false));
        assertFalse(GuideAdvancements.shouldBlockDirectAward(GuideAdvancements.id("guide/survival/travel_limit_2"), false));

        // 物品匹配：模拟传动器 / 推进器 / 离子推进器
        assertTrue(GuideTriggerRules.isAnalogTransmissionItem("simulated:analog_transmission"));
        assertFalse(GuideTriggerRules.isAnalogTransmissionItem("create:clutch"));
        assertTrue(GuideTriggerRules.isAlternativeThrusterItem("createpropulsion:thruster"));
        assertTrue(GuideTriggerRules.isAlternativeThrusterItem("createpropulsion:ion_thruster"));
        assertFalse(GuideTriggerRules.isAlternativeThrusterItem("createpropulsion:creative_thruster"));

        // 空档滑行：必须 forceload、转向架 > 4、无推进、无刹车、移动 >= 32 格
        assertTrue(TrainCoastingGuideRules.qualifiesForCoasting(true, 5, false, false));
        assertFalse(TrainCoastingGuideRules.qualifiesForCoasting(true, 4, false, false), "must be strictly > 4");
        assertFalse(TrainCoastingGuideRules.qualifiesForCoasting(false, 6, false, false));
        assertFalse(TrainCoastingGuideRules.qualifiesForCoasting(true, 6, true, false));
        assertFalse(TrainCoastingGuideRules.qualifiesForCoasting(true, 6, false, true));
        assertFalse(TrainCoastingGuideRules.isBogeyPropelling(0.0f, false));
        assertFalse(TrainCoastingGuideRules.isBogeyPropelling(32.0f, true), "overstressed bogey does not propel");
        assertTrue(TrainCoastingGuideRules.isBogeyPropelling(16.0f, false));
        assertTrue(TrainCoastingGuideRules.isBogeyBraking(0.5D, false));
        assertTrue(TrainCoastingGuideRules.isBogeyBraking(0.0D, true));
        assertFalse(TrainCoastingGuideRules.isBogeyBraking(0.0D, false));
        double dist = 0.0D;
        for (int i = 0; i < 32; i++) {
            dist = TrainCoastingGuideRules.accumulateStep(dist, 1.0D);
        }
        assertTrue(TrainCoastingGuideRules.hasReachedDistance(dist));
        assertEquals(32.0D, TrainCoastingGuideRules.accumulateStep(dist, 50.0D), 1e-6D, "teleport spike ignored");

        // 末影刹车红石解除判定：仅龙息锁存被红石解除返回 true；无人值守锁存解除返回 false
        UUID carA = UUID.randomUUID();
        UUID carB = UUID.randomUUID();
        var consist = new TrainDeadmanMath.Consist(List.of(carA, carB), List.of());
        assertTrue(TrainDeadmanMath.hasEnderRedstoneRelease(Set.of(carA, carB), Set.of(), List.of(consist), Set.of(carB)));
        assertFalse(TrainDeadmanMath.hasEnderRedstoneRelease(Set.of(), Set.of(), List.of(consist), Set.of(carB)));
        assertFalse(TrainDeadmanMath.hasEnderRedstoneRelease(Set.of(carA, carB), Set.of(carA, carB), List.of(consist), Set.of()));
    }

    private JsonObject readJson(String resource) throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(in, "Missing resource: " + resource);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static final class StubSixSidedMachine implements WorldlyContainer, PumpDrivenHvacAccess {
        private static final int[] ALL_SLOTS = { 0, 1, 2, 3, 4, 5, 6, 7, 8, 9 };
        private static final int[] FUEL_ONLY = { 0 };
        private final NonNullList<ItemStack> items = NonNullList.withSize(10, ItemStack.EMPTY);
        private boolean pumpAttached;

        StubSixSidedMachine(boolean pumpAttached) {
            this.pumpAttached = pumpAttached;
        }

        @Override public boolean dimblend$isPumpAttached() { return pumpAttached; }
        @Override public void dimblend$setPumpAttached(boolean attached) { this.pumpAttached = attached; }
        @Override public int dimblend$getServedVentCount() { return 0; }
        @Override public void dimblend$setServedVentCount(int vents) {}
        @Override public void dimblend$refreshPumpAttachment() {}

        @Override
        public int[] getSlotsForFace(Direction side) {
            return pumpAttached ? FUEL_ONLY : ALL_SLOTS;
        }

        @Override
        public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction dir) {
            return slot == 0 ? stack.is(Items.COAL) : (!pumpAttached && stack.is(Items.GLASS_BOTTLE));
        }

        @Override
        public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction dir) {
            return !pumpAttached && slot > 0;
        }

        @Override public int getContainerSize() { return items.size(); }
        @Override public boolean isEmpty() { return items.stream().allMatch(ItemStack::isEmpty); }
        @Override public ItemStack getItem(int slot) { return items.get(slot); }
        @Override public ItemStack removeItem(int slot, int amount) {
            ItemStack cur = items.get(slot);
            if (cur.isEmpty()) return ItemStack.EMPTY;
            ItemStack split = cur.split(amount);
            if (cur.isEmpty()) items.set(slot, ItemStack.EMPTY);
            return split;
        }
        @Override public ItemStack removeItemNoUpdate(int slot) {
            ItemStack prev = items.get(slot);
            items.set(slot, ItemStack.EMPTY);
            return prev;
        }
        @Override public void setItem(int slot, ItemStack stack) { items.set(slot, stack); }
        @Override public void setChanged() {}
        @Override public boolean stillValid(Player player) { return true; }
        @Override public void clearContent() { items.clear(); }
    }
}
