package dimblend.experience.mixin;

import java.io.IOException;
import java.util.List;
import java.util.Set;

import com.mojang.logging.LogUtils;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;

/**
 * 按目标模组存在性过滤 mixin：第三方目标类缺失时该 mixin 不应用，
 * 保证"单独安装本模组不崩"（横切约定）。映射：mixin 类名 → 必须在场的模组 id。
 * 未列出的 mixin（原版目标）无条件应用。
 */
public class DimBlendMixinPlugin implements IMixinConfigPlugin {

    private static final Logger LOGGER = LogUtils.getLogger();

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        // 批次 0102：暮色保管符咒停用原版保物品、柴油机消音器 Shift 概要第二行
        if (mixinClassName.endsWith(".compat.twilightforest.TwilightCharmOfKeepingMixin")) {
            return isLoaded("twilightforest") && classPresent("twilightforest.events.CharmEvents");
        }
        if (mixinClassName.endsWith(".client.compat.cdg.SilencerTooltipMixin")) {
            return isLoaded("createdieselgenerators") && isLoaded("create")
                    && classPresent("com.simibubi.create.foundation.item.ItemDescription");
        }
        // 批次 0101：管道叶轮机真实输液与流体白名单、模拟传动器超速钳制、追逐末影龙击杀钩子
        if (mixinClassName.endsWith(".compat.create.FluidNetworkPipelineFlowMixin")) {
            return isLoaded("create") && isLoaded("createfirefightingadd")
                    && classPresent("com.simibubi.create.content.fluids.FluidNetwork");
        }
        if (mixinClassName.endsWith(".compat.firefightingadd.PipelineTurbineFlowGateMixin")) {
            return isLoaded("createfirefightingadd") && isLoaded("create")
                    && classPresent("com.mikoalopex.createfirefightingadd.content.kinetics.turbine.PipelineTurbineBlockEntity$TurbineFluidTransportBehaviour");
        }
        if (mixinClassName.endsWith(".compat.firefightingadd.PipelineTurbineReconcileMixin")) {
            return isLoaded("createfirefightingadd") && isLoaded("create")
                    && classPresent("com.mikoalopex.createfirefightingadd.content.kinetics.turbine.PipelineTurbineBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.simulated.AnalogTransmissionSpeedClampMixin")) {
            return isLoaded("simulated") && isLoaded("create")
                    && classPresent("dev.simulated_team.simulated.content.blocks.analog_transmission.AnalogTransmissionBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.dragonchase.ChaseDirectorDragonKillMixin")) {
            return isLoaded("dimblend_dragonchase")
                    && classPresent("dimblend.dragonchase.chase.ChaseAdvancements");
        }
        // 批次 1231：速度表/应力表无轴侧安山木板封堵、TaCZ 非持枪趴下、水瓶禁摆地面与动态结构
        if (mixinClassName.endsWith(".client.compat.create.GaugeVisualCapMixin")
                || mixinClassName.endsWith(".client.compat.create.GaugeRendererCapMixin")) {
            return isLoaded("create") && classPresent(targetClassName);
        }
        if (mixinClassName.endsWith(".client.compat.tacz.CrawlKeyMixin")
                || mixinClassName.endsWith(".client.compat.tacz.NonGunLocalCrawlMixin")
                || mixinClassName.endsWith(".compat.tacz.NonGunLivingCrawlMixin")) {
            return isLoaded("tacz") && classPresent(targetClassName);
        }
        if (mixinClassName.endsWith(".compat.tavern.VanillaBottlePlaceEventMixin")) {
            return isLoaded("kaleidoscope_tavern")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopetavern.event.VanillaBottlePlaceEvent");
        }
        if (mixinClassName.endsWith(".compat.tavern.TavernSurfacePlacementRuleMixin")) {
            return isLoaded("kaleidoscope_contraption") && isLoaded("kaleidoscope_tavern")
                    && classPresent("com.sshakusora.kaleidoscope_contraption.content.behaviour.placement.TavernSurfacePlacementRule");
        }
        // 批次 1230b：ColdSweat 2.4.2 壁炉扩散防占坑毒死（ASM 字节码门控，防 2.4.5 签名变更崩溃）
        if (mixinClassName.endsWith(".compat.coldsweat.HearthSpreadNoPoisonMixin")) {
            return isLoaded("cold_sweat") && hearthHasTickPaths242(targetClassName);
        }
        // 批次 1230b：铜机壳烟囱兼容 + 列车集中温控（锅炉/冷冻盒泵驱虚拟烟囱 + 槽位锁）
        if (mixinClassName.endsWith(".compat.coldsweat.HearthPumpHvacMixin")
                || mixinClassName.endsWith(".compat.coldsweat.BoilerPumpHvacMixin")
                || mixinClassName.endsWith(".compat.coldsweat.IceboxPumpHvacMixin")
                || mixinClassName.endsWith(".compat.coldsweat.BoilerBlockHvacMixin")
                || mixinClassName.endsWith(".compat.coldsweat.IceboxBlockHvacMixin")
                || mixinClassName.endsWith(".compat.coldsweat.SmokestackCopperFacingMixin")
                || mixinClassName.endsWith(".compat.coldsweat.BoilerContainerPumpLockMixin")
                || mixinClassName.endsWith(".compat.coldsweat.IceboxContainerPumpLockMixin")
                || mixinClassName.endsWith(".client.compat.coldsweat.BoilerScreenPumpLockMixin")
                || mixinClassName.endsWith(".client.compat.coldsweat.IceboxScreenPumpLockMixin")) {
            return isLoaded("cold_sweat") && classPresent(targetClassName);
        }
        // 批次 1230b：Create 应力表/转速表单端半轴 + 扳手停机编辑守卫
        if (mixinClassName.endsWith(".compat.create.GaugeBlockEntityShaftSideMixin")
                || mixinClassName.endsWith(".compat.create.DirectionalAxisGaugeShaftMixin")
                || mixinClassName.endsWith(".compat.create.GaugeBlockPlacementMixin")
                || mixinClassName.endsWith(".compat.create.WrenchItemKineticGuardMixin")
                || mixinClassName.endsWith(".client.compat.create.SingleAxisGaugeVisualMixin")
                || mixinClassName.endsWith(".client.compat.create.GaugeRendererHalfShaftMixin")) {
            return isLoaded("create") && classPresent(targetClassName);
        }
        // 批次 1230b：消防附属高压水泵/流量计恢复扳手旋转
        if (mixinClassName.endsWith(".compat.firefightingadd.FireFightingWrenchFixMixin")) {
            return isLoaded("createfirefightingadd") && isLoaded("create")
                    && classPresent("com.mikoalopex.createfirefightingadd.content.blocks.FireFightingWrenchableBlock");
        }
        // 批次 1230：ColdSweat 对数负温保号求幂修复 + 套壳小齿轮防穿模（Flywheel/BER）
        if (mixinClassName.endsWith(".compat.coldsweat.BlockTempModifierNegativeLogMixin")) {
            return isLoaded("cold_sweat")
                    && classPresent("com.momosoftworks.coldsweat.api.temperature.modifier.BlockTempModifier");
        }
        if (mixinClassName.endsWith(".client.compat.create.EncasedCogVisualMixin")) {
            return isLoaded("create")
                    && classPresent("com.simibubi.create.content.kinetics.simpleRelays.encased.EncasedCogVisual");
        }
        if (mixinClassName.endsWith(".client.compat.create.EncasedCogRendererMixin")) {
            return isLoaded("create")
                    && classPresent("com.simibubi.create.content.kinetics.simpleRelays.encased.EncasedCogRenderer");
        }
        if (mixinClassName.endsWith(".compat.connected.BasicBurnerFluidVesselMixin")) {
            return isLoaded("createlowheated") && isLoaded("create_connected") && classPresent(targetClassName);
        }
        if (mixinClassName.endsWith(".compat.create.PlatinumTankSteamEngineMixin")
                || mixinClassName.endsWith(".compat.create.PlatinumTankWhistleMixin")
                || mixinClassName.endsWith(".compat.create.PlatinumTankBoilerMixin")) {
            return isLoaded("create") && isLoaded("createpropulsion");
        }
        // 燃料电池重做（2026-12-28，Item 7）：目标是 createpropulsion 的珊瑚发电机与旧燃料提示
        if (mixinClassName.endsWith(".compat.propulsion.CoralGeneratorFuelCellMixin")) {
            return isLoaded("createpropulsion")
                    && classPresent("dev.propulsionteam.propulsionsimulated.content.platinum.CoralGeneratorBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.propulsion.CoralFuelTooltipProviderMixin")) {
            return isLoaded("createpropulsion")
                    && classPresent("dev.propulsionteam.propulsionsimulated.client.tooltip.CoralFuelTooltipProvider");
        }
        if (mixinClassName.startsWith("dimblend.experience.mixin.ignition.")) {
            String name = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
            if (name.equals("MaidGrillLighterMixin")) {
                return isLoaded("kaleidoscope_grilling") && isLoaded("touhou_little_maid")
                        && classPresent(targetClassName);
            }
            if (name.equals("LighterRenameTooltipMixin")) {
                return isLoaded("createdieselgenerators") && isLoaded("create") && classPresent(targetClassName);
            }
            String optionalMod = switch (name) {
                    case "WetlandBrazierLighterMixin" -> "wetland_whimsy";
                    case "CreteorLighterMixin" -> "eternal_starlight";
                    case "TwilightBrazierLighterMixin" -> "twilightforest";
                    case "FestiveFirecrackerLighterMixin", "KongmingLanternLighterMixin" -> "kaleidoscope_chinesefood";
                    case "DeepslateStoveLighterMixin" -> "kaleidoscope_sculk";
                    case "CandleGateauLighterMixin" -> "atmospheric";
                    case "GrillBlockLighterMixin", "GrillAutomationLighterMixin" -> "kaleidoscope_grilling";
                    case "BlazeBurnerLighterMixin", "DeployerLighterMixin" -> "create";
                    case "BeautifyCandelabraLighterMixin" -> "beautify";
                    case "MoonlightLightableLighterMixin" -> "moonlight";
                    case "CookeryStoveLighterMixin" -> "kaleidoscope_cookery";
                    case "LowHeatedBurnerLighterMixin" -> "createlowheated";
                    case "SprayIgnitionMixin" -> "createfirefightingadd";
                    case "LighterItemParityMixin", "LighterAutoExtinguishMixin", "CreeperLighterMixin", "CanisterBlockIgnitionMixin", "CanisterTntRendererMixin" -> "createdieselgenerators";
                    case "LighterSkinRendererMixin" -> "createdieselgenerators";
                    default -> null;
            };
            return optionalMod == null || isLoaded(optionalMod) && classPresent(targetClassName);
        }
        // create_item_drawers 兼容（漏斗跳过空槽入已有匹配槽 / 包裹原子解包）：
        // 目标是第三方 mod 的 storage 类，必须按模组在场性 + 各类字节码存在性过滤。
        if (mixinClassName.contains(".compat.createitemdrawers.")) {
            if (mixinClassName.endsWith(".DrawerItemHandlerMixin")) {
                return isLoaded("create_item_drawers") && isLoaded("create")
                        && classPresent("dev.emythiel.createitemdrawers.storage.DrawerItemHandler")
                        && classPresent("dev.emythiel.createitemdrawers.storage.DrawerStorage")
                        && classPresent("dev.emythiel.createitemdrawers.storage.DrawerSlot");
            }
            if (mixinClassName.endsWith(".DrawerUnpackingHandlerMixin")) {
                return isLoaded("create_item_drawers") && isLoaded("create")
                        && classPresent("dev.emythiel.createitemdrawers.storage.DrawerUnpackingHandler")
                        && classPresent("dev.emythiel.createitemdrawers.block.entity.DrawerStorageBlockEntity")
                        && classPresent("dev.emythiel.createitemdrawers.storage.DrawerStorage")
                        && classPresent("dev.emythiel.createitemdrawers.storage.DrawerSlot");
            }
            if (mixinClassName.endsWith(".DrawerSlotEnchantedBookMixin")) {
                return isLoaded("create_item_drawers")
                        && classPresent("dev.emythiel.createitemdrawers.storage.DrawerSlot");
            }
            if (mixinClassName.endsWith(".DrawerWailaEnchantmentMixin")) {
                return isLoaded("create_item_drawers") && isLoaded("jade")
                        && classPresent("dev.emythiel.createitemdrawers.compat.Waila$WailaDrawer");
            }
            return false;
        }
        if (mixinClassName.endsWith(".compat.coldsweat.ColdSweatIceDropsMixin")) {
            return isLoaded("cold_sweat")
                    && classPresent("com.momosoftworks.coldsweat.common.event.IceBreakingEvents");
        }
        // 光剑招架音（q5_block_sfx = ARC）：目标是原版 LivingEntity#hurt，但改的只是
        // create_sabers 光剑格挡那一条分支。模组缺席 → mixin 不应用（原版盾牌音不变）；
        // 模组在场但版本把 SaberBlockState 挪包/改名 → 按字节码存在性跳过，不启动即崩。
        if (mixinClassName.endsWith(".compat.createsabers.SaberMeleeBlockSoundMixin")) {
            return isLoaded("create_sabers")
                    && classPresent("leroidesafk.createsabers.item.SaberBlockState");
        }
        // 军刀台最低 256 RPM 门槛与护目镜提示（批次 1220 R3-B）：目标 BE 继承 Create 的
        // KineticBlockEntity（mixin 类也 extends 它），故必须 create_sabers 与 create 同时在场，
        // 且按目标类字节码存在性放行（版本挪包/改名时不启动即崩）。
        if (mixinClassName.endsWith(".compat.createsabers.SaberTableBlockEntityMixin")) {
            return isLoaded("create_sabers") && isLoaded("create")
                    && classPresent("leroidesafk.createsabers.block.SaberTableBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.create.CreateIceMovementMixin")) {
            return isLoaded("create")
                    && classPresent("com.simibubi.create.impl.contraption.BlockMovementChecksImpl");
        }
        if (mixinClassName.endsWith(".compat.create.CreateIceBreakMixin")) {
            return isLoaded("create")
                    && classPresent("com.simibubi.create.foundation.utility.BlockHelper");
        }
        if (mixinClassName.endsWith(".compat.cdg.PumpjackHoleBlockEntityMixin")) {
            return isLoaded("createdieselgenerators") && isLoaded("create")
                    && classPresent("com.jesz.createdieselgenerators.content.pumpjack.PumpjackHoleBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.cdg.PumpjackCrankBlockEntityMixin")) {
            return isLoaded("createdieselgenerators") && isLoaded("create")
                    && classPresent("com.jesz.createdieselgenerators.content.pumpjack.PumpjackCrankBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.cdg.PumpjackBearingBMovementMixin")) {
            return isLoaded("createdieselgenerators") && isLoaded("create")
                    && classPresent("com.jesz.createdieselgenerators.contraption.PumpjackBearingBMovementBehaviour")
                    && classPresent("com.jesz.createdieselgenerators.content.pumpjack.PumpjackBearingBlockEntity")
                    && classPresent("com.jesz.createdieselgenerators.content.pumpjack.PumpjackCrankBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.cdg.PumpjackBearingBlockEntityMixin")) {
            return isLoaded("createdieselgenerators") && isLoaded("create")
                    && classPresent("com.jesz.createdieselgenerators.content.pumpjack.PumpjackBearingBlockEntity")
                    && classPresent("com.jesz.createdieselgenerators.content.pumpjack.PumpjackCrankBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.cdg.PumpjackHoleWrenchMixin")) {
            return isLoaded("createdieselgenerators") && isLoaded("create")
                    && classPresent("com.jesz.createdieselgenerators.content.pumpjack.PumpjackHoleBlock");
        }
        if (mixinClassName.endsWith(".compat.cdg.PumpjackExplosionDropsMixin")) {
            return isLoaded("createdieselgenerators") && isLoaded("create")
                    && classPresent("net.minecraft.world.level.block.state.BlockBehaviour")
                    && classPresent("com.jesz.createdieselgenerators.content.pumpjack.PumpjackHoleBlockEntity");
        }
        // 机械手外部补货上限（批次 1228）
        if (mixinClassName.endsWith(".compat.create.DeployerItemHandlerRestockMixin")) {
            return isLoaded("create") && classPresent(targetClassName);
        }
        // 结构图解力分类合并（批次 1228）：屏幕 mixin 会把配置与数据包强转成两个 accessor，
        // 三者必须同进同退，因此逐一核对三个目标类；须排在下面的 .compat.simulated. 兜底组之前。
        if (mixinClassName.endsWith(".client.PonderIndexPortableEngineCleanupMixin")) {
            return isLoaded("simulated") && isLoaded("ponder")
                    && classPresent("net.createmod.ponder.foundation.PonderIndex");
        }
        if (mixinClassName.endsWith(".compat.simulated.PortableEngineInventoryAutomationMixin")) {
            return isLoaded("simulated")
                    && classPresent("dev.simulated_team.simulated.multiloader.inventory.SingleSlotContainer")
                    && classPresent("dev.simulated_team.simulated.content.blocks.portable_engine.PortableEngineInventory");
        }
        if (mixinClassName.endsWith(".compat.simulated.PortableEngineBlockInteractionMixin")) {
            return isLoaded("simulated") && isLoaded("create")
                    && classPresent("dev.simulated_team.simulated.content.blocks.portable_engine.PortableEngineBlock");
        }
        if (mixinClassName.contains(".compat.simulated.Diagram")) {
            return isLoaded("simulated") && isLoaded("sable")
                    && classPresent("dev.simulated_team.simulated.content.entities.diagram.screen.DiagramScreen")
                    && classPresent("dev.simulated_team.simulated.content.entities.diagram.DiagramConfig")
                    && classPresent("dev.simulated_team.simulated.network.packets.contraption_diagram.DiagramDataPacket");
        }
        if (mixinClassName.contains(".compat.simulated.")) {
            return isLoaded("simulated");
        }
        if (mixinClassName.contains(".compat.solcarrot.")) {
            return isLoaded("solcarrot");
        }
        // 沉浸式进食（food）的两条 SOL 桥：目标都是该 mod 自己的网络包处理类，
        // 版本不同可能改类名，所以除在场性外再按目标类字节码存在性过滤。
        if (mixinClassName.contains(".compat.food.")) {
            return isLoaded("food") && classPresent(targetClassName);
        }
        if (mixinClassName.endsWith(".compat.yat.SleepThirstSuspensionMixin")) {
            return isLoaded("yet_another_thirst");
        }
        if (mixinClassName.endsWith(".compat.dndecor.FrontlightSpotlightStateMixin")) {
            return isLoaded("dndecor");
        }
        if (mixinClassName.endsWith(".client.FrontlightBlockChangeMixin")) {
            return isLoaded("sable") && isLoaded("veil") && !isLoaded("iris");
        }
        // Slice 7A：模板口径修正不再被 Iris 拦下（装 Iris 时同样需要给 sable+veil 的 FBO 补齐模板位与解绑逻辑）。
        if (mixinClassName.endsWith(".client.VeilWrappedDepthStencilMixin")) {
            return isLoaded("sable") && isLoaded("veil");
        }
        if (mixinClassName.endsWith(".client.VeilFboStencilClearMixin")) {
            return isLoaded("sable") && isLoaded("veil")
                    && classPresent("foundry.veil.impl.client.render.framebuffer.LegacyAdvancedFboImpl");
        }
        if (mixinClassName.endsWith(".client.VeilDsaFboStencilClearMixin")) {
            return isLoaded("sable") && isLoaded("veil")
                    && classPresent("foundry.veil.impl.client.render.framebuffer.DSAAdvancedFboImpl");
        }
        if (mixinClassName.endsWith(".client.VeilVanillaWrapperStencilMixin")) {
            return isLoaded("sable") && isLoaded("veil")
                    && classPresent("foundry.veil.impl.client.render.wrapper.VanillaAdvancedFboWrapper");
        }
        if (mixinClassName.endsWith(".client.VeilMutableDepthStencilDetachMixin")) {
            return isLoaded("sable") && isLoaded("veil")
                    && classPresent("foundry.veil.impl.client.render.framebuffer.AdvancedFboMutableTextureAttachment");
        }
        if (mixinClassName.endsWith(".compat.tacz.TaCzScopeStencilCleanupMixin")) {
            return isLoaded("tacz")
                    && classPresent("com.tacz.guns.client.model.BedrockAttachmentModel");
        }
        if (mixinClassName.endsWith(".compat.tacz.TaczGunHudInspectMixin")) {
            return isLoaded("tacz")
                    && classPresent("com.tacz.guns.client.gui.overlay.GunHudOverlay");
        }
        if (mixinClassName.endsWith(".compat.tacz.TaczBulletClosedShulkerMixin")) {
            return isLoaded("tacz")
                    && classPresent("com.tacz.guns.entity.EntityKineticBullet");
        }
        // 批次 1219：击杀信息全局广播——全局开时抑制 tacz_kill_feed 的本地那条；两件套类都在场才启用
        if (mixinClassName.endsWith(".compat.tacz.TaczKillFeedLocalSuppressMixin")) {
            return isLoaded("tacz_kill_feed")
                    && classPresent("com.samir.taczkillfeed.TaczKillFeed")
                    && classPresent("com.samir.taczkillfeed.FeedState");
        }
        if (mixinClassName.endsWith(".compat.toolbelt.ToolBeltConfigBackpackGuardMixin")) {
            return isLoaded("toolbelt")
                    && classPresent("dev.gigaherz.toolbelt.ConfigData");
        }
        if (mixinClassName.endsWith(".compat.toolbelt.ToolBeltRadialMenuBackpackGuardMixin")) {
            return isLoaded("toolbelt")
                    && classPresent("dev.gigaherz.toolbelt.client.ClientEvents");
        }
        if (mixinClassName.endsWith(".compat.sophisticated.SmithingUpgradeContainerMixin")) {
            return isLoaded("sophisticatedcore")
                    && isLoaded("sophisticatedbackpacks")
                    && classPresent("net.p3pp3rf1y.sophisticatedbackpacks.upgrades.smithing.SmithingUpgradeContainer");
        }
        if (mixinClassName.endsWith(".compat.sophisticated.AnvilUpgradeInputSlotMixin")) {
            return isLoaded("sophisticatedcore")
                    && isLoaded("sophisticatedbackpacks")
                    && classPresent("net.p3pp3rf1y.sophisticatedbackpacks.upgrades.anvil.AnvilUpgradeContainer$PersistableAnvilMenu$1");
        }
        if (mixinClassName.endsWith(".compat.sophisticated.AnvilUpgradeNameSyncMixin")) {
            return isLoaded("sophisticatedcore")
                    && isLoaded("sophisticatedbackpacks")
                    && classPresent("net.p3pp3rf1y.sophisticatedbackpacks.upgrades.anvil.AnvilUpgradeContainer");
        }
        if (mixinClassName.endsWith(".compat.sophisticated.AnvilUpgradeTabNameMixin")) {
            return isLoaded("sophisticatedcore")
                    && isLoaded("sophisticatedbackpacks")
                    && classPresent("net.p3pp3rf1y.sophisticatedbackpacks.upgrades.anvil.AnvilUpgradeTab");
        }
        if (mixinClassName.contains(".compat.sophisticated.")) {
            return isLoaded("sophisticatedcore")
                    && classPresent("net.p3pp3rf1y.sophisticatedcore.common.gui.StorageContainerMenuBase");
        }
        if (mixinClassName.endsWith(".compat.dirtywater.GenericItemEmptyingDirtyWaterMixin")) {
            return isLoaded("yet_another_thirst") && isLoaded("create");
        }

        if (mixinClassName.endsWith(".compat.railways.PhantomSpriteManagerMixin")) {
            return isLoaded("railways") && isLoaded("dimblend")
                    && classPresent("com.railwayteam.railways.content.custom_tracks.phantom.PhantomSpriteManager");
        }
        if (mixinClassName.endsWith(".compat.railways.WideGaugeTrackCollisionMixin")
                || mixinClassName.endsWith(".compat.railways.PhantomWideGaugeTrackCollisionMixin")) {
            return isLoaded("railways") && isLoaded("create") && classPresent(targetClassName);
        }
        if (mixinClassName.endsWith(".compat.deeperdarker.SculkTransmitterItemMixin")) {
            return isLoaded("deeperdarker")
                    && classPresent("com.kyanite.deeperdarker.content.items.SculkTransmitterItem");
        }
        if (mixinClassName.endsWith(".compat.deeperdarker.SculkTransmitterCapabilityLockMixin")
                || mixinClassName.endsWith(".compat.deeperdarker.SculkTransmitterHopperLockMixin")) {
            return isLoaded("deeperdarker");
        }
        // Sable 的 vanilla 子层级区块网格需要补 Sodium 的动画贴图活跃标记；Sable 缺席时
        // 目标类不存在，mixin 不应用（Sodium 自身的动画剔除也就不影响任何子层级）。
        // 同一门控的两个粒子 mixin：绘制时按 renderPose 对齐被 Sable 子层级追踪的粒子
        // （渲染坐标口的 Particle mixin 与注入 ParticleEngine#render 的 mixin 必须同进同退，
        // 否则后者会拿不到 RenderPoseShiftable）。
        if (mixinClassName.endsWith(".client.SableSubLevelSpriteAnimationMixin")
                || mixinClassName.endsWith(".client.SableSingleBlockSpriteAnimationMixin")
                || mixinClassName.endsWith(".client.SableParticleRenderPoseMixin")
                || mixinClassName.endsWith(".client.SableParticleEngineRenderPoseMixin")
                || mixinClassName.endsWith(".client.SableCritParticleInitMixin")) {
            return isLoaded("sable");
        }
        if (mixinClassName.endsWith(".compat.create.CrushingWheelControllerParticleMixin")
                || mixinClassName.endsWith(".compat.create.CrushingWheelControllerBeParticleMixin")
                || mixinClassName.endsWith(".compat.create.CrushingWheelKineticEffectParticleMixin")
                || mixinClassName.endsWith(".compat.create.CrushingWheelRotationIndicatorMixin")) {
            return isLoaded("create") && isLoaded("sable");
        }
        if (mixinClassName.endsWith(".compat.sable.SableVoidFitBlockChangeMixin")) {
            return isLoaded("sable") && classPresent("dev.ryanhcode.sable.SableCommonEvents");
        }
        if (mixinClassName.endsWith(".compat.lootjournal.LootJournalPickupRenderMixin")) {
            return isLoaded("loot_journal")
                    && classPresent("dev.obscuria.lootjournal.client.renderer.PickupComponent");
        }
        if (mixinClassName.endsWith(".compat.lootjournal.LootJournalLayoutSanitizerMixin")) {
            return isLoaded("loot_journal")
                    && classPresent("dev.obscuria.lootjournal.client.renderer.layout.LayoutParser");
        }
        if (mixinClassName.endsWith(".compat.lootjournal.LootJournalItemIconRenderMixin")) {
            return isLoaded("loot_journal")
                    && classPresent("dev.obscuria.lootjournal.client.events.ItemPickupEvent");
        }
        if (mixinClassName.endsWith(".compat.connected.KineticBatteryLifecycleMixin")
                || mixinClassName.endsWith(".compat.connected.LinkHandlerEventHitMixin")
                || mixinClassName.endsWith(".compat.connected.LinkedItemUseOverridesMixin")
                || mixinClassName.endsWith(".compat.connected.InventoryBridgeRedstoneMixin")
                || mixinClassName.endsWith(".compat.connected.InventoryAccessPortRedstoneMixin")) {
            return isLoaded("create_connected");
        }
        // 消防水带放置/拆卸数量守恒：目标为 Create: Fire Fighting Add 的水带方块实体
        // 与放置包（该 addon 硬依赖 create，在场即蕴含 create 在场）
        if (mixinClassName.contains(".compat.firefightingadd.")) {
            return isLoaded("createfirefightingadd");
        }
        if (mixinClassName.endsWith(".compat.dragonsplus.FluidHatchDirectionMixin")) {
            return isLoaded("create_dragons_plus")
                    && classPresent("plus.dragons.createdragonsplus.common.fluids.hatch.FluidHatchBlock");
        }
        if (mixinClassName.endsWith(".compat.fluid.CopperTapCookeryFillMixin")) {
            return isLoaded("fluid") && isLoaded("kaleidoscope_cookery");
        }
        // 铜龙头只允许手动：目标类与「create:fluid」的运行包同名但必须按类存在性再确认，
        // 且这条精确分支必须在下面的 .compat.fluid. 兜底组之前，否则只会走 isLoaded("fluid")。
        if (mixinClassName.endsWith(".compat.fluid.CopperTapRedstoneMixin")) {
            return isLoaded("fluid") && classPresent("com.adonis.fluid.block.CopperTap.CopperTapBlock");
        }
        if (mixinClassName.endsWith(".compat.yat.CopperSinkBottlePurityMixin")) {
            return isLoaded("fluid") && isLoaded("yet_another_thirst");
        }
        if (mixinClassName.endsWith(".compat.yat.WaterBottleDrainPurityMixin")) {
            return isLoaded("create") && isLoaded("yet_another_thirst");
        }
        if (mixinClassName.contains(".compat.camerapture.")) {
            return isLoaded("camerapture");
        }
        if (mixinClassName.endsWith(".compat.tavern.BarrelJeiCategoryMixin")) {
            return isLoaded("kaleidoscope_tavern")
                    && isLoaded("jei")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopetavern.compat.jei.category.BarrelRecipeCategory");
        }
        if (mixinClassName.endsWith(".compat.tavern.BarrelEmiRecipeMixin")) {
            return isLoaded("kaleidoscope_tavern")
                    && isLoaded("emi")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopetavern.compat.emi.category.EmiBarrelRecipe");
        }
        if (mixinClassName.endsWith(".compat.tavern.BarrelReiCategoryMixin")) {
            return isLoaded("kaleidoscope_tavern")
                    && isLoaded("roughlyenoughitems")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopetavern.compat.rei.category.ReiBarrelRecipeCategory");
        }
        if (mixinClassName.endsWith(".compat.tavern.BarrelIngredientHandlerMixin")) {
            return isLoaded("kaleidoscope_tavern")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopetavern.blockentity.brew.BarrelBlockEntity$1");
        }
        if (mixinClassName.endsWith(".compat.tavern.BarrelRecipeMixin")) {
            return isLoaded("kaleidoscope_tavern")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopetavern.crafting.recipe.BarrelRecipe");
        }
        if (mixinClassName.endsWith(".compat.tavern.StorageCabinetPopMixin")
                || mixinClassName.endsWith(".compat.tavern.ShakerBlockPlacementMixin")
                || mixinClassName.endsWith(".compat.tavern.ShakerBlockEntityDurabilityMixin")) {
            return isLoaded("kaleidoscope_tavern") && classPresent(targetClassName);
        }
        // 葡萄生长减半（Batch 1212）：目标类是酒馆的作物/棚架方块，老版本没有。
        // 这条精确门控必须排在下面的 .compat.tavern. 兜底组之前——兜底只查 BarrelBlockEntity，
        // 那个类在旧版本里一直存在，起不到"目标类缺失就跳过"的作用，会直接
        // NoClassDefFoundError 崩在 mixin 应用期。
        if (mixinClassName.endsWith(".compat.tavern.GrapeCropGrowthHalvingMixin")
                || mixinClassName.endsWith(".compat.tavern.GrapeCropBonemealBlockMixin")) {
            return isLoaded("kaleidoscope_tavern")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopetavern.block.plant.GrapeCropBlock");
        }
        if (mixinClassName.endsWith(".compat.tavern.GrapevineTrellisGrowthHalvingMixin")
                || mixinClassName.endsWith(".compat.tavern.GrapevineTrellisBonemealMixin")) {
            return isLoaded("kaleidoscope_tavern")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopetavern.block.plant.GrapevineTrellisBlock");
        }
        if (mixinClassName.contains(".compat.tavern.")) {
            return isLoaded("kaleidoscope_tavern")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopetavern.blockentity.brew.BarrelBlockEntity");
        }
        if (mixinClassName.contains(".compat.starlight.alloyfurnace.")) {
            if (mixinClassName.endsWith(".AlloyFurnaceBlockEntityMixin")) {
                return isLoaded("eternal_starlight")
                        && classPresent("cn.leolezury.eternalstarlight.common.block.entity.AlloyFurnaceBlockEntity")
                        && classPresent("cn.leolezury.eternalstarlight.common.block.AlloyFurnaceBlock");
            }
            if (mixinClassName.endsWith(".AlloyFurnaceMenuMixin")) {
                return isLoaded("eternal_starlight")
                        && classPresent("cn.leolezury.eternalstarlight.common.item.menu.AlloyFurnaceMenu");
            }
            if (mixinClassName.endsWith(".AlloyFurnaceScreenMixin")) {
                return isLoaded("eternal_starlight")
                        && classPresent("cn.leolezury.eternalstarlight.common.client.gui.screen.AlloyFurnaceScreen");
            }
            // 批次 1220：停机冷却蓝焰 BER（客户端）——目标类与内部模型类都按字节码存在性过滤。
            if (mixinClassName.endsWith(".AlloyFurnaceRendererMixin")) {
                return isLoaded("eternal_starlight")
                        && classPresent("cn.leolezury.eternalstarlight.common.client.renderer.blockentity.AlloyFurnaceRenderer")
                        && classPresent("cn.leolezury.eternalstarlight.common.client.renderer.blockentity.AlloyFurnaceRenderer$AlloyFurnaceModel");
            }
        }
        if (mixinClassName.endsWith(".compat.starlight.CrystalbornCatalystPlacementMixin")) {
            return isLoaded("eternal_starlight") && isLoaded("sable");
        }
        if (mixinClassName.contains(".compat.starlight.")) {
            return isLoaded("eternal_starlight")
                    && classPresent("cn.leolezury.eternalstarlight.common.block.entity.CrystalbornCatalystBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.accessories.AccessoriesClientSurvivalMixin")) {
            return isLoaded("accessories")
                    && classPresent("io.wispforest.accessories.client.AccessoriesClient");
        }
        if (mixinClassName.endsWith(".compat.accessories.AccessoriesScreenOpenSurvivalMixin")) {
            return isLoaded("accessories")
                    && classPresent("io.wispforest.accessories.networking.server.ScreenOpen");
        }
        if (mixinClassName.endsWith(".compat.yat.VoidicWellPurityMixin")) {
            return isLoaded("voidscape")
                    && isLoaded("yet_another_thirst")
                    && classPresent("tamaized.voidscape.block.entity.WellBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.coldsweat.ThermolithBlockModeMixin")
                || mixinClassName.endsWith(".compat.coldsweat.ThermolithBlockEntityModeMixin")
                || mixinClassName.endsWith(".compat.coldsweat.ThermolithBlockEntityAccessor")) {
            return isLoaded("cold_sweat")
                    && classPresent("com.momosoftworks.coldsweat.common.block.ThermolithBlock")
                    && classPresent("com.momosoftworks.coldsweat.common.blockentity.ThermolithBlockEntity");
        }
        // CDG / CCA 的引擎类在版本之间搬过包：模组在场但目标类改名时按字节码存在性跳过，
        // 而不是让整包在启动期 NoClassDefFoundError（横切约定：单独安装本模组不崩）。
        if (mixinClassName.endsWith(".compat.cdg.CdgSmallEngineFuelTypeMixin")) {
            return isLoaded("createdieselgenerators")
                    && classPresent("com.jesz.createdieselgenerators.fuel_type.FuelType");
        }
        if (mixinClassName.endsWith(".compat.cdg.DieselEngineRampMixin")
                || mixinClassName.endsWith(".compat.cdg.HugeDieselEngineMixin")) {
            return isLoaded("createdieselgenerators") && classPresent(targetClassName);
        }
        // 1224 柴油机双端失步：停机整网同步（目标是 Create 本体）+ 客户端不扣油 + 运转音跟随转速
        if (mixinClassName.endsWith(".compat.create.KineticShutdownSyncMixin")) {
            return isLoaded("create")
                    && classPresent("com.simibubi.create.content.kinetics.base.KineticBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.cdg.CdgClientFuelDrainGuardMixin")
                || mixinClassName.endsWith(".compat.cdg.CdgEngineRpmAudioMixin")
                || mixinClassName.endsWith(".compat.cdg.DieselEngineTopShapeMixin")
                || mixinClassName.endsWith(".compat.cdg.DieselEngineTopValueBoxMixin")
                || mixinClassName.endsWith(".client.compat.cdg.DieselEngineTopPipeRendererMixin")) {
            return isLoaded("createdieselgenerators") && isLoaded("create") && classPresent(targetClassName);
        }
        if (mixinClassName.endsWith(".compat.cdg.DieselEngineSculkMixin")
                || mixinClassName.endsWith(".compat.cdg.ModularDieselSilencerBanMixin")) {
            return isLoaded("createdieselgenerators") && classPresent(targetClassName);
        }
        if (mixinClassName.endsWith(".compat.cca.ElectricMotorMixin")) {
            return isLoaded("createaddition") && classPresent(targetClassName);
        }
        // 巨型机单轴归属（2026-12-07）：引擎侧 getShaft 闸门 + 曲轴侧登记表收敛
        if (mixinClassName.endsWith(".compat.cdg.HugeDieselEngineSingleShaftMixin")
                || mixinClassName.endsWith(".compat.cdg.PoweredEngineShaftSingleEngineMixin")
                || mixinClassName.endsWith(".compat.cdg.CdgEngineTankCapacityMixin")
                || mixinClassName.endsWith(".compat.cdg.CdgModularEngineTankCapacityMixin")
                || mixinClassName.endsWith(".compat.cdg.EngineThrottleLockMixin")
                || mixinClassName.endsWith(".compat.cdg.ModularEngineRedstoneMixin")
                || mixinClassName.endsWith(".compat.cdg.CdgEngineGoggleFuelHintMixin")
                // 目标分别是 Create 的 GeneratingKineticBlockEntity 与 CDG 的巨型机，
                // handler 以 instanceof / 目标类限定三款柴油机，按 CDG 在场性过滤
                || mixinClassName.endsWith(".compat.cdg.CdgEngineStressBreakdownMixin")
                || mixinClassName.endsWith(".compat.cdg.CdgHugeEngineStressBreakdownMixin")
                || mixinClassName.endsWith(".compat.cdg.OilChunksSavedDataMixin")
                || mixinClassName.endsWith(".compat.cdg.OilScannerItemMixin")
                || mixinClassName.endsWith(".compat.cdg.EngineFuelGateMixin")) {
            return isLoaded("createdieselgenerators");
        }
        // Item 8（2026-12-28）：交流发电机转向架再生。AlternatorRegenMixin 直接引用
        // simurail 的 PhysicsBogeyBlockEntity，故要求 createaddition + simurail 双在场；
        // RegenKineticMixin 目标为 Create 的 KineticBlockEntity，handler 以 instanceof 门控、
        // 仅对 CCA 交流发电机生效，同门控。
        if (mixinClassName.endsWith(".compat.sable.SableLivingSleepTrackingMixin")
                || mixinClassName.endsWith(".client.compat.sable.SableSleepingCameraMixin")) {
            return isLoaded("sable") && classPresent("dev.ryanhcode.sable.Sable");
        }
        if (mixinClassName.endsWith(".compat.cca.AlternatorRegenMixin")
                || mixinClassName.endsWith(".compat.cca.AlternatorRegenKineticMixin")
                || mixinClassName.endsWith(".client.compat.cca.AlternatorCollarKineticRendererMixin")) {
            return isLoaded("createaddition") && isLoaded("simurail") && isLoaded("create")
                    && classPresent("com.mrh0.createaddition.blocks.alternator.AlternatorBlockEntity")
                    && classPresent("com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity")
                    && classPresent("com.simibubi.create.content.kinetics.base.KineticBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.cca.ElectricMotorSoundClientMixin")
                || mixinClassName.endsWith(".compat.cca.AlternatorIdleDrainMixin")
                || mixinClassName.endsWith(".compat.cca.AlternatorCapacityMixin")
                || mixinClassName.endsWith(".compat.cca.AlternatorOverstressLatchMixin")
                || mixinClassName.endsWith(".compat.cca.ElectricMotorGoggleMixin")
                // 目标是 Create 的 GeneratingKineticBlockEntity，但行为仅对 CCA 电动马达
                // 生效（handler instanceof 门控），故按 createaddition 在场性过滤
                || mixinClassName.endsWith(".compat.create.ElectricMotorGeneratorStatsMixin")
                // 目标是 Create 的 KineticBlockEntity，handler 以本 mod 接口 instanceof
                // 门控、仅对 CCA 交流发电机生效，同样按 createaddition 在场性过滤
                || mixinClassName.endsWith(".compat.create.AlternatorLatchSyncMixin")) {
            return isLoaded("createaddition");
        }
        // 车厢内不湿身：Cold Sweat 的 isRainingAt 用 canSeeSky 看世界方块柱，看不到
        // Sable 子层级车顶。判据复用 sable 的 SubLevelRainColumn，故除 Cold Sweat 外还要求
        // sable 在场且该版本带这个类——未打补丁的 sable 上不放行，否则 mixin 类加载即
        // NoClassDefFoundError（横切约定：单独安装本模组不崩）。
        if (mixinClassName.endsWith(".compat.coldsweat.RainWetnessShelterMixin")) {
            return isLoaded("cold_sweat") && classPresent("dev.ryanhcode.sable.util.SubLevelRainColumn");
        }
        if (mixinClassName.endsWith(".compat.coldsweat.HearthSablePlayerGateMixin")) {
            return isLoaded("cold_sweat")
                    && isLoaded("sable")
                    && classPresent("com.momosoftworks.coldsweat.common.blockentity.HearthBlockEntity")
                    && classPresent("dev.ryanhcode.sable.companion.SableCompanion")
                    && classPresent("dev.ryanhcode.sable.companion.SubLevelAccess");
        }
        if (mixinClassName.endsWith(".compat.simurail.PhysicsBogeyChaseBrakeMarkerMixin")) {
            return isLoaded("simurail") && isLoaded("dimblend");
        }
        if (mixinClassName.endsWith(".compat.create.stockkeeperrequest.StockKeeperRequestScreenDraftAndAddressMixin")
                || mixinClassName.endsWith(".compat.create.stockkeeperrequest.StockKeeperRequestScreenCtrlStepMixin")) {
            return isLoaded("create")
                    && classPresent("com.simibubi.create.content.logistics.stockTicker.StockKeeperRequestScreen");
        }
        if (mixinClassName.endsWith(".compat.create.StockKeeperRequestScreenOrderMixin")) {
            return isLoaded("create");
        }
        // SimuRail 调参面板经 catnip 的 ConfigBase$CValue 读写：catnip 来自 Create，目标类
        // 只有两者同时在场才存在，单独 SimuRail（缺 Create）时本 accessor 一律不应用。
        if (mixinClassName.endsWith(".compat.simurail.CatnipConfigValueAccessor")) {
            return isLoaded("simurail") && isLoaded("create");
        }
        // simurail 硬性依赖 sable（mods.toml required），在场性蕴含 sable 在场
        if (mixinClassName.endsWith(".compat.simurail.PhysicsBogeyInteractionMixin")
                || mixinClassName.endsWith(".compat.simurail.PhysicsBogeyBrakeSoundMixin")
                || mixinClassName.endsWith(".compat.simurail.PhysicsBogeyBrakeSignalCapMixin")
                || mixinClassName.endsWith(".compat.simurail.PhysicsBogeyDeadmanBrakeMixin")
                || mixinClassName.endsWith(".compat.simurail.PhysicsBogeyDeadmanStressMixin")
                || mixinClassName.endsWith(".compat.simurail.PhysicsBogeyLateralForceMixin")
                || mixinClassName.endsWith(".compat.simurail.PhysicsBogeyTrackSoundMixin")
                || mixinClassName.endsWith(".compat.simurail.PhysicsBogeyWideGaugeParticleMixin")
                || mixinClassName.endsWith(".compat.simurail.PhysicsBogeyDeadmanParticleMixin")
                || mixinClassName.endsWith(".compat.simurail.AutomaticCouplerRedstoneMixin")
                || mixinClassName.endsWith(".compat.simurail.AutomaticCouplerPartnerAccessor")
                || mixinClassName.endsWith(".compat.simurail.AutomaticCouplerChargeMixin")
                || mixinClassName.endsWith(".compat.simurail.AutomaticCouplerChargeParticleMixin")
                || mixinClassName.endsWith(".compat.simurail.AutomaticCouplerWrenchMixin")
                || mixinClassName.endsWith(".compat.simurail.AutomaticCouplerTypeAccessor")
                // E 组刹车零保持的轴/轨道访问器：引用 PhysicsBogeyAxle / TrackSegment / Frame3d /
                // Pose3dc，缺 SimuRail 时类都不存在，必须与其余 simurail mixin 同门控（否则
                // plugin 默认的 return true 会让 accessor 无条件应用）。
                || mixinClassName.endsWith(".compat.simurail.PhysicsBogeyAxleTrackAccessor")) {
            return isLoaded("simurail");
        }
        if (mixinClassName.endsWith(".compat.simurail.PhysicsBogeyOptionsStressCapMixin")) {
            return isLoaded("simurail")
                    && classPresent("com.crystaelix.simurail.content.bogey.PhysicsBogeyOptions");
        }
        if (mixinClassName.endsWith(".compat.simurail.PhysicsBogeySetOptionsNetworkSyncMixin")) {
            return isLoaded("simurail")
                    && isLoaded("create")
                    && classPresent("com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity")
                    && classPresent("com.simibubi.create.content.kinetics.KineticNetwork");
        }
        if (mixinClassName.endsWith(".compat.simurail.PhysicsBogeyPeripheralStressCapMixin")) {
            return isLoaded("simurail")
                    && isLoaded("create")
                    && isLoaded("computercraft")
                    && classPresent("com.crystaelix.simurail.compat.computercraft.peripheral.PhysicsBogeyPeripheral");
        }
        // 玩偶兼任售货员（两套管理员已合并为同一入口）：目标分属 Create（SeatBlock /
        // StockTickerInteractionHandler / StockTickerBlockEntity / StockKeeperRequestScreen）与
        // Kaleidoscope Doll（DollEntityItem），两端必须同时在场。只有 Create 时 Doll 的目标类
        // 不存在，整个包跳过，避免 mixin 应用即崩。client 侧同一 mixin 同时覆盖代理坐垫与
        // 真实 DollEntity，因此也走本判据，不再有单独的 client 后缀分支。
        if (mixinClassName.contains(".compat.create.stockkeeper.")) {
            return isLoaded("create") && isLoaded("kaleidoscope_doll");
        }
        // 分液池补水路径 2（网络焊死旧端点）：目标类与嵌套 accessor 都必须按字节码存在性过滤。
        // 这条精确门控排在下面的 create-only 大组之前——大组只查 isLoaded("create")，Create 版本
        // 漂移把 PipeConnection 改名/挪包时会直接 NoClassDefFoundError 崩在 mixin 应用期。
        if (mixinClassName.endsWith(".compat.create.PipeConnectionSourceRebindMixin")
                || mixinClassName.endsWith(".compat.create.PipeConnectionSourceRebindMixin$SideAccess")) {
            return isLoaded("create") && classPresent(targetClassName);
        }
        // 反向离合器转速匹配耦合（2026-12-28）：目标是 create_connected 的类，须两模组都在场
        if (mixinClassName.endsWith(".compat.create.InvertedClutchBlockMixin")
                || mixinClassName.endsWith(".compat.create.InvertedClutchBlockEntityMixin")) {
            return isLoaded("create_connected") && isLoaded("create") && classPresent(targetClassName);
        }
        // 离合器 / 反向离合器转速匹配耦合（2026-12-28）：三个 common mixin 的目标均为 Create 本体类
        // （ClutchBlockEntity / ClutchBlock / KineticBlockEntity），必须按 create 在场 + 目标类字节码存在过滤。
        if (mixinClassName.endsWith(".compat.create.ClutchBlockEntityMixin")
                || mixinClassName.endsWith(".compat.create.ClutchBlockMixin")
                || mixinClassName.endsWith(".compat.create.KineticBlockEntityClutchStateMixin")) {
            return isLoaded("create") && classPresent(targetClassName);
        }
        // 虚空超频要把父类字段 lastStressApplied 也写 0（handler 转成该 accessor 才能碰父类字段）。
        // 目标 KineticBlockEntity 只在 Create 在场时存在：无 Create 的安装里无条件应用会在
        // 启动期 NoClassDefFoundError（R2 P1-1）。先按模组在场、再按目标字节码存在性放行。
        if (mixinClassName.endsWith(".compat.create.KineticBlockEntityStressAccessor")) {
            return isLoaded("create")
                    && classPresent("com.simibubi.create.content.kinetics.base.KineticBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.create.ItemDrainIrrigationMixin")
                || mixinClassName.endsWith(".compat.create.ItemDrainGrowthBoostMixin")
                || mixinClassName.endsWith(".compat.create.ItemDrainNetherEvaporationMixin")
                || mixinClassName.endsWith(".compat.create.ItemDrainPipeRefillMixin")
                || mixinClassName.endsWith(".compat.create.FluidNetworkSourceRefreshMixin")
                || mixinClassName.endsWith(".compat.create.PipeConnectionSableSourceMixin$SourceAccessor")
                || mixinClassName.endsWith(".compat.create.ItemDrainHudSyncMixin")
                || mixinClassName.endsWith(".compat.create.ItemDrainGoggleMixin")
                || mixinClassName.endsWith(".compat.create.PortableEngineAttachMixin")
                || mixinClassName.endsWith(".compat.create.RotationPropagatorInvoker")
                || mixinClassName.endsWith(".compat.create.KineticNetworkUnloadedAccessor")
                || mixinClassName.endsWith(".compat.create.KineticUnloadedShareMixin")
                || mixinClassName.endsWith(".compat.create.KineticNetworkLedgerTraceMixin")
                || mixinClassName.endsWith(".compat.create.SteamEngineOverloadMixin")
                || mixinClassName.endsWith(".compat.create.SlidingDoorBlockMixin")
                || mixinClassName.endsWith(".compat.create.SlidingDoorBlockEntityMixin")
                || mixinClassName.endsWith(".compat.create.SlidingDoorRendererMixin")
                || mixinClassName.endsWith(".compat.create.GameRendererDoorOverhangMixin")
                || mixinClassName.endsWith(".compat.create.WhistleHornBlockMixin")
                || mixinClassName.endsWith(".compat.create.WhistleHornBlockEntityMixin")
                || mixinClassName.endsWith(".compat.create.WhistleHornClientMixin")
                || mixinClassName.endsWith(".compat.create.DisplayLinkUnlimitedItemMixin")
                || mixinClassName.endsWith(".compat.create.DisplayLinkUnlimitedTargetMixin")) {
            return isLoaded("create");
        }
        if (mixinClassName.endsWith(".compat.fluid.GutterOutletPrecipitationMixin")
                || mixinClassName.endsWith(".compat.fluid.GutterOutletBiomeProjectionMixin")
                || mixinClassName.endsWith(".compat.fluid.SmartGutterOutletBiomeProjectionMixin")
                || mixinClassName.endsWith(".compat.fluid.CopperSinkTankMixin")
                || mixinClassName.endsWith(".compat.fluid.CopperSinkDisplayMixin")
                || mixinClassName.endsWith(".compat.fluid.CopperTapLeakMixin")
                // R13 细雪桶排空不消耗内容：目标是 fluid 的嵌套类
                // PowderSnowBucketHandler$PowderSnowBucketFluidHandler，按模组在场性过滤
                || mixinClassName.endsWith(".compat.fluid.PowderSnowBucketDrainMixin")
                || mixinClassName.endsWith(".compat.fluid.CopperSinkTooltipSummaryMixin")) {
            return isLoaded("fluid");
        }
        // Batch 1212：Create 神秘转化分类的纯液体输出兜底（JEI 分类 setRecipe 只取 getRollableResults().get(0)）
        if (mixinClassName.endsWith(".client.compat.create.MysteriousItemConversionCategoryMixin")) {
            return isLoaded("create")
                    && isLoaded("jei")
                    && classPresent("com.simibubi.create.compat.jei.category.MysteriousItemConversionCategory")
                    && classPresent("com.simibubi.create.compat.jei.ConversionRecipe");
        }
        // 批次 1219：机械臂「预放置目标」修复 Layer B（客户端 tick 入口）；目标类只在 Create 在场时存在
        if (mixinClassName.endsWith(".client.compat.create.ArmInteractionPointHandlerMixin")) {
            return isLoaded("create")
                    && classPresent("com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPointHandler");
        }
        // ---- 2026-11-25 / 2026-12-12 批次新增门控（Slices 4 / 4B / 5 / 5B / 6 / 7C / F1 / F3） ----
        // BlockItem#place 禁令覆盖 Create 发电机、星辉水晶胎胚与 Voidscape 催熟机，只依赖原版 BlockItem + Sable。
        // Sable 的类本体也要在场：规则里直接调 sable 的子层级判定，缺类时 mixin 应用期就 NoClassDefFoundError。
        if (mixinClassName.endsWith(".compat.sable.CreateGeneratorPlacementBanMixin")) {
            return isLoaded("sable") && classPresent("dev.ryanhcode.sable.Sable");
        }
        if (mixinClassName.endsWith(".compat.sable.SimulatedThrustAdapterMixin")) {
            return isLoaded("sable") && isLoaded("createpropulsion") && classPresent(targetClassName);
        }
        if (mixinClassName.endsWith(".compat.sable.ThrusterPlacementMixin")
                || mixinClassName.endsWith(".compat.sable.ThrusterTickMixin")
                || mixinClassName.endsWith(".compat.sable.ThrusterControllerAccessor")) {
            return isLoaded("sable") && isLoaded("createpropulsion") && isLoaded("dimblend") && isLoaded("simurail")
                    && classPresent("dev.propulsionteam.propulsionsimulated.content.thruster.AbstractThrusterBlockEntity")
                    && classPresent("dimblend.api.SableBogeyCounts") && classPresent(targetClassName);
        }
        // Sable 推进组过滤和载具水源清除均只依赖 Sable。
        if (mixinClassName.endsWith(".compat.sable.ServerSubLevelThrustMixin")
                || mixinClassName.endsWith(".compat.sable.SableWaterClearMixin")
                || mixinClassName.endsWith(".compat.sable.SableCropClientPredictMixin")) {
            return isLoaded("sable") && classPresent("dev.ryanhcode.sable.Sable");
        }
        // 分液池补水路径 3：Sable 子层级上的 OpenEndedPipe（外层 + 内层 handler）输出坐标必须按当前位姿投影。
        // 两条 mixin 同一门控：内层 handler 把判定转交给外层实现的鸭子接口，只应用一条会 ClassCastException。
        if (mixinClassName.endsWith(".compat.create.OpenEndedPipeSableOutputPosMixin")
                || mixinClassName.endsWith(".compat.create.OpenEndFluidHandlerSableOutputPosMixin")) {
            return isLoaded("create")
                    && isLoaded("sable")
                    && classPresent("dev.ryanhcode.sable.Sable")
                    && classPresent(targetClassName);
        }
        if (mixinClassName.endsWith(".compat.create.PipeConnectionSableSourceMixin")
                || mixinClassName.endsWith(".compat.create.CreateWindmillBearingSableGuardMixin")
                || mixinClassName.endsWith(".compat.create.CreateWaterWheelSableGuardMixin")) {
            return isLoaded("create") && isLoaded("sable");
        }
        if (mixinClassName.endsWith(".compat.create.FluidValveBlockEntityMixin")
                || mixinClassName.endsWith(".compat.create.FluidValveVisualMixin")
                || mixinClassName.endsWith(".compat.create.SmartBlockEntityExhaustNbtMixin")
                || mixinClassName.endsWith(".compat.create.PoweredShaftBlockExhaustMixin")
                || mixinClassName.endsWith(".compat.create.SteamEngineExhaustGuardMixin")
                || mixinClassName.endsWith(".compat.create.AndesiteFunnelRedstoneMixin")
                || mixinClassName.endsWith(".compat.create.AndesiteFunnelPlacementMixin")
                || mixinClassName.endsWith(".compat.create.AndesiteFunnelInsertMixin")
                || mixinClassName.endsWith(".compat.create.AndesiteFunnelModeMixin")) {
            return isLoaded("create");
        }
        if (mixinClassName.endsWith(".compat.cdg.CdgBurnerAudioMixin")
                || mixinClassName.endsWith(".compat.cdg.CdgEnginePistonRepairMixin")
                || mixinClassName.endsWith(".compat.cdg.CdgPistonDamageDropMixin")
                || mixinClassName.endsWith(".compat.cdg.CdgPistonDamageRestoreMixin")
                || mixinClassName.endsWith(".compat.cdg.CdgPistonDamagedSyncMixin")) {
            return isLoaded("createdieselgenerators");
        }
        if (mixinClassName.endsWith(".compat.cca.LiquidBlazeBurnerSoundMixin")) {
            return isLoaded("createaddition");
        }
        if (mixinClassName.endsWith(".compat.cca.LiquidBlazeBurnerFuelMixin")) {
            return isLoaded("createaddition")
                    && classPresent("com.mrh0.createaddition.blocks.liquid_blaze_burner.LiquidBlazeBurnerBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.cca.SubLevelWireDistanceMixin")) {
            return isLoaded("createaddition") && isLoaded("sable")
                    && classPresent("dev.codex.sablecreateadditioncompat.SubLevelWireTransforms");
        }
        // 列车「列车电力跨接」：线轴在两个不同 Sable 载具子层级的大型接线器之间成功连线后授予。
        // 目标 WireSpool 是 CCA 类，CCA 缺席时不应用（按目标类字节码存在性再兜底）。
        if (mixinClassName.endsWith(".compat.cca.TrainElectricLinkWireSpoolMixin")) {
            return isLoaded("createaddition") && classPresent(targetClassName);
        }
        // 跨 Sable 子层级线缆加粗（2026-11-27）：目标是 CCA 的 WireNodeRenderer，只改客户端；
        // 需要 sable_createaddition_compat 提供子层级投影（跨载具连线才存在）。
        if (mixinClassName.endsWith(".client.compat.cca.CrossSableWireThicknessMixin")) {
            return isLoaded("createaddition") && isLoaded("sable")
                    && classPresent("dev.codex.sablecreateadditioncompat.SubLevelWireTransforms");
        }
        if (mixinClassName.endsWith(".compat.simurail.AutomaticCouplerWireBreakMixin")) {
            return isLoaded("simurail") && isLoaded("createaddition");
        }
        if (mixinClassName.endsWith(".compat.simurail.BogeySetOptionsSurvivalMixin")) {
            return isLoaded("simurail")
                    && classPresent("foundry.veil.api.network.handler.ServerPacketContext");
        }
        if (mixinClassName.endsWith(".compat.simurail.PhysicsBogeyAxleDiagramMixin")) {
            return isLoaded("simurail") && isLoaded("sable");
        }
        if (mixinClassName.endsWith(".compat.simurail.PhysicsBogeyZeroHoldMixin")
                || mixinClassName.endsWith(".compat.simurail.PhysicsBogeyAxleBrakeHoldMixin")
                || mixinClassName.endsWith(".compat.simurail.PhysicsBogeyMinimumSpeedParticleMixin")
                || mixinClassName.endsWith(".compat.simurail.BogeyOptionsScreenSurvivalMixin")
                || mixinClassName.endsWith(".compat.simurail.BogeyMenuScreenSurvivalMixin")) {
            return isLoaded("simurail");
        }
        if (mixinClassName.endsWith(".compat.jei.FluidTankRendererWaterPurityMixin")) {
            return isLoaded("jei") && classPresent("mezz.jei.library.render.FluidTankRenderer");
        }
        if (mixinClassName.endsWith(".compat.cookery.TeapotJeiCategoryMixin")) {
            return isLoaded("kaleidoscope_cookery") && isLoaded("jei");
        }
        if (mixinClassName.endsWith(".compat.cookery.TeapotEmiRecipeMixin")) {
            return isLoaded("kaleidoscope_cookery") && isLoaded("emi");
        }
        if (mixinClassName.endsWith(".compat.cookery.TeapotReiCategoryMixin")) {
            return isLoaded("kaleidoscope_cookery") && isLoaded("roughlyenoughitems");
        }
        if (mixinClassName.endsWith(".compat.cookery.FoodBiteAdvancementMixin")) {
            return isLoaded("kaleidoscope_cookery") && classPresent(targetClassName);
        }
        if (mixinClassName.endsWith(".compat.cookery.FoodBiteBlockSolMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.block.food.FoodBiteBlock");
        }
        if (mixinClassName.endsWith(".compat.cookery.FoodBiteThirstMixin")) {
            return isLoaded("yet_another_thirst")
                    && isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.block.food.FoodBiteBlock");
        }
        if (mixinClassName.endsWith(".compat.cookery.SculkFoodBiteThirstMixin")) {
            return isLoaded("yet_another_thirst")
                    && isLoaded("kaleidoscope_sculk")
                    && classPresent("org.kaleidoscope_sculk.block.FoodBiteBlock");
        }
        if (mixinClassName.endsWith(".compat.cookery.ContraptionFoodBiteThirstMixin")) {
            return isLoaded("yet_another_thirst")
                    && isLoaded("kaleidoscope_cookery")
                    && isLoaded("kaleidoscope_contraption")
                    && isLoaded("create")
                    && classPresent("com.sshakusora.kaleidoscope_contraption.content.behaviour.interaction.FoodBiteBlockMovingInteraction");
        }
        if (mixinClassName.endsWith(".compat.cookery.StoveBlockMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.StoveBlock");
        }
        if (mixinClassName.endsWith(".compat.cookery.SteamerBlockLidLockMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.SteamerBlock");
        }
        if (mixinClassName.endsWith(".compat.cookery.SteamerBlockNoBaseMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.SteamerBlock");
        }
        if (mixinClassName.endsWith(".compat.cookery.DeepslateStoveBlockMixin")) {
            return isLoaded("kaleidoscope_sculk")
                    && classPresent("org.kaleidoscope_sculk.block.DeepslateStoveBlock");
        }
        if (mixinClassName.endsWith(".compat.cookery.TeapotBlockEntityWaterBoilingMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.cookery.PotBlockEntityHeatMixin")
                || mixinClassName.endsWith(".compat.cookery.PotBlockEntitySingleIngredientMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.PotBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.cookery.StockpotBlockEntityHeatMixin")
                || mixinClassName.endsWith(".compat.cookery.StockpotBlockEntitySingleIngredientMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.cookery.TeapotBlockEntityHeatMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.cookery.SteamerBlockEntityHeatMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.SteamerBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.cookery.PotBlockSingleIngredientMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.PotBlock");
        }
        if (mixinClassName.endsWith(".compat.cookery.StockpotBlockSingleIngredientMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.StockpotBlock");
        }
        if (mixinClassName.endsWith(".compat.cookery.CookeryFluidUtilsPurityMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.util.FluidUtils");
        }
        if (mixinClassName.endsWith(".compat.cookery.TeapotItemWaterPurityMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.item.TeapotItem");
        }
        if (mixinClassName.endsWith(".compat.cookery.TeapotIngredientCountMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.crafting.recipe.TeapotRecipe");
        }
        if (mixinClassName.endsWith(".compat.cookery.TeapotIngredientRuleMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.cookery.TeapotFloatingTextMixin")) {
            return isLoaded("kaleidoscope_cookery")
                    && classPresent("com.github.ysbbbbbb.kaleidoscopecookery.client.render.block.TeapotBlockEntityRender");
        }
        if (mixinClassName.contains(".compat.cookery.")) {
            return isLoaded("kaleidoscope_cookery");
        }
        if (mixinClassName.endsWith(".compat.coldsweat.WaterskinDrinkPurityMixin")
                || mixinClassName.endsWith(".compat.coldsweat.WaterskinPurityMixin")) {
            return isLoaded("cold_sweat") && isLoaded("yet_another_thirst");
        }
        if (mixinClassName.endsWith(".compat.coldsweat.SoulspringLampItemMixin")
                || mixinClassName.endsWith(".compat.coldsweat.SoulLampTempModifierMixin")) {
            return isLoaded("cold_sweat")
                    && classPresent("com.momosoftworks.coldsweat.common.item.SoulspringLampItem");
        }
        // E5c 万用表：只在 ColdSweat + Curios 都在场、且目标类确实存在时放行
        if (mixinClassName.endsWith(".compat.coldsweat.MultimeterThermometerMixin")) {
            return isLoaded("cold_sweat")
                    && isLoaded("curios")
                    && classPresent("com.momosoftworks.coldsweat.common.capability.temperature.PlayerTempCap");
        }
        // E5c 车载潮涌核心：Create 的 ConduitBlockEntity 是主目标，Sable 提供子层级判定，
        // 两者缺一都不能放行（否则 plot 坐标/世界坐标会串）
        if (mixinClassName.endsWith(".compat.create.TrainConduitBlockEntityMixin")
                || mixinClassName.endsWith(".client.compat.create.TrainConduitGoggleMixin")) {
            return isLoaded("create")
                    && isLoaded("sable")
                    && classPresent("dev.ryanhcode.sable.Sable");
        }
        if (mixinClassName.endsWith(".compat.firefighting.WaterIntakePurityMixin")) {
            return isLoaded("createfirefightingadd") && isLoaded("yet_another_thirst");
        }
        if (mixinClassName.endsWith(".compat.firefighting.WaterIntakeVoidMixin")) {
            // 不要求 yet_another_thirst：虚空超频只管产量与应力，不盖章水质；
            // 盖章那一层（WaterIntakePurityMixin）自己会按 YAT 缺席跳过。
            return isLoaded("createfirefightingadd") && isLoaded("create")
                    && classPresent("com.mikoalopex.createfirefightingadd.content.fluids.water_intake.WaterIntakeBlockEntity");
        }
        if (mixinClassName.endsWith(".compat.firefighting.FluidTransportPressureEpochMixin")) {
            return isLoaded("create") && isLoaded("createfirefightingadd")
                    && classPresent(targetClassName);
        }
        if (mixinClassName.endsWith(".client.compat.aether.AetherInvisibilityKeyMixin")) {
            // 目标类在 aether 的 client 包里，专用服务端不存在；classPresent 双保险，
            // 免得某个整合包把 Aether 的客户端类裁掉后 @Pseudo 解析失败。
            return isLoaded("aether") && classPresent("com.aetherteam.aether.client.AetherKeys");
        }
        if (mixinClassName.contains(".compat.sophisticatedcore.")) {
            return isLoaded("sophisticatedcore") && isLoaded("yet_another_thirst");
        }
        if (mixinClassName.endsWith(".compat.yat.CauldronFluidHandlerPurityMixin")
                || mixinClassName.endsWith(".compat.yat.CopperTapCauldronPurityMixin")
                || mixinClassName.endsWith(".compat.yat.CopperTapWaterloggedPurityMixin")
                || mixinClassName.endsWith(".compat.yat.GutterOutletPurityMixin")
                || mixinClassName.endsWith(".compat.yat.GutterDrainerPurityMixin")) {
            return isLoaded("fluid") && isLoaded("create") && isLoaded("yet_another_thirst");
        }
        if (mixinClassName.endsWith(".compat.yat.VanillaFluidTargetsPurityMixin")
                || mixinClassName.endsWith(".compat.yat.FluidDrainingBehaviourPurityMixin")
                || mixinClassName.endsWith(".compat.yat.HosePulleyFluidHandlerPurityMixin")
                || mixinClassName.endsWith(".compat.yat.OpenEndedPipePurityMixin")) {
            return isLoaded("create") && isLoaded("yet_another_thirst");
        }
        if (mixinClassName.endsWith(".compat.yat.YatBucketPickupMixin")) {
            return isLoaded("yet_another_thirst") && yatHandlesBucketPickup(targetClassName);
        }
        if (mixinClassName.endsWith(".compat.yat.BucketPickupPurityMixin")
                || mixinClassName.endsWith(".compat.yat.CauldronPurityMixin")
                || mixinClassName.endsWith(".compat.yat.DispenseWaterPurityMixin")
                || mixinClassName.endsWith(".compat.yat.DrinkByHandFilterMixin")
                || mixinClassName.endsWith(".compat.yat.WaterPurityBlockPosMixin")
                || mixinClassName.endsWith(".compat.yat.WaterSourceGenerationMixin")
                || mixinClassName.endsWith(".compat.yat.WaterSourceChangeMixin")
                || mixinClassName.endsWith(".compat.yat.WaterConversionMixin")
                || mixinClassName.endsWith(".compat.yat.WaterPurityDrinkFilterMixin")) {
            return isLoaded("yet_another_thirst");
        }
        if (mixinClassName.endsWith(".compat.disenchantingtable.DisenchantmentHelperCurseMixin")) {
            return isLoaded("disenchanting_table")
                    && classPresent("neoforge.com.cursee.disenchanting_table.core.util.DisenchantmentHelper");
        }
        if (mixinClassName.endsWith(".compat.cosmeticarmor.CosmeticArmorBackpackBanMixin")) {
            return isLoaded("cosmeticarmorreworked")
                    && classPresent("lain.mods.cos.impl.inventory.ContainerCosArmor$3");
        }
        if (mixinClassName.endsWith(".compat.curios.CuriosContainerSurvivalMixin")) {
            return isLoaded("curios");
        }
        if (mixinClassName.endsWith(".compat.curios.CuriosHelperCreativeNvgMixin")) {
            return isLoaded("curios")
                    && isLoaded("hardcore_nvg")
                    && classPresent("top.theillusivec4.curios.common.CuriosHelper");
        }
        // P2：创造版 + 真品同戴时共享电池的优先级。目标类与 Curios API 都只在前置在场时存在。
        if (mixinClassName.endsWith(".compat.curios.NvgEquippedTickCreativePrecedenceMixin")) {
            return isLoaded("curios")
                    && isLoaded("hardcore_nvg")
                    && classPresent("net.mcreator.hardcorenvg.procedures.NvgEquippedTickProcedure");
        }
        if (mixinClassName.endsWith(".client.compat.curios.CuriosScreenSurvivalMixin")) {
            return isLoaded("curios")
                    && classPresent("top.theillusivec4.curios.client.gui.CuriosScreen");
        }
        // E5a 水下持枪=空手：全部 Underwater* mixin 只在 TaCZ 在场时启用。
        // 目标是原版类的条目 classPresent 恒真；TaCZ / SBM(JiJ) 目标类缺失时 classPresent
        // 返回 false，避免 NoClassDefFoundError。SBM 的 FirstPersonRenderHandler 由 TaCZ
        // 以 JarJar 带入，因此统一走 tacz 门控。
        if (mixinClassName.contains(".compat.tacz.Underwater")
                || mixinClassName.contains(".client.compat.tacz.Underwater")) {
            return isLoaded("tacz") && classPresent(targetClassName);
        }
        // Batch 1212 / W4b F1：TaCZ 偶发手部错位——手臂姿态改读实时手
        if (mixinClassName.endsWith(".client.compat.tacz.PlayerModelTaczHandAlignMixin")) {
            return isLoaded("tacz")
                    && classPresent("com.tacz.guns.api.client.other.KeepingItemRenderer");
        }
        // Batch 1216 / C4：TaCZ 独立枪声音量滑条（客户端，仅 TaCZ 在场时启用）
        if (mixinClassName.endsWith(".client.SoundOptionsScreenGunshotMixin")
                || mixinClassName.endsWith(".client.TaczGunshotSoundEngineMixin")) {
            return isLoaded("tacz");
        }
        if (mixinClassName.endsWith(".client.compat.tacz.TaczSoundPlayManagerGunshotMixin")) {
            return isLoaded("tacz")
                    && classPresent("com.tacz.guns.client.sound.SoundPlayManager");
        }
        if (mixinClassName.contains(".compat.tacz.AmmoMod")
                || mixinClassName.endsWith(".compat.gunsmith.AmmoModGunDurabilityMixin")) {
            if (!isLoaded("tacz") || !classPresent(targetClassName)) {
                return false;
            }
            if (mixinClassName.endsWith(".AmmoModAttachmentItemMixin")) {
                return isLoaded("gundb") && classPresent("mod.cdv.gdb.mixin.AttachmentItemMixin");
            }
            if (mixinClassName.endsWith(".AmmoModShotMixin")
                    || mixinClassName.endsWith(".AmmoModGunDurabilityMixin")) {
                return isLoaded("gundb") && classPresent("mod.cdv.gdb.GunDurability")
                        && classPresent("com.tacz.guns.item.ModernKineticGunScriptAPI");
            }
            if (mixinClassName.endsWith(".AmmoModAddonRefitMixin")) {
                return isLoaded("taczaddon");
            }
            return true;
        }
        if (mixinClassName.contains(".compat.gunsmith.")) {
            if (!isLoaded("tacz") || !isLoaded("gundb")) {
                return false;
            }
            if (mixinClassName.endsWith(".JeiGunsmithRepairPluginMixin")) {
                return isLoaded("jei") && classPresent("mod.cdv.gdb.jei.JeiRepairPlugin");
            }
            if (mixinClassName.endsWith(".AttachmentNoRepairMixin")) {
                return classPresent("mod.cdv.gdb.mixin.AttachmentItemMixin");
            }
            if (mixinClassName.endsWith(".GunsmithGunNoRepairMixin")
                    || mixinClassName.endsWith(".GunsmithReloadMagDurabilityMixin")) {
                return classPresent("mod.cdv.gdb.mixin.ModernKineticGunMixin");
            }
            if (mixinClassName.endsWith(".GunDurabilityFireMixin")) {
                return classPresent("mod.cdv.gdb.GunDurability");
            }
            if (mixinClassName.endsWith(".GunsmithUnjamSpeedMixin")) {
                return classPresent("mod.cdv.gdb.network.StartJamWorkerPacket");
            }
            if (mixinClassName.endsWith(".GunsmithGunLevelTooltipMixin")) {
                return classPresent("com.tacz.guns.client.tooltip.ClientGunTooltip");
            }
            return true;
        }
        // 批次 1220（Q5）：开口端管道向世界排任何水（净水 + 脏水）一律直接销毁——只依赖 Create，
        // 不依赖 YAT（所以必须排在下面 .compat.water. 兜底组之前）；目标为内层 handler，字符串门控。
        if (mixinClassName.endsWith(".compat.water.OpenEndedPipeWaterVoidMixin")) {
            return isLoaded("create")
                    && classPresent("com.simibubi.create.content.fluids.OpenEndedPipe")
                    && classPresent("com.simibubi.create.content.fluids.OpenEndedPipe$OpenEndFluidHandler");
        }
        // 消防水带的脏水直推闸门/护目镜文案（Slice 1）：目标为 Create: Fire Fighting Add 的水带方块实体，
        // 除 YAT 与 Create 外还必须有 addon 本身；addon 改名或版本不带该类时按字节码存在性跳过。
        // 这条精确分支必须排在下面的 .compat.water. 兜底组之前（兜底只查 YAT + 目标类存在）。
        if (mixinClassName.endsWith(".compat.water.FireHosePushWaterMixin")
                || mixinClassName.endsWith(".compat.water.FireHoseGogglesWaterMixin")) {
            return isLoaded("create") && isLoaded("yet_another_thirst") && isLoaded("createfirefightingadd")
                    && classPresent(targetClassName);
        }
        if (mixinClassName.contains(".compat.water.")) {
            if (!isLoaded("yet_another_thirst") || !classPresent(targetClassName)) {
                return false;
            }
            if (targetClassName.startsWith("com.simibubi.create.")
                    || mixinClassName.endsWith(".GoggleWaterOverlayMixin")) {
                return isLoaded("create");
            }
            return true;
        }
        // CopyFox 兼容（需求 5/6）：切边棱柱 / 居中切边棱柱的扳手拆除修复，以及全部 11 个
        // CopyFox 方块补回 .noOcclusion() 语义（修相邻方块面被剔除 / 透视）。目标在
        // copyfoxies-2.0.0.jar 内且不在编译类路径上，必须「模组在场 + 目标类字节码存在」
        // 才放行；缺席或版本改名时静默跳过，单独安装本模组不崩。
        if (mixinClassName.endsWith(".compat.copyfox.CopyfoxEdgeCutPrismMixin")) {
            return isLoaded("copyfoxies")
                    && classPresent("com.verr1.copyfoxies.content.copycat.edge_cut_prism.CopyFoxEdgeCutPrismBlock");
        }
        if (mixinClassName.endsWith(".compat.copyfox.CopyfoxEdgeCutCenteredPrismMixin")) {
            return isLoaded("copyfoxies")
                    && classPresent("com.verr1.copyfoxies.content.copycat.edge_cut_centered_prism.CopyFoxEdgeCutCenteredPrismBlock");
        }
        if (mixinClassName.endsWith(".compat.copyfox.CopyfoxOcclusionMixin")) {
            return isLoaded("copyfoxies");
        }
        if (mixinClassName.contains(".compat.bowls.")) {
            return applyBowlMixin(targetClassName);
        }
        if (mixinClassName.endsWith(".compat.cdg.CdgBurnerNoRedstoneSuperheatMixin")) {
            return isLoaded("createdieselgenerators") && classPresent(targetClassName);
        }
        if (mixinClassName.endsWith(".compat.creatorsword.SturdyDisenchantingMixin")
                || mixinClassName.endsWith(".compat.creatorsword.SturdyManualDisenchantingMixin")) {
            return isLoaded("disenchanting_table") && classPresent(targetClassName);
        }
        if (mixinClassName.endsWith(".compat.sodiumdynamiclights.CuriosCharmDynamicLightMixin")) {
            return isLoaded("sodiumdynamiclights")
                    && isLoaded("curios")
                    && classPresent("toni.sodiumdynamiclights.SodiumDynamicLights");
        }
        return true;
    }

    private static boolean applyBowlMixin(String target) {
        if (target.startsWith("net.minecraft.")) {
            return true;
        }
        String modId = switch (target) {
            case String name when name.startsWith("mezz.jei.") -> "jei";
            case String name when name.startsWith("org.kaleidoscope_sculk.") -> "kaleidoscope_sculk";
            case String name when name.startsWith("io.github.memorytoame.") -> "food";
            case String name when name.startsWith("mushroomvillagertrader.") -> "mushroom_villager_trader";
            case String name when name.startsWith("com.github.ysbbbbbb.kaleidoscopecookery.") -> "kaleidoscope_cookery";
            case String name when name.startsWith("com.sshakusora.kaleidoscope_contraption.") -> "kaleidoscope_contraption";
            case String name when name.startsWith("com.bmt.kaleidoscope_world_liquor.") -> "kaleidoscope_world_liquor";
            case String name when name.startsWith("com.bmt.kaleidoscope_chinesefood.") -> "kaleidoscope_chinesefood";
            case String name when name.startsWith("com.simibubi.create.") -> "create";
            default -> null;
        };
        return modId != null && isLoaded(modId) && classPresent(target);
    }

    /** 仅对 Cold Sweat 2.4.2 的 {@code HearthBlockEntity#tickPaths(II)V}（Set pathLookup/invalidPaths）启用防毒死修复。 */
    public static boolean hearthHasTickPaths242(String target) {
        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        if (hearthHasTickPaths242(target, contextLoader)) {
            return true;
        }
        ClassLoader pluginLoader = DimBlendMixinPlugin.class.getClassLoader();
        return pluginLoader != contextLoader && hearthHasTickPaths242(target, pluginLoader);
    }

    public static boolean hearthHasTickPaths242(String target, ClassLoader loader) {
        if (target == null || target.isEmpty() || loader == null) {
            return false;
        }
        String resource = target.replace('.', '/') + ".class";
        var url = loader.getResource(resource);
        if (url == null) {
            return false;
        }
        try (var input = url.openStream()) {
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            boolean hasTickPaths = false;
            for (var method : node.methods) {
                if ("tickPaths".equals(method.name) && "(II)V".equals(method.desc)) {
                    hasTickPaths = true;
                    break;
                }
            }
            if (!hasTickPaths) {
                return false;
            }
            boolean hasPathLookup = false;
            boolean hasInvalidPaths = false;
            for (var field : node.fields) {
                if ("pathLookup".equals(field.name) && "Ljava/util/Set;".equals(field.desc)) {
                    hasPathLookup = true;
                } else if ("invalidPaths".equals(field.name) && "Ljava/util/Set;".equals(field.desc)) {
                    hasInvalidPaths = true;
                }
            }
            return hasPathLookup && hasInvalidPaths;
        } catch (IOException e) {
            LOGGER.warn("Skipping HearthSpreadNoPoisonMixin: failed to read bytecode for {}", target, e);
            return false;
        }
    }

    // Both jars advertise 1.5.2. Only TrainTripWorld's build takes the bucket before BucketItem.use.
    private static boolean yatHandlesBucketPickup(String target) {
        String resource = target.replace('.', '/') + ".class";
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        var url = loader == null ? null : loader.getResource(resource);
        if (url == null) url = DimBlendMixinPlugin.class.getClassLoader().getResource(resource);
        if (url == null) {
            LOGGER.warn("Skipping YatBucketPickupMixin because bytecode for {} is unavailable ({})", target, resource);
            return false;
        }
        try (var input = url.openStream()) {
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            for (var method : node.methods) {
                if (!method.name.equals("onRightClickItem")) continue;
                for (var instruction : method.instructions) {
                    if (instruction instanceof MethodInsnNode call && call.name.equals("pickupBlock")
                            && call.owner.equals("net/minecraft/world/level/block/BucketPickup")) return true;
                }
            }
            return false;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot inspect YAT bucket pickup", e);
        }
    }

    private static boolean isLoaded(String modId) {
        return net.neoforged.fml.loading.FMLLoader.getLoadingModList().getModFileById(modId) != null;
    }

    /**
     * 目标类字节码资源是否真的存在；用于在"模组在场但版本不对"时跳过 mixin 而不是启动即崩。
     *
     * <p>严禁用 {@code Class.forName}（会在 {@code shouldApplyMixin} 阶段提前把目标类定义进
     * {@code TransformingClassLoader}，触发 {@code MixinTargetAlreadyLoadedException}），也严禁用
     * {@code IBytecodeProvider#getClassNode} 的 {@code runTransformers=false} 重载
     * （ModLauncher 的 {@code MixinLaunchPluginLegacy#getClassNode} 在不跑转换器时
     * 无条件抛 {@code IllegalArgumentException}，导致门控恒返回 {@code false}）。
     * 改走 {@code ClassLoader#getResource} 直接经 {@code ModuleClassLoader} 查 {@code .class}
     * 条目，不加载类、不跑转换器。</p>
     */
    public static boolean classPresent(String className) {
        if (className == null || className.isEmpty()) {
            return false;
        }
        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        if (classPresent(className, contextLoader)) {
            return true;
        }
        ClassLoader pluginLoader = DimBlendMixinPlugin.class.getClassLoader();
        return pluginLoader != contextLoader && classPresent(className, pluginLoader);
    }

    public static boolean classPresent(String className, ClassLoader loader) {
        if (className == null || className.isEmpty() || loader == null) {
            return false;
        }
        return loader.getResource(className.replace('.', '/') + ".class") != null;
    }

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, org.spongepowered.asm.mixin.extensibility.IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, org.spongepowered.asm.mixin.extensibility.IMixinInfo mixinInfo) {
    }
}
