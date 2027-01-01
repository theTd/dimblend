package dimblend.experience.client;

import dimblend.experience.DimBlend;
import dimblend.experience.client.cdg.LighterDynamicLight;
import dimblend.experience.chassis.ChassisEvents;
import dimblend.experience.chassis.ChassisNetwork;
import dimblend.experience.chassis.ChassisSelection;
import dimblend.experience.compat.create.TrainHornNetwork;
import dimblend.experience.compat.simurail.BogeyJadeStatusSync;
import dimblend.experience.compat.simurail.ClientBogeyJadeStatus;
import dimblend.experience.compat.simurail.ClientDeadmanLatch;
import dimblend.experience.compat.simurail.ClientMinimumSpeedState;
import dimblend.experience.compat.simurail.MinimumSpeedSync;
import dimblend.experience.compat.simurail.TrainDeadmanNetwork;
import dimblend.experience.exploration.ClientFarCurseTier;
import dimblend.experience.exploration.ExplorationNetwork;
import dimblend.experience.nickname.ClientNicknames;
import dimblend.experience.nickname.NicknameNetwork;
import dimblend.experience.tuning.TuningNetwork;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 客户端入口：z256 进度条挂到原版盔甲层；断线复位同步下来的诅咒层级（游戏总线）。
 *
 * <p>本类挂在 <b>MOD 总线</b>（{@code @EventBusSubscriber(bus = MOD)}）：模型烘焙、
 * {@code FMLClientSetupEvent}、{@code SoundEngineLoadEvent} 都是 mod 事件。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class DimBlendClient {

    static {
        // 模组构造期（AutomaticEventSubscriber 扫描加载本类时）抢先向 Flywheel 登记套壳小齿轮局部模型，
        // 必须在 ModelEvent.RegisterAdditional 之前执行，否则 Flywheel 不会烘焙该 PartialModel。
        if (net.neoforged.fml.ModList.get() != null && net.neoforged.fml.ModList.get().isLoaded("create")) {
            dimblend.experience.client.compat.create.EncasedCogwheelPartialModels.init();
        }
    }

    // B&W 18 个排障器（*_pilot）视觉放大 125%：烘焙完成时按 blockstate key 换模型，物品图标不动。
    // 必须挂在本类这个 mod 总线 @EventBusSubscriber 上（mod 加载期就注册），不能等 onClientSetup：
    // ModelManager#reload 的第一次烘焙可能早于 FMLClientSetupEvent，那时再挂就漏掉首轮。
    @SubscribeEvent
    public static void onModifyBakingResult(net.neoforged.neoforge.client.event.ModelEvent.ModifyBakingResult event) {
        dimblend.experience.client.compat.bellsandwhistles.BellsAndWhistlesPilotModelInstaller
                .onModifyBakingResult(event);
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        ChassisNetwork.SCREEN_RECEIVER.install(ChassisScreen::apply);
        TuningNetwork.SNAPSHOT_RECEIVER.install(TuningClient::receive);
        TuningNetwork.PERF_REPORT_RECEIVER.install(TuningClient::receivePerfReport);
        dimblend.experience.advancement.guide.GuideUnreadNetwork.SYNC_RECEIVER.install(
                dimblend.experience.client.advancement.GuideUnreadHud::onSync);
        TrainDeadmanNetwork.LATCH_RECEIVER.install(payload -> ClientDeadmanLatch.set(payload.dim(), payload.carriages()));
        // 批次 1204：普通刹车持续声的 START/STOP 收件人（同一 registrar "3"）
        TrainDeadmanNetwork.BRAKE_SOUND_RECEIVER.install(TrainBrakeSoundClient::apply);
        TrainDeadmanNetwork.GLOBAL_SOUND_RECEIVER.install(TrainBrakeSoundClient::playGlobal);
        MinimumSpeedSync.ACTIVE_RECEIVER.install(ClientMinimumSpeedState::accept);
        BogeyJadeStatusSync.RECEIVER.install(ClientBogeyJadeStatus::accept);
        NicknameNetwork.SYNC_RECEIVER.install(payload -> ClientNicknames.replaceAll(payload.nicknames()));
        ExplorationNetwork.TIER_RECEIVER.install(payload -> ClientFarCurseTier.set(payload.tier()));
        // 批次 1219：击杀信息全局广播的客户端收件人（缺 tacz_kill_feed 时 receive 自己静默丢弃）
        dimblend.experience.compat.tacz.killfeed.KillFeedNetwork.BROADCAST_RECEIVER.install(
                dimblend.experience.compat.tacz.client.TaczKillFeedClient::receive);
        if (ChassisEvents.available()) {
            ChassisSelection.installClientTrackRule(ChassisClientTrackRule::matches);
        }
        if (net.neoforged.fml.ModList.get().isLoaded("create")) {
            TrainHornNetwork.HORN_RECEIVER.install(TrainHornClient::apply);
            dimblend.experience.compat.create.stockkeeperrequest.StockKeeperDraftNetwork.DRAFT_SYNC_RECEIVER
                    .install(dimblend.experience.compat.create.stockkeeperrequest.client.StockKeeperDraftClient::accept);
            // 思索条目按各自 mod 在场性逐条判断（simurail/create_connected/dndecor），
            // 所以这里只需要 Create 在场即可注册插件。
            event.enqueueWork(() -> net.createmod.ponder.foundation.PonderIndex.addPlugin(
                    new dimblend.experience.client.ponder.SupplementPonderPlugin()));
            // Batch 1231：为未挂接 KineticStats 的 Create 附属机械按原生格式补齐应力需求/容量提示
            event.enqueueWork(dimblend.experience.client.compat.create.AddonKineticStressTooltips::register);
        }
        if (net.neoforged.fml.ModList.get().isLoaded("sable")) {
            if (net.neoforged.fml.ModList.get().isLoaded("sodiumdynamiclights")) {
                event.enqueueWork(() -> dimblend.experience.client.sable.SablePlayerDynamicLight.register());
            }
            // Batch 1212：熔毁载具方块红色外框不依赖 Veil/Iris，只要 Sable 在场即注册。
            event.enqueueWork(dimblend.experience.client.headlight.SableLavaMeltOutlineRenderer::initialize);
        }
        if (net.neoforged.fml.ModList.get().isLoaded("deeperdarker")) {
            event.enqueueWork(dimblend.experience.client.headlight.SculkTransmitterOutlineRenderer::initialize);
        }
        if (net.neoforged.fml.ModList.get().isLoaded("sable")
                && net.neoforged.fml.ModList.get().isLoaded("veil")
                && !net.neoforged.fml.ModList.get().isLoaded("iris")) {
            event.enqueueWork(dimblend.experience.client.headlight.HeadlightRenderer::initialize);
        }
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(LinkedTransmitterDebugClient::tick));
        // 光剑常亮嗡鸣（q2_hum = R16_SLIDER）：只在 create_sabers 在场时挂监听，
        // 缺席的安装里连 SaberHumClient 都不会被类加载（方法引用在这个 lambda 里才链接）。
        if (net.neoforged.fml.ModList.get().isLoaded("create_sabers")) {
            event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(
                    dimblend.experience.client.compat.createsabers.SaberHumClient::tick));
        }
        // 光剑嗡鸣的 config 界面（Mods -> Config）：滑块/开关都写 dimblend_experience-client.toml，
        // 只有注册了 IConfigScreenFactory，ModListScreen 才会把 Config 按钮点亮。
        // NeoForge 默认的 ConfigurationScreen 把 DoubleValue 画成输入框，不是滑条，
        // 所以这里挂自己的界面，界面里再开一个口子进通用 TOML 面板。
        net.neoforged.fml.ModList.get().getModContainerById(DimBlend.MODID).ifPresent(container -> {
            net.neoforged.neoforge.client.gui.IConfigScreenFactory factory =
                    DimBlendExperienceConfigScreen::new;
            container.registerExtensionPoint(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class, factory);
        });
        // G8/G11 探照灯与观察者烈焰人的物品提示（纯客户端，按注册名判定，不解析第三方类型）
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(SearchlightTooltips::onItemTooltip));
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(SupplementTooltips::onItemTooltip));
        // Batch 0101：绑定诅咒与消失诅咒 DBL 改版机制说明（未装 enchdesc 时补显灰色说明行）
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(CurseDescriptionTooltips::onItemTooltip));
        // E5c 潮涌核心 / 信标：列车用法与重量两条灰字提示（只按原版物品判定，无第三方类型）
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(TrainUtilityTooltips::onItemTooltip));
        // 床：载具上照样能休息 + 只回血不跳时间（BlockItem + BedBlock 判定，不用 beds 物品标签）
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(BedTooltips::onItemTooltip));
        // 森罗酒馆：调酒物品描述补一条蓝色「区域特调 (**)」效果行。
        // 注册按酒馆在场性门控，第三方类型收在 RegionalCocktailTooltips.TavernItems 里惰性加载。
        if (net.neoforged.fml.ModList.get().isLoaded("kaleidoscope_tavern")) {
            event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(
                    dimblend.experience.compat.tavern.RegionalCocktailTooltips::onItemTooltip));
        }
        // CameraCapture 相机提示（同样只按注册名判定，不解析第三方类型）
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(CameraTooltips::onItemTooltip));
        // Batch 1212：壁炉位于列车上时的整车调温说明（纯注册名判定，Cold Sweat 缺席时永不命中）
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(HearthTooltips::onItemTooltip));
        // 森罗厨房：五个炉灶的燃料提示与茶壶的烧水/净水两行说明（纯注册名判定，缺席时永不命中）
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(
                dimblend.experience.client.cookery.CookeryItemTooltips::onItemTooltip));
        // R5：消防抽水机的虚空超频三行说明（纯注册名判定，Fire Fighting Add 缺席时永不命中）
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(
                dimblend.experience.client.compat.firefighting.WaterIntakeTooltips::onItemTooltip));
        // R2 P2-4：抽水机嗡鸣的死键清扫。机器的 tick 只在自己被 tick 时维护两张表，
        // 拆掉/区块卸载/换关卡之后就再也不来了——那条循环声道会永远挂在引擎里。
        // 只在 addon 在场时挂监听：缺席的安装里连 WaterIntakeVoidClient 都不会被类加载。
        if (net.neoforged.fml.ModList.get().isLoaded("createfirefightingadd")) {
            event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(
                    (net.neoforged.neoforge.client.event.ClientTickEvent.Post tick) ->
                            dimblend.experience.client.compat.firefighting.WaterIntakeVoidClient.pruneInactive()));
        }
        // Batch 1212：SOL 满饥饿度受限集合（S2C 位图）
        event.enqueueWork(() -> dimblend.experience.food.SolFoodPolicyNetwork.RECEIVER.install(
                dimblend.experience.food.SolFoodClientState::accept));
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(NvgTooltips::onItemTooltip));
        // 创造模式白色夜视仪：复用 hardcore_nvg 的 WhiteNvgRenderer（maxDamage == 0 恒走白贴图）。
        // curios / hardcore_nvg 的客户端类型只出现在 CreativeNvgClient 里；条件不成立时
        // 方法引用不会被链接，那个类也就不会被加载。
        if (net.neoforged.fml.ModList.get().isLoaded("curios")
                && net.neoforged.fml.ModList.get().isLoaded("hardcore_nvg")
                && dimblend.experience.item.creative.CreativeNvgItems.CREATIVE_WHITE_NVG != null) {
            event.enqueueWork(CreativeNvgClient::registerRenderer);
        }
        if (net.neoforged.fml.ModList.get().isLoaded("createdieselgenerators")) {
            if (net.neoforged.fml.ModList.get().isLoaded("sodiumdynamiclights")) {
                event.enqueueWork(LighterDynamicLight::register);
            }
            event.enqueueWork(() -> {
                NeoForge.EVENT_BUS.addListener(
                        dimblend.experience.client.cdg.OilScannerChunkBorderRenderer::onRenderLevelStage);
                NeoForge.EVENT_BUS.addListener(
                        dimblend.experience.client.cdg.CdgPumpjackTooltips::onItemTooltip);
            });
        }
        // E5c 万用表：日历帧接收槽（MultimeterHud 引用 ColdSweat 类型，仅在场时安装；
        // 未安装时 ClientPayloadReceiver 的默认 sink 是空操作，包照收不误）
        if (net.neoforged.fml.ModList.get().isLoaded("cold_sweat")) {
            dimblend.experience.compat.multimeter.MultimeterSeasonNetwork.RECEIVER
                    .install(dimblend.experience.client.MultimeterHud::acceptSeason);
            if (net.neoforged.fml.ModList.get().isLoaded("dimblend_blocks")
                    && net.neoforged.fml.ModList.get().isLoaded("create")
                    && net.neoforged.fml.ModList.get().isLoaded("sable")) {
                event.enqueueWork(dimblend.experience.client.compat.coldsweat.TrainHvacClientParticles::register);
            }
        }
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(
                dimblend.experience.compat.starlight.CrystalbornCatalystTooltips::onItemTooltip));
        if (net.neoforged.fml.ModList.get().isLoaded("eternal_starlight")) {
            // 合金炉自动模式：客户端状态缓存 + 覆盖层（按钮 / 幽灵过滤 / 拖拽涂抹），仅在 ES 在场时安装。
            dimblend.experience.compat.starlight.alloyfurnace.network.AlloyFurnaceAutoPayloads.SYNC_RECEIVER
                    .install(dimblend.experience.compat.starlight.alloyfurnace.client.AlloyFurnaceAutoClient::accept);
            // B4：客户端菜单（furnace == null）解析自动模式 / 乐观更新幽灵过滤的钩子。
            dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoService.installClientHooks(
                    dimblend.experience.compat.starlight.alloyfurnace.client.AlloyFurnaceAutoClient::autoMode,
                    dimblend.experience.compat.starlight.alloyfurnace.client.AlloyFurnaceAutoClient::setFilterLocal);
            event.enqueueWork(dimblend.experience.compat.starlight.alloyfurnace.client.AlloyFurnaceAutoOverlay::register);
        }
        // TACZ 弹匣余量 HUD：仅在 TACZ 在场时注册轮询。
        event.enqueueWork(() -> {
            if (net.neoforged.fml.ModList.get().isLoaded("tacz")) {
                dimblend.experience.compat.tacz.TaczReloadInspectClient.install();
            }
        });
        // 批次 1220：TaCZ 弹药「响度等级」物品描述（客户端配方索引，仅在 TACZ 在场时注册）。
        event.enqueueWork(() -> {
            if (net.neoforged.fml.ModList.get().isLoaded("tacz")) {
                dimblend.experience.compat.tacz.client.TaczAmmoLoudnessTooltipClient.register();
            }
        });
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(
                dimblend.experience.compat.coldsweat.ThermolithTooltips::onItemTooltip));
        // 相片拍摄地点 @ 标记：只导入 dimblend.api / dimblend.spyglass.api，
        // 因此三个 mod 都在场时才加载该 provider（缺席时类不解析）。
        event.enqueueWork(() -> {
            if (net.neoforged.fml.ModList.get().isLoaded("camerapture")
                    && net.neoforged.fml.ModList.get().isLoaded("dimblend")
                    && net.neoforged.fml.ModList.get().isLoaded("dimblend_spyglass")) {
                dimblend.experience.compat.camerapture.PhotoOriginHud.register();
            }
        });
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(
                (ClientPlayerNetworkEvent.LoggingOut logout) -> {
                    TuningClient.onLogout();
                    ClientFarCurseTier.reset();
                    ClientNicknames.reset();
                    ClientDeadmanLatch.reset();
                    if (net.neoforged.fml.ModList.get().isLoaded("tacz")) {
                        dimblend.experience.compat.tacz.TaczReloadInspectClient.resetAll();
                    }
                    ClientMinimumSpeedState.reset();
                    ClientBogeyJadeStatus.reset();
                    if (net.neoforged.fml.ModList.get().isLoaded("create")) {
                        TrainHornClient.reset();
                    }
                    if (net.neoforged.fml.ModList.get().isLoaded("create_sabers")) {
                        dimblend.experience.client.compat.createsabers.SaberHumClient.reset();
                    }
                    if (net.neoforged.fml.ModList.get().isLoaded("createfirefightingadd")) {
                        dimblend.experience.client.compat.firefighting.WaterIntakeVoidClient.reset();
                    }
                    if (net.neoforged.fml.ModList.get().isLoaded("cold_sweat")) {
                        dimblend.experience.client.MultimeterHud.reset();
                    }
                    if (net.neoforged.fml.ModList.get().isLoaded("eternal_starlight")) {
                        dimblend.experience.compat.starlight.alloyfurnace.client.AlloyFurnaceAutoClient.reset();
                    }
                    dimblend.experience.compat.connected.LinkedTransmitterDiagnostics.reset();
                    dimblend.experience.food.SolFoodClientState.clear();
                }));
    }

    /**
     * 音频引擎（重新）构造完成：{@code F3+T} 重载资源、切换音频输出设备都会走到这里。
     *
     * <p>{@code SoundEngineLoadEvent} 是 <b>MOD 总线</b>事件
     * （{@code net.neoforged.neoforge.client.event.sound.SoundEngineLoadEvent extends SoundEvent
     * implements IModBusEvent}，由 {@code SoundEngine} 构造器与 {@code SoundEngine#reload}
     * 各自 {@code ModLoader.postEvent(...)} 一次），所以挂在本类的 {@code bus = MOD} 订阅上。</p>
     *
     * <p>{@code SoundEngine#reload} 先 {@code destroy()} → {@code stopAll()} 清空
     * {@code tickingSounds}/{@code instanceToChannel}：我们的循环声从此不再被 tick，音量也不会
     * 再被推进，但 {@code SaberHumClient} 的 {@code ACTIVE} 仍会把它当成「在播」，
     * 于是重建后永远不会有新的嗡鸣。这里把缓存整批作废，下一客户端 tick 重新起播。</p>
     *
     * <p>第一次触发发生在 {@code Minecraft} 构造期（{@code ACTIVE} 必然是空的），
     * 因此整条路径都不碰 {@code Minecraft} 状态；{@code create_sabers} 缺席时也不加载该类。</p>
     */
    @SubscribeEvent
    public static void onLoadComplete(
            net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent event) {
        event.enqueueWork(() -> {
            if (net.neoforged.fml.ModList.get().isLoaded("create")
                    && net.neoforged.fml.ModList.get().isLoaded("createaddition")) {
                // 交流发电机再生制动黄铜套环 Flywheel 兼容（2026-12-28，B9）：CreateBlockEntityBuilder 在
                // FMLClientSetupEvent 注册 Flywheel 视觉；挂在 FMLLoadCompleteEvent 保证在所有模组的
                // FMLClientSetupEvent 完成后才包装 skipVanillaRender -> false，不受模组加载顺序影响。
                dimblend.experience.client.compat.cca.AlternatorCollarRenderer.registerVisualizer();
            }
        });
    }

    @SubscribeEvent
    public static void onSoundEngineLoad(
            net.neoforged.neoforge.client.event.sound.SoundEngineLoadEvent event) {
        if (net.neoforged.fml.ModList.get().isLoaded("create_sabers")) {
            dimblend.experience.client.compat.createsabers.SaberHumClient.onSoundEngineLoad();
        }
        if (net.neoforged.fml.ModList.get().isLoaded("createfirefightingadd")) {
            // 抽水机的嗡鸣是同一类"挂在 BE 上的循环声"：引擎重建后同样会变成不响的僵尸。
            dimblend.experience.client.compat.firefighting.WaterIntakeVoidClient.onSoundEngineLoad();
        }
    }

    @SubscribeEvent
    public static void onAddPackFinders(net.neoforged.neoforge.event.AddPackFindersEvent event) {
        ThermolithResourcePack.onAddPackFinders(event);
        // Create Sabers 命中挥砍声（q4_hit_sfx = NEW）：独立内置包钉在 TOP，
        // 只重写 swing1/2/3，点火/收刀（saber_on/saber_off）保持 create_sabers 原样。
        dimblend.experience.client.compat.createsabers.SaberSfxResourcePack.onAddPackFinders(event);
        // 五个森罗炉灶的焖烧态 blockstate 覆盖：钉在 TOP，独立于 mod 加载顺序压过上游 jar。
        dimblend.experience.compat.cookery.StoveSmolderingResourcePack.onAddPackFinders(event);
        // 安山漏斗贴图去红（Batch 1217 #9）：两个红石贴图 PNG 换成安山岩灰，同样钉在 TOP。
        dimblend.experience.compat.create.AndesiteFunnelTexturePack.onAddPackFinders(event);
        // Batch 1231：冷汗「寒冷→凉爽」、日历汉化、动力泵/高压水泵齿轮微缩覆盖包，钉在 TOP。
        dimblend.experience.client.compat.Batch1231ResourcePack.onAddPackFinders(event);
    }

    @SubscribeEvent
    public static void onRegisterDollRenderers(
            net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        if (net.neoforged.fml.ModList.get().isLoaded("createdieselgenerators")) {
            event.registerEntityRenderer(
                    dimblend.experience.compat.cdg.ExplosiveCanisters.PRIMED_CANISTER.get(),
                    net.minecraft.client.renderer.entity.TntRenderer::new);
        }
        if (net.neoforged.fml.ModList.get().isLoaded("create")) {
            event.registerBlockEntityRenderer(
                    dimblend.experience.compat.dolls.DollKeeperSeats.BLOCK_ENTITY.get(),
                    dimblend.experience.client.dolls.DollKeeperSeatRenderer::new);
            if (net.neoforged.fml.ModList.get().isLoaded("create_connected")) {
                event.registerBlockEntityRenderer(
                        dimblend.experience.compat.connected.mobdisplay.MobDisplayCatalystBlocks
                                .MOB_DISPLAY_CATALYST_ENTITY.get(),
                        dimblend.experience.compat.connected.mobdisplay.MobDisplayCatalystRenderer::new);
            }
        }
    }

    @SubscribeEvent
    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        // 睡眠变黑遮罩交还原版（2026-10-31 用户口径）：休息维度不再跳过 SLEEP_OVERLAY，
        // 闭眼时照常渐暗；4 秒后服务端自动起身，遮罩随原版起床退场。
        // 包住盔甲层、在盔甲行渲染完立刻画条，
        // render 内读到的 leftHeight 即盔甲行刚用过的值，不跨层漂移。
        event.wrapLayer(VanillaGuiLayers.ARMOR_LEVEL, layer -> (graphics, partialTick) -> {
            layer.render(graphics, partialTick);
            ZProgressHud.render(graphics);
        });
        // 创造下血量/盔甲/食物整组层被原版跳过、上面那个包裹永不触发，
        // 改包 HOTBAR（创造也渲染）回退绘制；生存/冒险由回退入口自行跳过防重画。
        event.wrapLayer(VanillaGuiLayers.HOTBAR, layer -> (graphics, partialTick) -> {
            layer.render(graphics, partialTick);
            ZProgressHud.renderCreativeFallback(graphics);
        });
        // hardcore_nvg 低电量渐褪：图层类引用其 PlayerVariables，仅在场时注册防类加载失败；
        // 挂在全部 HUD 层之下——只压暗世界画面，准星/快捷栏等 HUD 保持原亮度
        if (net.neoforged.fml.ModList.get().isLoaded("hardcore_nvg")) {
            event.registerBelowAll(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "nvg_battery_fade"),
                    NvgBatteryFadeLayer::render);
        }
        // E5c 万用表读数（时钟 + 日历）必须画在 ColdSweat 世界温度量规之上；图层内部自己判
        // 装备/配置/旁观/F1，不在这里重复。
        if (net.neoforged.fml.ModList.get().isLoaded("cold_sweat")) {
            event.registerAboveAll(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "multimeter_hud"),
                    dimblend.experience.client.MultimeterHud::render);
        }
        // 批次 1218：第 1 页 Excel 指引成就常驻左上角 HUD（原版右上角 toast 由 GuideUnreadClient 取消）
        event.registerAboveAll(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "guide_unread_hud"),
                dimblend.experience.client.advancement.GuideUnreadHud::render);
    }

    private DimBlendClient() {
    }
}
