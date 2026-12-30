package dimblend.blocks;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import dimblend.blocks.asphalt.AsphaltFloors;
import dimblend.blocks.compat.copycats.CreativeCopycats;
import dimblend.blocks.compat.create.CreativeKinetics;
import dimblend.blocks.compat.create.pullswitch.PullRingSwitches;
import dimblend.blocks.compat.enderstorage.TrainEnderChests;
import dimblend.blocks.compat.enderstorage.client.TrainEnderChestClient;
import dimblend.blocks.fragile.FragileIces;
import dimblend.blocks.fragile.FragileStones;
import dimblend.blocks.oil.OilPipes;
import dimblend.blocks.power.PowerSounds;
import dimblend.blocks.power.isotope.IsotopeGenerators;
import dimblend.blocks.power.solar.SolarPanels;
import dimblend.blocks.gametest.AsphaltFloorGameTest;
import dimblend.blocks.gametest.CableBracketGameTest;
import dimblend.blocks.gametest.CreativeCopycatHidingGameTest;
import dimblend.blocks.gametest.LavaSourceQuenchedEventGameTest;
import dimblend.blocks.gametest.PullRingSwitchGameTest;
import dimblend.blocks.gametest.TrainEnderChestGameTest;
import dimblend.blocks.gametest.TrainPressuredTubeGameTest;
import dimblend.blocks.gametest.WaterBucketLavaQuenchGameTest;
import dimblend.blocks.treasure.ShellMarker;

// The value here should match an entry in the META-INF/neoforge.mods.toml file
@Mod(DimBlendBlocks.MODID)
public class DimBlendBlocks {
    // Define mod id in a common place for everything to reference
    public static final String MODID = "dimblend_blocks";
    // Directly reference a slf4j logger
    public static final Logger LOGGER = LogUtils.getLogger();
    // Create a Deferred Register to hold Blocks which will all be registered under the "dimblend_blocks" namespace
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MODID);
    // Create a Deferred Register to hold Items which will all be registered under the "dimblend_blocks" namespace
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);

    // The constructor for the mod class is the first code that is run when your mod is loaded.
    // FML will recognize some parameter types like IEventBus or ModContainer and pass them in automatically.
    public DimBlendBlocks(IEventBus modEventBus, ModContainer modContainer) {
        // Register the commonSetup method for modloading
        modEventBus.addListener(this::commonSetup);

        // Register the Deferred Register to the mod event bus so blocks get registered
        BLOCKS.register(modEventBus);
        // Register the Deferred Register to the mod event bus so items get registered
        ITEMS.register(modEventBus);

        // 易碎石头家族：无外部依赖，常驻注册
        FragileStones.init();

        // 脆冰：无外部依赖，常驻注册（融化/破坏的产品口径完全由本类决定）
        FragileIces.init();

        // 抽油管道：无外部依赖，常驻注册（连接判定只认 id/tag，Create 类引用只出现在守卫之后）
        OilPipes.init();

        // 沥青地板：无外部依赖，常驻注册（只是贴图借用 CDG 命名空间，类上不引用 CDG 类型）
        AsphaltFloors.init();

        // 贝壳标记：无外部依赖，常驻注册（藏宝箱 X 标记由 dimblend-experience 摆）
        ShellMarker.init();

        // 热冰：无外部依赖的燃料物品，常驻注册
        HotIce.init();

        // 发电板块：光伏发电板 + 同位素发电机 3×3×3 多方块，常驻注册
        // （方块/BE/能力/音效本身不引用可选模组类型；Create 相关的扳手/护目镜子类在各自注册点内
        // 按 ModList 守卫触达，dimblend/sable 投影经 PowerCompat 守卫分派）
        SolarPanels.init();
        IsotopeGenerators.init();
        PowerSounds.register(modEventBus);
        SolarPanels.register(modEventBus);
        IsotopeGenerators.register(modEventBus);
        if (FMLEnvironment.dist.isClient()) {
            dimblend.blocks.power.client.PowerClient.register(modEventBus);
        }

        // C 板块：创造模式伪装方块，仅 Copycats+ 在场时注册
        // （CreativeCopycats 类内硬引用其类型，必须经 isLoaded 守卫触达）
        if (ModList.get().isLoaded("copycats")) {
            CreativeCopycats.register(modEventBus);
        }

        // K 板块：Create 动力传动件的创造模式变体，仅 Create 在场时注册
        // （CreativeKinetics 类内硬引用其类型，必须经 isLoaded 守卫触达；
        // 与 C 板块守卫独立——copycats 缺席时传动件仍应可用）
        if (ModList.get().isLoaded("create")) {
            CreativeKinetics.register(modEventBus);

            // 抽油管道对 Create 装置不可捕捉：Create 6 的 isMovementAllowed 兜底不读
            // PushReaction，必须显式登记 FAIL（OilPipeMovement 硬引用 Create API，仅此处触达）
            dimblend.blocks.compat.create.OilPipeMovement.register();

            // 卸料漏斗双形态（Create 漏斗子类 + 装置内卸料行为）
            dimblend.blocks.compat.create.funnel.DumpFunnels.register(modEventBus);
            PullRingSwitches.register(modEventBus);

            // 配方过滤器：继承 Create 的 ListFilterItem，硬引用其类型，必须在 create 守卫后触达
            dimblend.blocks.compat.create.filter.RecipeFilterItems.register(modEventBus);
            if (FMLEnvironment.dist.isClient()) {
                dimblend.blocks.compat.create.filter.client.RecipeFilterClient.register(modEventBus);
            }

            if (FMLEnvironment.dist.isClient()) {
                dimblend.blocks.compat.create.funnel.DumpFunnelClient.register(modEventBus);
                dimblend.blocks.compat.create.pullswitch.client.PullRingSwitchRenderer.register(modEventBus);
                // 拉环开关松手检测：客户端只上报"键抬起了"，服务端据此把尾延迟收敛到 0.2s
                dimblend.blocks.compat.create.pullswitch.client.PullRingSwitchClientHold.register();
            }

            // 卸料仪表：Deployer 的自定义 PanelType + 面板物品（两张模组都在场才注册）
            // 客户端另需在模型烘焙前登记暗钢蓝面板的 PartialModel
            if (ModList.get().isLoaded("deployer")) {
                dimblend.blocks.compat.deployer.DumpGauges.register(modEventBus);
                if (FMLEnvironment.dist.isClient()) {
                    dimblend.blocks.compat.deployer.client.DumpGaugeClient.register(modEventBus);
                }
            }

            // 铜机壳烟囱：仅 Create + Cold Sweat 双在场时注册（避免无 Cold Sweat 时的缺失贴图告警）
            if (ModList.get().isLoaded("cold_sweat")) {
                dimblend.blocks.compat.create.smokestack.CopperEncasedSmokestacks.register();
            }
        }

        // 列车末影物流箱：仅 EnderStorage 在场时注册（硬引用 EnderStorage/CCL 类型，经 isLoaded 守卫触达）
        if (ModList.get().isLoaded("enderstorage")) {
            TrainEnderChests.register(modEventBus);
            if (FMLEnvironment.dist.isClient()) {
                TrainEnderChestClient.register(modEventBus);
            }
        }

        // 列车加压管道：需要 Create（管道/支架）与 Sable（子层级/车钩）双在场
        // （本包硬引用 Create 的 PipeBlock、Sable 的 SubLevel 与 companion 类型，必须经双重守卫触达）
        if (ModList.get().isLoaded("create") && ModList.get().isLoaded("sable")) {
            dimblend.blocks.compat.rail.TrainTubes.register(modEventBus);
            if (FMLEnvironment.dist.isClient()) {
                dimblend.blocks.compat.rail.client.TrainTubeClient.register(modEventBus);
            }
        }

        // Create Propulsion 的 cable 木制/金属支架：需要 Create（支架物品/行为/模型包装）与
        // Create Propulsion（cable 本体）双在场（本包硬引用 FeCableBlock 类型，必须经双重守卫触达）
        if (ModList.get().isLoaded("create") && ModList.get().isLoaded("createpropulsion")) {
            dimblend.blocks.compat.createpropulsion.CableBrackets.register();
            if (FMLEnvironment.dist.isClient()) {
                dimblend.blocks.compat.createpropulsion.client.CableBracketClient.register(modEventBus);
            }
        }

        // 消防模组喷头水雾浇岩浆：仅 createfirefightingadd 在场时注册
        // （NozzleLavaQuench 硬引用消防模组 API 类型，必须经 isLoaded 守卫触达）
        if (ModList.get().isLoaded("createfirefightingadd")) {
            dimblend.blocks.compat.firefighting.NozzleLavaQuench.register();
        }

        modEventBus.addListener(DimBlendBlocks::onRegisterGameTests);
    }

    private static void onRegisterGameTests(RegisterGameTestsEvent event) {
        // 水桶浇岩浆：只依赖原版与自有方块，常驻注册
        event.register(WaterBucketLavaQuenchGameTest.class);
        // 岩浆源头被固化的对外事件：正例（源头命中 / 回溯上游）与反例（孤立流 / 喷头）都只依赖原版
        event.register(LavaSourceQuenchedEventGameTest.class);
        // 沥青地板：只依赖原版与自有方块，常驻注册
        event.register(AsphaltFloorGameTest.class);
        if (ModList.get().isLoaded("create")) {
            event.register(PullRingSwitchGameTest.class);
        }

        // C5 隐藏 GameTest：类内硬引用 CreativeCopycats（Copycats+ 类型），
        // 仅 copycats 在场（dev 下 -PwithCopycats）时注册
        if (ModList.get().isLoaded("copycats")) {
            event.register(CreativeCopycatHidingGameTest.class);
        }

        // 列车末影物流箱 GameTest：类内硬引用 EnderStorage、Create 与 Sable 类型，三者均在场（dev 下 -PwithEnderStorage）时注册
        if (ModList.get().isLoaded("enderstorage")
                && ModList.get().isLoaded("create")
                && ModList.get().isLoaded("sable")) {
            event.register(TrainEnderChestGameTest.class);
        }
        // 列车加压管道混液自毁 GameTest：类内硬引用 TrainTubes / Create 的支架类型 / Sable 类型，
        // 与管道本体的注册门（create && sable）同口径，两者都在场（-PwithEnderStorage 之外的
        // 常规 dev 运行已带 Create，Sable 需 -PwithEnderStorage 或整合包）时才登记。
        if (ModList.get().isLoaded("create") && ModList.get().isLoaded("sable")) {
            event.register(TrainPressuredTubeGameTest.class);
        }
        // cable 支架 GameTest：类内硬引用 FeCableBlock 与 Create 支架/扳手类型，
        // 需 Create + Create Propulsion 双在场（dev 下 -PwithPropulsion）才登记。
        if (ModList.get().isLoaded("create") && ModList.get().isLoaded("createpropulsion")) {
            event.register(CableBracketGameTest.class);
        }
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        LOGGER.info("DimBlend Blocks common setup");
    }
}
