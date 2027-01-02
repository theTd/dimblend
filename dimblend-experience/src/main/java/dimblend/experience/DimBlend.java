package dimblend.experience;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;
import dimblend.experience.exploration.ExplorationAttachments;
import dimblend.experience.exploration.TotemStackDefaults;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import dimblend.experience.compat.cdg.CdgAttachments;
import dimblend.experience.compat.create.ItemDrainPipeRefill;
import dimblend.experience.curse.CurseEffects;
import dimblend.experience.compat.simurail.TrainForceGroups;
import dimblend.experience.compat.tavern.RegionalCocktailEvents;
import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.advancement.DblBlockEventListeners;
import dimblend.experience.advancement.DblCarwashEventListeners;
import dimblend.experience.advancement.DblInventoryAdvancements;
import dimblend.experience.compat.cookery.StoveSlimeIgnition;
import dimblend.experience.datagen.DataGenerators;
import dimblend.experience.gametest.CdgKineticOverloadGameTests;
import dimblend.experience.gametest.CdgPlacementGuardGameTests;
import dimblend.experience.gametest.DblAdvancementsGameTests;
import dimblend.experience.gametest.CdgTankCapacityGameTests;
import dimblend.experience.gametest.GutterOutletBiomeProjectionGameTests;
import dimblend.experience.gametest.SableBiomeProjectionGameTests;
import dimblend.experience.gametest.SableGrapeRegionGameTests;
import dimblend.experience.gametest.SableLavaMeltGameTests;
import dimblend.experience.gametest.SableSpeedAdvancementGameTests;
import dimblend.experience.gametest.SableVoidFitGameTests;
import dimblend.experience.gametest.CopycatObsidianHardnessGameTests;
import dimblend.experience.gametest.DeployerIcePlacementGameTests;
import dimblend.experience.gametest.DollStockKeeperGameTests;
import dimblend.experience.gametest.FireHoseDropGameTests;
import dimblend.experience.gametest.LimitedWaterGameTests;
import dimblend.experience.gametest.LootMapFilterGameTests;
import dimblend.experience.loot.LootMapGlobalModifiers;
import dimblend.experience.gametest.LinkedTransmitterGameTests;
import dimblend.experience.gametest.ItemDrainPipeRefillGameTests;
import dimblend.experience.gametest.ItemDrainGrowthFireGameTests;
import dimblend.experience.gametest.ItemDrainHudSyncGameTests;
import dimblend.experience.gametest.ItemDrainNetherEvaporationGameTests;
import dimblend.experience.gametest.ItemDrainNetherEvaporationSableGameTests;
import dimblend.experience.gametest.KineticComponentScanGameTests;
import dimblend.experience.gametest.KineticUnloadedShareGameTests;
import dimblend.experience.gametest.SlidingDoorPairingGameTests;
import dimblend.experience.gametest.TrainHornCcaGameTests;
import dimblend.experience.gametest.TrainHornCdgGameTests;
import dimblend.experience.gametest.TrainHornGameTests;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GlobalTestReporter;
import net.minecraft.gametest.framework.LogTestReporter;

// The value here should match an entry in the META-INF/neoforge.mods.toml file
@Mod(DimBlend.MODID)
public class DimBlend {
    // Define mod id in a common place for everything to reference
    public static final String MODID = "dimblend_experience";
    // Directly reference a slf4j logger
    public static final Logger LOGGER = LogUtils.getLogger();

    // The constructor for the mod class is the first code that is run when your mod is loaded.
    // FML will recognize some parameter types like IEventBus or ModContainer and pass them in automatically.
    public DimBlend(IEventBus modEventBus, ModContainer modContainer) {
        // Register the commonSetup method for modloading
        dimblend.experience.compat.yat.WaterSourceAttachments.TYPES.register(modEventBus);
        dimblend.experience.fishing.FishingAbundanceAttachments.TYPES.register(modEventBus);
        dimblend.experience.advancement.guide.GuideUnreadAttachments.TYPES.register(modEventBus);
        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener(DimBlend::onRegisterGameTests);
        // Batch 1212：虚空桶挂进原版工具页签，让 JEI 的物品集合包含它（Create 的
        // ItemDrain/Spout 两类按物品栈现算液体配方）。Voidscape 缺席时整类空转。
        modEventBus.addListener(
                dimblend.experience.compat.voidscape.VoidscapeBucketCreativeTab::onBuildContents);
        // Datagen（runData）：工厂切石机配方等服务端数据
        modEventBus.addListener(DataGenerators::gatherData);

        // E5c：万用表物品（无条件注册，避免老存档里的物品变空气）。创造模式白色夜视仪为条件注册
        // 例外（依赖 curios + hardcore_nvg），必须在 ITEMS.register(modEventBus) 之前挂入注册表。
        if (ModList.get().isLoaded("curios") && ModList.get().isLoaded("hardcore_nvg")) {
            dimblend.experience.item.creative.CreativeNvgItems.register(
                    dimblend.experience.item.ExperienceItems.ITEMS);
        }
        dimblend.experience.item.ExperienceItems.ITEMS.register(modEventBus);
        dimblend.experience.compat.cdg.LighterSkinRecipe.register(modEventBus);
        dimblend.experience.compat.cdg.LighterExtinguishData.register(modEventBus);
        dimblend.experience.compat.dolls.DollEntityToBlockRecipe.register(modEventBus);

        // 音效事件注册（无条件，播放侧由条件 mixin + Config 门控）
        ModSounds.SOUNDS.register(modEventBus);

        // Create Sabers 光剑挥砍声：内置服务端数据包钉在 TOP，把 bettercombat 的 claymore/twin_blade
        // 挥砍声换成 TeensySF 母带素材。必须挂在公共入口（专用服务器也要发 SERVER_DATA 包）；
        // 门控在包内自己判 create_sabers + bettercombat 在场，缺席时整条空转。
        modEventBus.addListener(
                dimblend.experience.compat.createsabers.SaberWeaponAttributesPack::onAddPackFinders);

        // R19 诅咒中毒效果注册；R19/R20 的事件订阅在 curse 包（@EventBusSubscriber，不需要 mixin）
        CurseEffects.EFFECTS.register(modEventBus);
        RegionalCocktailEvents.register(modEventBus);
        DblInventoryAdvancements.register();
        dimblend.experience.advancement.guide.GuideTriggerHandler.register();
        dimblend.experience.fishing.FishingAbundanceEvents.register();
        dimblend.experience.advancement.guide.GuideUnreadEvents.register();
        // 批次 1219：TaCZ 击杀信息全局广播（仅 TaCZ 在场时反射订阅 EntityKillByGunEvent 的 SERVER 侧）
        if (ModList.get().isLoaded("tacz")) {
            dimblend.experience.compat.tacz.killfeed.TaczKillFeedGlobal.register();
            // 批次 1219：TaCZ 枪声引怪（反射订阅 GunFireEvent 的 SERVER 侧，Sable 感知）
            dimblend.experience.compat.tacz.TaczGunshotMobAttract.register();
            // 批次 0101：TaCZ 激光瞄准器逗猫棒 + DBL 成就「逗猫棒」
            dimblend.experience.compat.tacz.TaczLaserCatTeaser.register();
        }
        // Batch 1212：SOL 满饥饿度食物策略（服务端算 + 位图同步 + 3 个使用入口 mixin）
        dimblend.experience.food.SolFoodPolicyNetwork.register();
        // 批次 1220 R3-C：mcd_d_nether 装饰植物仅精准采集掉落（31 个植物 id，无精准采集一律清空掉落）
        if (ModList.get().isLoaded("mcd_d_nether")) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                    dimblend.experience.compat.mcddnether.McdNetherSilkOnlyDrops::onBlockDrops);
        }
        // Batch 1212：「我怎么到这儿的？」地表基岩成就（每 20 tick；Sable/核心模组都在内部守卫）
        dimblend.experience.advancement.DblSurfaceBedrockAdvancement.register();
        if (ModList.get().isLoaded("dimblend_blocks")) {
            DblBlockEventListeners.register();
        }
        if (ModList.get().isLoaded("dimblend_carwash")) {
            DblCarwashEventListeners.register();
        }
        StoveSlimeIgnition.registerIgniteListener(player ->
                DblAdvancements.award(player, DblAdvancements.TASTY_AND_FLAMMABLE,
                        DblAdvancements.CRITERION_LIT_STOVE_SLIME));

        // A10 第三层：地图→纸的全局战利品修饰器序列化器（无条件，规则本体由 Config 门控）
        LootMapGlobalModifiers.SERIALIZERS.register(modEventBus);
        dimblend.experience.loot.UnvisitedLootParticles.register();

        // 探索限制板块的数据附件（远行诅咒层级、村民职业记录等）
        ExplorationAttachments.ATTACHMENTS.register(modEventBus);
        // 暮色森林 3 级保管符咒入手自动拆成 4 枚 2 级（按注册名惰性查表，缺暮色时自动空转）
        dimblend.experience.exploration.CharmOfKeepingEvents.register();

        // 不死图腾堆叠 16：原版物品，无条件生效。MAX_STACK_SIZE 必须在物品原型定型期
        // 写入 ModifyDefaultComponentsEvent（IModBusEvent → MOD bus）；Curios charm 槽的
        // 叠加上限随物品上限一起变成 16。
        modEventBus.addListener(TotemStackDefaults::onModifyDefaultComponents);
        modEventBus.addListener(dimblend.experience.ignition.FlintAndSteelRules::modifyDefaults);

        // 自研空中二段跳（脚底 cloud 粒子 + 服务端/客户端同步重置摔落高度）
        dimblend.experience.jump.MidAirJumpNetwork.register(modEventBus);

        // B 板块：CDG 发动机运行态附件与新生成区块油田折算记录，仅 CDG 在场时注册
        if (ModList.get().isLoaded("createdieselgenerators")) {
            CdgAttachments.ATTACHMENTS.register(modEventBus);
            dimblend.experience.compat.cdg.ExplosiveCanisters.ENTITIES.register(modEventBus);
            dimblend.experience.compat.cdg.CdgNewOilChunksSavedData.register();
            dimblend.experience.compat.cdg.CdgEngineDamageEvents.register();
            dimblend.experience.compat.cdg.DieselSculkActivation.register();
            if (ModList.get().isLoaded("create")) {
                modEventBus.addListener(dimblend.experience.compat.cdg.SmallDieselTopInputRules::registerCapabilities);
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                        dimblend.experience.compat.cdg.PumpjackAnchorEvents::onBlockDrops);
            }
        }
        if (ModList.get().isLoaded("deeperdarker")) {
            dimblend.experience.compat.deeperdarker.SculkTransmitterBoundStorageData.registerEvents();
        }
        if (ModList.get().isLoaded("yet_another_thirst")) {
            modEventBus.addListener(dimblend.experience.compat.yat.ThirstFilterBalance::setup);
            dimblend.experience.compat.yat.ThirstFilterBalance.register();
            dimblend.experience.compat.yat.EdibleThirstOverrides.register();
        }
        if (ModList.get().isLoaded("cold_sweat")) {
            dimblend.experience.compat.coldsweat.ColdSweatItemCapabilities.register(modEventBus);
            dimblend.experience.compat.coldsweat.ColdSweatHeatSources.register();
            dimblend.experience.compat.coldsweat.ThermolithModeRules.register();
            if (ModList.get().isLoaded("create")) {
                dimblend.experience.compat.coldsweat.SeatGraceHandler.register();
            }
            if (ModList.get().isLoaded("dimblend_blocks")) {
                dimblend.experience.compat.coldsweat.HotIceColdSweatFuel.register(modEventBus);
                dimblend.experience.compat.coldsweat.FragileIceColdSweatCompat.register(modEventBus);
                if (ModList.get().isLoaded("create") && ModList.get().isLoaded("sable")) {
                    dimblend.experience.compat.coldsweat.TrainHvacVentRuntime.register();
                }
            }
            // M5：点燃的打火机按 1 个篝火的体温发热。自带 cold_sweat + createdieselgenerators 双门禁，
            // 与 dimblend_blocks 无关，所以放在内层守卫外、仍在本 cold_sweat 守卫内。
            dimblend.experience.compat.coldsweat.LighterColdSweatCompat.register(modEventBus);
        }
        if (ModList.get().isLoaded("curios")) {
            dimblend.experience.compat.curios.LanternCurioEvents.register();
        }

        // CameraCapture 相纸/耐久：默认组件改 MAX_DAMAGE/DAMAGE，背包内纸张右键装填。
        // 只有 camerapture 在场才解析这些类；mixin 由 DimBlendMixinPlugin 同样门控。
        if (ModList.get().isLoaded("camerapture")) {
            modEventBus.addListener(
                    dimblend.experience.compat.camerapture.CameraDurability::modifyDefaultComponents);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                    dimblend.experience.compat.camerapture.CameraDurability::onStackedOnOther);
        }

        // F18 森罗酒类四次耐久：MAX_STACK_SIZE=1 / MAX_DAMAGE=4 / DAMAGE=0 三件套必须在
        // ModifyDefaultComponentsEvent 一次写完（MOD bus、物品定型期，之后再改原型会抛
        // IllegalStateException）。id 清单作为资源随包发布——数据包标签要到 TagsUpdatedEvent
        // 才绑定，所以只能在标签加载后做一次对账，绝不能在 TagsUpdatedEvent 里改原型。
        if (ModList.get().isLoaded("kaleidoscope_tavern")) {
            modEventBus.addListener(
                    dimblend.experience.compat.tavern.WineComponentDefaults::onModifyDefaultComponents);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                    (net.neoforged.neoforge.event.server.ServerStartedEvent event) ->
                            dimblend.experience.compat.tavern.WineComponentDefaults.auditAgainstLoadedTag());
            dimblend.experience.compat.tavern.SlightlyTipsyEvents.register();
            if (ModList.get().isLoaded("sable")) {
                dimblend.experience.compat.sable.TipsyMotionSickness.register();
            }
        }

        // 结构图解的行进扰动、转向架推进和转向架刹车分组
        if (ModList.get().isLoaded("simurail")) {
            TrainForceGroups.FORCE_GROUPS.register(modEventBus);
            dimblend.experience.compat.simurail.TrainDeadmanBrake.register();
            // The two dimblend.api services the Dragon Chase consumes: the ender brake rides the
            // unattended latch above, and the depot car query reads the station depot's records.
            // Both interfaces live in dimblend.api, so the core mod must be installed as well
            // (same gate as ChassisEvents.available); without it these classes cannot even load.
            if (ModList.get().isLoaded("dimblend")) {
                dimblend.experience.compat.simurail.TrainBrakeServiceImpl.register();
                dimblend.experience.chassis.DepotCarQueryImpl.register();
            }
            dimblend.experience.compat.simurail.TrainLateralShakeScheduler.register();
            dimblend.experience.compat.simurail.TrainBrakeBroadcast.register();
            if (ModList.get().isLoaded("sable")) {
                dimblend.experience.compat.simurail.TrainCoastingGuideTracker.register();
            }
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                    (net.neoforged.neoforge.event.server.ServerStoppingEvent event) ->
                            dimblend.experience.compat.simurail.ConsistBrakeStrength.clearCache());
        }
        dimblend.experience.compat.simurail.MinimumSpeedSync.register();
        dimblend.experience.compat.simurail.BogeyJadeStatusSync.register();
        if (ModList.get().isLoaded("create") && ModList.get().isLoaded("simurail")) {
            dimblend.experience.compat.simurail.TractionDisplaySources.register(modEventBus);
        }

        // G3 配套：Sable 载具世界侧结构空位拟合（引 Sable 类型，仅 Sable 在场时解析注册）
        if (ModList.get().isLoaded("sable")) {
            dimblend.experience.compat.sable.SableVoidFit.register();
            dimblend.experience.compat.sable.ForceloadThrustPolicy.register();
            if (ModList.get().isLoaded("createpropulsion") && ModList.get().isLoaded("dimblend")
                    && ModList.get().isLoaded("simurail")) {
                dimblend.experience.compat.sable.ThrusterMountGuard.register();
            }
            // G6：岩浆熔毁 Sable 结构方块（同门控同款惰性解析）
            dimblend.experience.compat.sable.SableLavaMelt.register();
            // Sable 载具不许有水：写入口径 + 每 5 tick 预算清扫（同门控惰性解析）
            dimblend.experience.compat.sable.SableWaterClear.register();
            // 「回到未来」挑战进度：每 tick 读一次脚下/乘坐载具的刚体线速度。同样只在
            // Sable 在场时注册监听，无 Sable 的安装里本类不会被类加载（不要改成 @EventBusSubscriber）。
            dimblend.experience.compat.sable.SableSpeedAdvancement.register();
            if (ModList.get().isLoaded("dimblend")) {
                dimblend.experience.compat.sable.SableRegionPurgeCompat.register();
            }
        }

        // G11 观察者烈焰人：方块/BE/交互都复用 Create 的加热器外形与烈焰人渲染，且只存在于 Sable 载具上，
        // 仅 Create + Sable 同时在场时注册（无 Create 时不得解析本类）
        if (ModList.get().isLoaded("create") && ModList.get().isLoaded("sable")) {
            dimblend.experience.compat.create.observer.ObserverBlazeBlocks.register(modEventBus);
            dimblend.experience.compat.create.observer.ObserverBlazeInteraction.register();
            // G12 标记岩浆缓存按 ServerLevel 实例记账：服务器停止或维度卸载时整体丢弃，换局不会继承上一局的灯表与扫描结果
            dimblend.experience.headlight.MarkedLavaTracker.registerLifecycle();
        }

        // 分液池管道补水：补齐 UP 面流体接口，仅 Create 在场时注册（避免无 Create 环境类加载失败）
        if (ModList.get().isLoaded("create")) {
            modEventBus.addListener(ItemDrainPipeRefill::registerCapabilities);
            // 虚空超频抽水机：区块卸载时释放该区块里抽水机布在相邻管道上的压力
            dimblend.experience.compat.firefighting.WaterIntakeVoidPipes.registerUnloadListener();
            dimblend.experience.compat.dolls.DollKeeperSeats.register(modEventBus);
            dimblend.experience.compat.create.stockkeeperrequest.StockKeeperDraftNetwork.register(modEventBus);
            // Create sliding-door pairing is registered only after the optional mod is present;
            // the compat classes therefore never load in a Create-free installation.
            dimblend.experience.compat.create.SlidingDoorPairingInteraction.register();
            dimblend.experience.compat.create.SlidingDoorPairingTooltip.register();
            // 显示连接器读取保险库存量（物品保险库 / 纵向物品保险库 / 集装箱）：
            // addon 的方块实体类型按注册名挂接，addon 缺席时该模块照常启动。
            dimblend.experience.compat.create.vault.VaultDisplaySources.register(modEventBus);
            // 蒸汽引擎 32 秒排气期防破坏 / 防爆 / 防扳手拆卸守卫
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(
                    dimblend.experience.compat.create.SteamEngineExhaustGuard.class);
            // 零转速动力放置守卫、扳手编辑停机守卫与仪表盘单端半轴（依赖 Create 类型，仅 Create 在场时显式注册）
            dimblend.experience.compat.create.KineticPlacementGuard.register();
            dimblend.experience.compat.create.KineticWrenchGuard.register();
            dimblend.experience.compat.create.GaugeHalfShaftHelper.register();
            if (ModList.get().isLoaded("createfirefightingadd")) {
                dimblend.experience.compat.firefightingadd.PipelineTurbineFlowTracker.register();
            }
            if (ModList.get().isLoaded("create_connected")) {
                dimblend.experience.compat.connected.mobdisplay.MobDisplayCatalystBlocks.register(modEventBus);
                dimblend.experience.compat.connected.mobdisplay.MobDisplayCatalystInteraction.register();
            }
        }

        // Batch 1210 ceramic bowls
        dimblend.experience.compat.bowls.CeramicBowls.register(modEventBus);
        dimblend.experience.compat.bowls.PlacedBowlSync.register(modEventBus);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                dimblend.experience.compat.bowls.BowlTooltips::onItemTooltip);

        // 永恒星光合金炉「自动模式」：载荷 + 方块能力 + 开容器同步；整块只在 ES 在场时挂载，
        // 缺席时连 AlloyFurnaceAutoService 都不会被类加载。
        if (ModList.get().isLoaded("eternal_starlight")) {
            dimblend.experience.compat.starlight.alloyfurnace.network.AlloyFurnaceAutoPayloads.register(modEventBus);
        }

        // Batch 1217 热水壶 / 浑浊的热水壶：方块 + 物品 + 瓶装配方序列化器无条件注册（类本身不引用
        // Cookery / YAT 类型，茶壶物品只在运行时按注册名查）；浑浊配方掉泥土的 ItemCraftedEvent 监听器
        // 单独挂游戏总线（每轮合成触发一次，含 Shift 批量合成）。
        dimblend.experience.compat.cookery.HotKettleBlocks.register(modEventBus);
        dimblend.experience.compat.cookery.SteamerCampfireBlocks.register(modEventBus);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                dimblend.experience.compat.cookery.HotKettleCraftingEvents::onItemCrafted);
        dimblend.experience.compat.cookery.StoveFuelAttachments.TYPES.register(modEventBus);
        dimblend.experience.compat.cookery.StoveFuelTracker.register();

        // 探索规则都在服务端执行，走 SERVER 配置
        modContainer.registerConfig(ModConfig.Type.SERVER, Config.SPEC);
        modContainer.registerConfig(ModConfig.Type.CLIENT,
                dimblend.experience.compat.connected.LinkedTransmitterDebugSettings.SPEC);
        dimblend.experience.compat.creatorsword.SturdyEnchantmentClamp.register(
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS);
        // 脆冰拾取/背包转换：自然冰一旦进玩家手里就换成 dimblend_blocks:fragile_ice。
        // ItemEntityPickupEvent.Pre 只登记（该事件禁止 ItemEntity#setItem），实际替换在同一 tick 的
        // PlayerTickEvent.Post 里做；创造模式跳过，dimblend_blocks 缺席时按物品注册表整条空转。
        dimblend.experience.loot.FragileIcePickupConversion.register(
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        LOGGER.info("DimBlend Experience common setup");
        if (ModList.get().isLoaded("createdieselgenerators") && ModList.get().isLoaded("create")) {
            event.enqueueWork(dimblend.experience.compat.cdg.PumpjackAnchorEvents::registerMovementCheck);
        }
        if (ModList.get().isLoaded("create")) {
            event.enqueueWork(dimblend.experience.compat.create.DeployerUnpackingHandler::register);
        }
        if (ModList.get().isLoaded("create") && ModList.get().isLoaded("hardcore_nvg")) {
            event.enqueueWork(dimblend.experience.compat.create.NvgGogglesCompat::register);
        }
        // 批次 1220 R3-B：军刀台应力影响 64 SU/RPM（256 RPM = 16384 SU）。必须在注册表冻结后的
        // setup 阶段按方块 id 取 create_sabers:saber_table 再登记进 Create 的 BlockStressValues.IMPACTS。
        if (ModList.get().isLoaded("create_sabers") && ModList.get().isLoaded("create")) {
            event.enqueueWork(dimblend.experience.compat.createsabers.SaberTableStressRegistration::register);
        }
        if (ModList.get().isLoaded("aeronautics_utility_objects") && ModList.get().isLoaded("create")) {
            event.enqueueWork(dimblend.experience.compat.create.AddonStressRegistration::registerMissingImpacts);
        }
    }

    private static void onRegisterGameTests(RegisterGameTestsEvent event) {
        if (Boolean.getBoolean("dimblend.test.batch1207")) {
            GlobalTestReporter.replaceWith(new LogTestReporter() {
                @Override
                public void onTestSuccess(GameTestInfo test) {
                    LOGGER.info("GameTest passed: {}", test.getTestName());
                }

                @Override
                public void onTestFailed(GameTestInfo test) {
                    super.onTestFailed(test);
                    LOGGER.debug("GameTest failure stack: {}", test.getTestName(), test.getError());
                }
            });
            event.register(dimblend.experience.gametest.Batch1207ColdSweatGameTests.class);
        }
        if (Boolean.getBoolean("dimblend.test.supplementDeath") && ModList.get().isLoaded("solcarrot")) {
            if (ModList.get().isLoaded("kaleidoscope_grilling")) {
                event.register(dimblend.experience.gametest.BackpackTotemGameTests.class);
            } else {
                event.register(dimblend.experience.gametest.BackpackTotemGameTests.WithoutPowder.class);
            }
        }
        // DollStockKeeperGameTests 由下面的 Create 门控统一注册一次：合并后该类同时覆盖
        // 上游代理坐垫与真实 DollEntity 两种管理员，缺玩偶时各用例自行 SKIP，不再重复注册。
        if (Boolean.getBoolean("dimblend.supplementTests") && ModList.get().isLoaded("dimblend")
                && ModList.get().isLoaded("simulated")) {
            event.register(dimblend.experience.gametest.SupplementCompassGameTests.class);
        }
        event.register(DblAdvancementsGameTests.class);
        event.register(dimblend.experience.gametest.BedRestGameTests.class);
        if (ModList.get().isLoaded("yet_another_thirst")) {
            event.register(dimblend.experience.gametest.ThirstBedRestGameTests.class);
            event.register(dimblend.experience.gametest.WaterSourcePurityGameTests.class);
        }
        if (ModList.get().isLoaded("createdieselgenerators") && ModList.get().isLoaded("fluid")
                && ModList.get().isLoaded("yet_another_thirst") && ModList.get().isLoaded("create_connected")
                && ModList.get().isLoaded("sable")) {
            event.register(dimblend.experience.gametest.BatchWaterCompatGameTests.class);
        }
        // 1203 批次：粗深银块石镐档、森罗厨房米饭返碗。各入口按对应模组在场注册，
        // 缺模组时连类都不注册，避免留下 SKIP 假绿。
        if (ModList.get().isLoaded("eternal_starlight")) {
            event.register(dimblend.experience.gametest.Batch1203CompatibilityGameTests.RawDeepsilver.class);
        }
        if (ModList.get().isLoaded("kaleidoscope_cookery")) {
            event.register(dimblend.experience.gametest.Batch1203CompatibilityGameTests.CookedRice.class);
        }
        // G3 有限水与冰放置测试只用原版类型，无条件注册
        if (ModList.get().isLoaded("yet_another_thirst")) {
            event.register(dimblend.experience.gametest.BowlGameTests.class);
            if (ModList.get().isLoaded("kaleidoscope_cookery")) {
                event.register(dimblend.experience.gametest.BowlGameTests.Cookery.class);
            }
            if (ModList.get().isLoaded("kaleidoscope_chinesefood")) {
                event.register(dimblend.experience.gametest.BowlGameTests.Rack.class);
            }
        }

        event.register(LimitedWaterGameTests.class);
        event.register(dimblend.experience.gametest.SurvivalWaterlogGameTests.class);
        event.register(dimblend.experience.gametest.FlintIgnitionGameTests.class);
        if (ModList.get().isLoaded("dimblend_blocks")) {
            event.register(dimblend.experience.gametest.Batch1207LootAndIceGameTests.class);
            // 脆冰拾取/背包转换：夹具要求 dimblend_blocks:fragile_ice 已在注册表（与上面同一前提）。
            event.register(dimblend.experience.gametest.FragileIcePickupGameTests.class);
        }
        // A10 战利品地图过滤只碰原版战利品类型，无条件注册
        event.register(LootMapFilterGameTests.class);
        // GameTest 引用 Create 的 CopycatPanel/BE/机械手假玩家，仅 Create 在场时注册，避免无 Create 环境类加载失败
        if (ModList.get().isLoaded("create")) {
            event.register(CopycatObsidianHardnessGameTests.class);
            event.register(DeployerIcePlacementGameTests.class);
            if (ModList.get().isLoaded("dimblend_blocks")) {
                event.register(dimblend.experience.gametest.Batch1207CreateIceGameTests.class);
            }
            event.register(ItemDrainPipeRefillGameTests.class);
            event.register(ItemDrainHudSyncGameTests.class);
            event.register(ItemDrainGrowthFireGameTests.class);
            event.register(ItemDrainNetherEvaporationGameTests.class);
            // Sable 载具上的下界蒸发路径另需 Sable 类可加载
            if (ModList.get().isLoaded("sable")) {
                event.register(ItemDrainNetherEvaporationSableGameTests.class);
            }
            event.register(KineticComponentScanGameTests.class);
            event.register(KineticUnloadedShareGameTests.class);
            event.register(SlidingDoorPairingGameTests.class);
            event.register(CdgKineticOverloadGameTests.class);
            event.register(TrainHornGameTests.class);
            // 玩偶售货员：目标类来自 Create，Doll 只按注册名访问，缺 Doll 时各用例自己
            // SKIP 并打 WARN（不是不注册），所以只按 Create 门控。
            event.register(DollStockKeeperGameTests.class);
            // 保险库存量读数：贴非主控段读整台多结构的 capability 路径（Create 本体提供方块）
            event.register(dimblend.experience.gametest.VaultDisplaySourceGameTests.class);
        }
        if (ModList.get().isLoaded("create_connected")) {
            event.register(LinkedTransmitterGameTests.class);
        }
        // 引用 Sable 类：仅 Sable 在场时注册（dev 下 localRuntime 常驻）
        if (ModList.get().isLoaded("sable")) {
            event.register(SableBiomeProjectionGameTests.class);
            event.register(SableVoidFitGameTests.class);
            event.register(SableLavaMeltGameTests.class);
            event.register(dimblend.experience.gametest.SableWaterClearGameTests.class);
            event.register(SableSpeedAdvancementGameTests.class);
            // 另引用 Create: Fluid 类：dev 下 -PwithFluid
            if (ModList.get().isLoaded("fluid")) {
                event.register(GutterOutletBiomeProjectionGameTests.class);
            }
        }
        // 引用 CDG 类：仅 CDG 在场（dev 下 -PwithCdg）时注册
        if (ModList.get().isLoaded("createdieselgenerators")) {
            event.register(CdgPlacementGuardGameTests.class);
            event.register(CdgTankCapacityGameTests.class);
            event.register(dimblend.experience.gametest.CdgSmallEngineBalanceGameTests.class);
            event.register(dimblend.experience.gametest.KineticShutdownSyncGameTests.class);
            event.register(dimblend.experience.gametest.CdgIgnitionGameTests.class);
            event.register(TrainHornCdgGameTests.class);
            if (ModList.get().isLoaded("create") && ModList.get().isLoaded("dimblend_blocks")) {
                event.register(dimblend.experience.gametest.Batch1207PumpjackGameTests.class);
            }
        }
        // 引用 CCA 类：仅 CCA 在场（dev 下 -PwithCca）时注册
        if (ModList.get().isLoaded("createaddition")) {
            event.register(TrainHornCcaGameTests.class);
        }
        // 引用 Create: Fire Fighting Add 类：仅该 addon 在场（dev 下 -PwithFireHose）时注册
        if (ModList.get().isLoaded("createfirefightingadd")) {
            event.register(FireHoseDropGameTests.class);
            // 脏水直推白名单/护目镜：水带与 YAT 同时在场才有意义（dev 下 -PwithFireHoseWater）
            if (ModList.get().isLoaded("create") && ModList.get().isLoaded("yet_another_thirst")) {
                event.register(dimblend.experience.gametest.FireHoseWaterGameTests.class);
                event.register(dimblend.experience.gametest.WaterIntakeVoidGameTests.class);
            }
        }
        if (ModList.get().isLoaded("simurail")) {
            event.register(dimblend.experience.gametest.SimurailBogeyInteractionGameTests.class);
            // 批次 1204 持续刹车声：引用 Simurail 车架与 core 的 TrainBrakeService，
            // 只在 simurail 在场时注册（真实测试夹具另需 -PwithChassis 带上 core）。
            event.register(dimblend.experience.gametest.TrainBrakeSoundGameTests.class);
        }
        if (ModList.get().isLoaded("dndecor") && ModList.get().isLoaded("sable")) {
            event.register(dimblend.experience.gametest.FrontlightActivationGameTests.class);
            // G11 观察者烈焰人：入口/退出/掉落/标记岩浆/无热源，同样需要 DnDecor 的可激活前灯
            if (ModList.get().isLoaded("create")) {
                event.register(dimblend.experience.gametest.ObserverBlazeGameTests.class);
            }
        }
        // E5c：万用表本体 / 信标重量只在原版 + tag 类型上断言，按需要的前置门控注册。
        // 万用表外层两例（注册体属性、手持不算装备）不引用 ColdSweat 类型，无条件注册；
        // SoulspringLamp / WithColdSweat 直接 import ColdSweat 类型，缺模组连类都不能加载。
        event.register(dimblend.experience.gametest.MultimeterGameTests.class);
        if (ModList.get().isLoaded("sable")) {
            // 信标 4 kpg 验证的是 #sable:super_heavy，Sable 缺席时该 tag 无从谈起
            event.register(dimblend.experience.gametest.BeaconMassGameTests.class);
        }
        if (ModList.get().isLoaded("cold_sweat")) {
            event.register(dimblend.experience.gametest.SoulspringLampGameTests.class);
            event.register(dimblend.experience.gametest.HearthSpreadNoPoisonGameTests.class);
            // 体温计等价用例引用 PlayerTempCap，且需要 Curios charm 槽
            if (ModList.get().isLoaded("curios")) {
                event.register(dimblend.experience.gametest.MultimeterGameTests.WithColdSweat.class);
            }
        }
        if (ModList.get().isLoaded("create") && ModList.get().isLoaded("sable")) {
            event.register(dimblend.experience.gametest.TrainConduitGameTests.class);
        }
        // F18 酒类耐久：组件原型 / 排除项 / 桶队列单瓶外放 / 旧栈拆分。该类没有 @GameTestHolder，
        // 必须显式注册（CopperTapGameTests 自带 holder，不能再注册一次，否则重复）。tavern 缺席时
        // 用例整体无意义，连类都不注册。
        if (ModList.get().isLoaded("kaleidoscope_tavern")) {
            event.register(dimblend.experience.gametest.WineDurabilityGameTests.class);
            event.register(dimblend.experience.gametest.RegionalCocktailGameTests.class);
            if (ModList.get().isLoaded("sable")) {
                event.register(dimblend.experience.gametest.TipsyMotionSicknessGameTests.class);
            }
            // 葡萄区域适宜性在移动载具上的行为：引用 Sable 刚体位姿与 dimblend 核心的区域车道，
            // tavern / dimblend / sable / create 齐备才注册（缺一都不加载本类）。
            if (ModList.get().isLoaded("dimblend") && ModList.get().isLoaded("sable")
                    && ModList.get().isLoaded("create")) {
                event.register(SableGrapeRegionGameTests.class);
            }
        }
        // E5a 水下持枪=空手：GameTest 引用 TaCZ 的 IGun/GunData fixture，仅 TaCZ 在场时注册
        if (ModList.get().isLoaded("tacz")) {
            event.register(dimblend.experience.gametest.UnderwaterGunGameTests.class);
        }
    }
}
