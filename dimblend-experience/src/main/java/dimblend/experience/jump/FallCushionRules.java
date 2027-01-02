package dimblend.experience.jump;

import java.util.Collection;
import java.util.Set;

/**
 * 「落地二段跳 pro max」防缓冲落地判定的纯规则（零 Minecraft 依赖，便于单测）。
 *
 * <p>判定依据（基于 MC 1.21.1 原版源码 + TrainTripWorld 整合包全量 204 个模组字节码逐一核查）：</p>
 * <ul>
 *   <li><b>支撑面缓冲（{@link #isCushioningSupport}）</b>：落地踩在任何减免或免疫坠落伤害的方块上
 *       （含原版史莱姆块/干草块/床/蜂蜜块/细雪、可攀爬物/流体、整合包内所有减伤 {@code fallOn} 方块，
 *       以及未来新增模组中覆写了 {@code Block#fallOn} 且不在非缓冲白名单内的方块），一律不授予。</li>
 *   <li><b>穿行/陷落缓冲（{@link #isCushioningInside}）</b>：高空二段跳后在触地前穿过或落入
 *       蜘蛛网、甜浆果丛、细雪、蜂蜜块滑墙、可攀爬物、流体、整合包内所有调用
 *       {@code makeStuckInBlock}/{@code resetFallDistance} 的方块或消防滑杆附近，一律不授予。</li>
 *   <li><b>非缓冲 {@code fallOn} 白名单</b>：耕地（踩踏变泥土，1.0× 原伤）、滴水石锥/冰锥/尖刺
 *       （增伤）、海龟蛋（踩碎，1.0× 原伤）、Create 弹射置物台/黏贴器/风帆框架（1.0× 原伤）等
 *       不会缓冲坠落伤害的方块不误判。</li>
 * </ul>
 */
public final class FallCushionRules {

    /**
     * 与原版 {@code Entity#getOnPosLegacy()}（{@code getOnPos(0.2F)}）一致的探测深度：
     * 踩在地毯（0.0625）、活板门（0.1875）等薄覆盖物上时能穿透查到下方的干草块/史莱姆块；
     * 踩在完整方块（1.0）或半砖（0.5）上时不会误查到再往下一层的方块。
     */
    public static final double SUPPORT_SCAN_DEPTH = 0.2D;

    /** Create 风帆框架：复用 {@code SailBlock} 但 {@code frame=true} 时按 1.0× 结算原伤，不缓冲。 */
    public static final String CREATE_SAIL_FRAME_ID = "create:sail_frame";

    /** 暮色森林落叶：{@code entityInside} 仅在 {@code layers > 2} 时调用 {@code makeStuckInBlock} 重置下落距离。 */
    public static final String TWILIGHT_FALLEN_LEAVES_CLASS = "twilightforest.block.FallenLeavesBlock";

    /** Atmospheric 芦荟凝胶块：{@code entityInside} 仅在 {@code wet == false} 时调用 {@code makeStuckInBlock}。 */
    public static final String ATMOSPHERIC_ALOE_GEL_CLASS = "com.teamabnormals.atmospheric.common.block.AloeGelBlock";

    /** 已知覆写了 {@code Block#fallOn} 但不会缓冲坠落伤害（原伤或增伤）的方块类。 */
    static final Set<String> NON_CUSHION_FALL_ON_CLASSES = Set.of(
            "net.minecraft.world.level.block.FarmBlock",
            "net.minecraft.world.level.block.PointedDripstoneBlock",
            "net.minecraft.world.level.block.TurtleEggBlock",
            "net.potionstudios.biomeswevegone.world.level.block.custom.BWGFarmLandBlock",
            "com.aetherteam.aether.block.construction.AetherFarmBlock",
            "cn.leolezury.eternalstarlight.common.block.IcicleBlock",
            "net.redupro.mcd_d_nether.block.custom.SpikeBlock",
            "com.simibubi.create.content.logistics.depot.EjectorBlock",
            "com.simibubi.create.content.contraptions.chassis.StickerBlock"
    );

    /** 整合包已核实会通过 {@code fallOn} 减免或免疫坠落伤害的三方方块基类/具体类。 */
    static final Set<String> MODDED_FALL_ON_CUSHION_CLASSES = Set.of(
            "twilightforest.block.ArcticFurBlock",
            "twilightforest.block.CloudBlock",
            "com.simibubi.create.content.contraptions.bearing.SailBlock",
            "com.simibubi.create.content.contraptions.actors.seat.SeatBlock",
            "com.aetherteam.aether.block.natural.AercloudBlock",
            "com.teamabnormals.atmospheric.common.block.PassionVineBundleBlock",
            "com.kyanite.deeperdarker.content.blocks.GleamGelBlock",
            "cn.leolezury.eternalstarlight.common.block.CrinoaBaleBlock",
            "cn.leolezury.eternalstarlight.common.block.YetiFurBlock",
            "com.adonis.fluid.block.QuicksandBlock"
    );

    /** 整合包已核实会通过 {@code entityInside}（{@code makeStuckInBlock}/{@code resetFallDistance}）或事件缓冲坠落的三方方块类。 */
    static final Set<String> MODDED_INSIDE_CUSHION_CLASSES = Set.of(
            "biomesoplenty.block.HangingCobwebBlock",
            "biomesoplenty.block.HangingCobwebBottomBlock",
            "net.potionstudios.biomeswevegone.world.level.block.plants.bush.DesertPlantBlock",
            "net.potionstudios.biomeswevegone.world.level.block.plants.bush.ShrubBlock",
            "com.yungnickyoung.minecraft.yungscavebiomes.block.PricklyVinesBlock",
            "com.yungnickyoung.minecraft.yungscavebiomes.block.PricklyVinesPlantBlock",
            "com.aetherteam.aether.block.natural.BerryBushBlock",
            "com.aetherteam.aether.block.natural.BerryBushStemBlock",
            "com.aetherteam.aether.block.natural.AercloudBlock",
            "com.aetherteam.aether.block.natural.BlueAercloudBlock",
            "com.teamabnormals.atmospheric.common.block.AloeVeraBlock",
            "com.teamabnormals.atmospheric.common.block.AloeVeraTallBlock",
            "com.mrh0.createaddition.blocks.barbed_wire.BarbedWireBlock",
            "com.kyanite.deeperdarker.content.blocks.GleamGelBlock",
            "com.adonis.fluid.block.QuicksandBlock",
            "cn.breezeth.kaleidoscope_grilling.world.PepperLeavesBlock",
            "com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlock",
            "com.mikoalopex.createfirefightingadd.content.blocks.fire_pole.FirePoleBlock"
    );

    private FallCushionRules() {
    }

    /**
     * {@code LivingFallEvent}（{@code HIGHEST} 优先级）的初始伤害倍率判定：
     * 正常方块传入 {@code 1.0F}，滴水石锥/尖刺传入 {@code 2.0F}；
     * 只有 {@code < 1.0F}（或非法非有限值）代表落地块的 {@code fallOn} 实际减免了坠落伤害。
     */
    public static boolean isFallEventCushioned(float damageMultiplier) {
        return !Float.isFinite(damageMultiplier) || damageMultiplier < 1.0F;
    }

    /**
     * 脚下支撑方块是否属于「可以缓冲坠落伤害的砖块」。
     */
    public static boolean isCushioningSupport(
            boolean isVanillaSupportCushion,
            boolean isVanillaInsideCushion,
            boolean isBedTag,
            boolean isClimbableTag,
            boolean overridesFallOn,
            Collection<String> hierarchyClassNames,
            String blockId,
            int fallenLeavesLayers,
            boolean aloeGelWet) {
        if (isVanillaSupportCushion || isBedTag || isClimbableTag) {
            return true;
        }
        if (isCushioningInside(isVanillaInsideCushion, isClimbableTag, false,
                hierarchyClassNames, fallenLeavesLayers, aloeGelWet)) {
            return true;
        }
        boolean isSailFrame = CREATE_SAIL_FRAME_ID.equals(blockId);
        if (isSailFrame) {
            return false;
        }
        boolean explicitlyNonCushion = false;
        if (hierarchyClassNames != null) {
            for (String className : hierarchyClassNames) {
                if (MODDED_FALL_ON_CUSHION_CLASSES.contains(className)) {
                    return true;
                }
                if (NON_CUSHION_FALL_ON_CLASSES.contains(className)
                        || TWILIGHT_FALLEN_LEAVES_CLASS.equals(className)
                        || ATMOSPHERIC_ALOE_GEL_CLASS.equals(className)) {
                    explicitlyNonCushion = true;
                }
            }
        }
        return overridesFallOn && !explicitlyNonCushion;
    }

    /**
     * 身体/脚部重叠方块是否属于「穿行/落入时缓冲或清零坠落伤害的方块」。
     */
    public static boolean isCushioningInside(
            boolean isVanillaInsideCushion,
            boolean isClimbableTag,
            boolean hasFluid,
            Collection<String> hierarchyClassNames,
            int fallenLeavesLayers,
            boolean aloeGelWet) {
        if (isVanillaInsideCushion || isClimbableTag || hasFluid) {
            return true;
        }
        if (hierarchyClassNames == null) {
            return false;
        }
        for (String className : hierarchyClassNames) {
            if (MODDED_INSIDE_CUSHION_CLASSES.contains(className)) {
                return true;
            }
            if (TWILIGHT_FALLEN_LEAVES_CLASS.equals(className) && fallenLeavesLayers > 2) {
                return true;
            }
            if (ATMOSPHERIC_ALOE_GEL_CLASS.equals(className) && !aloeGelWet) {
                return true;
            }
        }
        return false;
    }
}
