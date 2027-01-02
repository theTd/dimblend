package dimblend.experience.jump;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 「落地二段跳 pro max」防缓冲落地规则的纯单测与接线契约测试。 */
class FallCushionRulesTest {

    @Test
    void vanillaCushioningBlocksAndTagsAreRejected() {
        // 史莱姆块 / 干草块 / 床 / 蜂蜜块 / 细雪 / 脚手架（支撑面）
        assertTrue(FallCushionRules.isCushioningSupport(
                true, false, false, false, true, List.of("net.minecraft.world.level.block.HayBlock"), "minecraft:hay_block", 0, false));
        // #minecraft:beds 标签兜底（含三方床）
        assertTrue(FallCushionRules.isCushioningSupport(
                false, false, true, false, false, List.of("some.mod.CustomBedBlock"), "somemod:bed", 0, false));
        // #minecraft:climbable（梯子 / 藤蔓 / 缠怨藤 / 脚手架）
        assertTrue(FallCushionRules.isCushioningSupport(
                false, false, false, true, false, List.of("net.minecraft.world.level.block.ScaffoldingBlock"), "minecraft:scaffolding", 0, false));
        assertTrue(FallCushionRules.isCushioningInside(
                false, true, false, List.of("net.minecraft.world.level.block.TwistingVinesBlock"), 0, false));
        // 流体（水 / 岩浆 / 模组流体，体内重叠才拦截；含水上半砖顶面落地不误伤）
        assertTrue(FallCushionRules.isCushioningInside(
                false, false, true, List.of(), 0, false));
        // 蜘蛛网 / 甜浆果丛 / 细雪 / 蜂蜜块滑墙（体内重叠）
        assertTrue(FallCushionRules.isCushioningInside(
                true, false, false, List.of("net.minecraft.world.level.block.WebBlock"), 0, false));
    }

    @Test
    void ordinaryHardBlocksAndNonCushionFallOnOverridesAreAllowed() {
        assertFalse(FallCushionRules.isCushioningSupport(
                false, false, false, false, false, List.of(), "minecraft:stone", 0, false));
        assertFalse(FallCushionRules.isCushioningInside(
                false, false, false, List.of(), 0, false));

        // 原版与整合包中覆写了 fallOn 但仍造成 1.0x 原伤或增伤的方块，不应误拦
        for (String nonCushion : List.of(
                "net.minecraft.world.level.block.FarmBlock",
                "net.minecraft.world.level.block.PointedDripstoneBlock",
                "net.minecraft.world.level.block.TurtleEggBlock",
                "net.potionstudios.biomeswevegone.world.level.block.custom.BWGFarmLandBlock",
                "com.aetherteam.aether.block.construction.AetherFarmBlock",
                "cn.leolezury.eternalstarlight.common.block.IcicleBlock",
                "net.redupro.mcd_d_nether.block.custom.SpikeBlock",
                "com.simibubi.create.content.logistics.depot.EjectorBlock",
                "com.simibubi.create.content.contraptions.chassis.StickerBlock")) {
            assertFalse(FallCushionRules.isCushioningSupport(
                    false, false, false, false, true, List.of(nonCushion), "mod:block", 0, false),
                    "non-cushion fallOn block must be allowed: " + nonCushion);
        }

        // Create 风帆框架不缓冲（frame=true 走 1.0x 原伤），染色/白色风帆则 0 伤缓冲
        assertFalse(FallCushionRules.isCushioningSupport(
                false, false, false, false, true,
                List.of("com.simibubi.create.content.contraptions.bearing.SailBlock"),
                FallCushionRules.CREATE_SAIL_FRAME_ID, 0, false));
        assertTrue(FallCushionRules.isCushioningSupport(
                false, false, false, false, true,
                List.of("com.simibubi.create.content.contraptions.bearing.SailBlock"),
                "create:white_sail", 0, false));

        // 暮色落叶 layers<=2 与湿芦荟凝胶即使未来覆写 fallOn 也不被兜底分支误拦
        assertFalse(FallCushionRules.isCushioningSupport(
                false, false, false, false, true,
                List.of(FallCushionRules.TWILIGHT_FALLEN_LEAVES_CLASS), "twilightforest:fallen_leaves", 2, false));
        assertFalse(FallCushionRules.isCushioningSupport(
                false, false, false, false, true,
                List.of(FallCushionRules.ATMOSPHERIC_ALOE_GEL_CLASS), "atmospheric:aloe_gel_block", 0, true));
    }

    @Test
    void packModdedCushioningSupportAndInsideBlocksAreRejected() {
        for (String cushion : List.of(
                "twilightforest.block.ArcticFurBlock",
                "twilightforest.block.CloudBlock",
                "com.simibubi.create.content.contraptions.actors.seat.SeatBlock",
                "com.aetherteam.aether.block.natural.AercloudBlock",
                "com.teamabnormals.atmospheric.common.block.PassionVineBundleBlock",
                "com.kyanite.deeperdarker.content.blocks.GleamGelBlock",
                "cn.leolezury.eternalstarlight.common.block.CrinoaBaleBlock",
                "cn.leolezury.eternalstarlight.common.block.YetiFurBlock",
                "com.adonis.fluid.block.QuicksandBlock")) {
            assertTrue(FallCushionRules.isCushioningSupport(
                    false, false, false, false, true, List.of(cushion), "mod:cushion", 0, false),
                    "modded fallOn cushion must be rejected: " + cushion);
        }

        // 子类继承也应命中（如 BlueAercloudBlock -> AercloudBlock，DollKeeperSeatBlock -> SeatBlock）
        assertTrue(FallCushionRules.isCushioningSupport(
                false, false, false, false, true,
                List.of("dimblend.experience.compat.dolls.DollKeeperSeatBlock",
                        "com.simibubi.create.content.contraptions.actors.seat.SeatBlock"),
                "dimblend_experience:doll_keeper_seat", 0, false));

        // 未知新模组若覆写 fallOn 且不在非缓冲白名单内，兜底判为缓冲块
        assertTrue(FallCushionRules.isCushioningSupport(
                false, false, false, false, true,
                List.of("future.mod.TrampolineBlock"), "future:trampoline", 0, false));

        // 穿行类三方缓冲方块
        for (String inside : List.of(
                "biomesoplenty.block.HangingCobwebBlock",
                "net.potionstudios.biomeswevegone.world.level.block.plants.bush.DesertPlantBlock",
                "com.yungnickyoung.minecraft.yungscavebiomes.block.PricklyVinesBlock",
                "com.aetherteam.aether.block.natural.BerryBushBlock",
                "com.aetherteam.aether.block.natural.BlueAercloudBlock",
                "com.teamabnormals.atmospheric.common.block.AloeVeraBlock",
                "com.mrh0.createaddition.blocks.barbed_wire.BarbedWireBlock",
                "cn.breezeth.kaleidoscope_grilling.world.PepperLeavesBlock",
                "com.mikoalopex.createfirefightingadd.content.blocks.fire_pole.FirePoleBlock")) {
            assertTrue(FallCushionRules.isCushioningInside(
                    false, false, false, List.of(inside), 0, false),
                    "modded inside cushion must be rejected: " + inside);
        }

        // 暮色落叶仅 layers > 2 才调用 makeStuckInBlock 缓冲
        assertFalse(FallCushionRules.isCushioningInside(
                false, false, false, List.of(FallCushionRules.TWILIGHT_FALLEN_LEAVES_CLASS), 1, false));
        assertFalse(FallCushionRules.isCushioningInside(
                false, false, false, List.of(FallCushionRules.TWILIGHT_FALLEN_LEAVES_CLASS), 2, false));
        assertTrue(FallCushionRules.isCushioningInside(
                false, false, false, List.of(FallCushionRules.TWILIGHT_FALLEN_LEAVES_CLASS), 3, false));

        // Atmospheric 芦荟凝胶仅 wet=false 时调用 makeStuckInBlock 缓冲
        assertTrue(FallCushionRules.isCushioningInside(
                false, false, false, List.of(FallCushionRules.ATMOSPHERIC_ALOE_GEL_CLASS), 0, false));
        assertFalse(FallCushionRules.isCushioningInside(
                false, false, false, List.of(FallCushionRules.ATMOSPHERIC_ALOE_GEL_CLASS), 0, true));
    }

    @Test
    void livingFallEventMultiplierFlagsOnlyReductionBelowOne() {
        assertFalse(FallCushionRules.isFallEventCushioned(1.0F));
        assertFalse(FallCushionRules.isFallEventCushioned(2.0F));
        assertTrue(FallCushionRules.isFallEventCushioned(0.5F));
        assertTrue(FallCushionRules.isFallEventCushioned(0.2F));
        assertTrue(FallCushionRules.isFallEventCushioned(0.0F));
        assertTrue(FallCushionRules.isFallEventCushioned(Float.NaN));
    }

    @Test
    void midAirJumpNetworkWiresNonCushionGateOnlyForProMaxAndNotFallJet() throws IOException {
        String source = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(
                        "src/main/java/dimblend/experience/jump/MidAirJumpNetwork.java"));
        assertTrue(source.contains("EventPriority.HIGHEST, MidAirJumpNetwork::onLivingFall"),
                "must listen to LivingFallEvent at HIGHEST before gear modifiers");
        assertTrue(source.contains("FallCushionBlocks.isLandingOnCushion(player)"),
                "must check landing cushioning blocks before awarding pro max");
        assertTrue(source.contains("FallCushionBlocks.isTouchingAirCushion(player)"),
                "must disqualify pro max if player brushes an air cushioning block before landing");
        // 确认「落地喷射」未受缓冲条件收紧
        int fallJetBranch = source.indexOf("if (state.hasPendingFallJet())");
        int proMaxBranch = source.indexOf("if (state.hasPendingHighFallDoubleJump())");
        assertTrue(fallJetBranch > 0 && proMaxBranch > fallJetBranch);
        String fallJetCode = source.substring(fallJetBranch, proMaxBranch);
        assertFalse(fallJetCode.contains("FallCushion"),
                "fall_jet guide card must not be restricted by pro max cushion check");
    }
}
