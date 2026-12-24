package dimblend.experience.compat.copyfox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 需求 6（CopyFox 方块摆放导致透视修复）的判定单测：只认 {@code com.verr1.copyfoxies.} 包前缀，
 * 原版 / Copycats+ / Create 等其它方块类一律不命中。
 */
class CopyfoxOcclusionRulesTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /**
     * CopyFoxBlocks 注册的全部 11 个方块（对应 {@code copyfoxies:copyfox_*} 的 11 个方块 id：
     * center_variable_cube / centered_half_panel / centered_variable_slope / corner_variable_cube /
     * dual_half_column / dual_half_layer / edge_cut_centered_prism / edge_cut_prism / quarter_panel /
     * three_band_panel / variable_slope）。其中两个棱柱类的全限定名来自 copyfoxies-2.0.0.jar
     * 的 {@code javap} 实测，其余按同一 {@code content.copycat.<id>.<Class>} 命名约定列出——
     * 判定本身只依赖 {@code com.verr1.copyfoxies.} 包前缀，与类名后半段无关。
     */
    private static final String[] COPYFOX_BLOCK_CLASSES = {
            "com.verr1.copyfoxies.content.copycat.edge_cut_prism.CopyFoxEdgeCutPrismBlock",
            "com.verr1.copyfoxies.content.copycat.edge_cut_centered_prism.CopyFoxEdgeCutCenteredPrismBlock",
            "com.verr1.copyfoxies.content.copycat.center_variable_cube.CopyFoxCenterVariableCubeBlock",
            "com.verr1.copyfoxies.content.copycat.centered_half_panel.CopyFoxCenteredHalfPanelBlock",
            "com.verr1.copyfoxies.content.copycat.centered_variable_slope.CopyFoxCenteredVariableSlopeBlock",
            "com.verr1.copyfoxies.content.copycat.corner_variable_cube.CopyFoxCornerVariableCubeBlock",
            "com.verr1.copyfoxies.content.copycat.dual_half_column.CopyFoxDualHalfColumnBlock",
            "com.verr1.copyfoxies.content.copycat.dual_half_layer.CopyFoxDualHalfLayerBlock",
            "com.verr1.copyfoxies.content.copycat.quarter_panel.CopyFoxQuarterPanelBlock",
            "com.verr1.copyfoxies.content.copycat.three_band_panel.CopyFoxThreeBandPanelBlock",
            "com.verr1.copyfoxies.content.copycat.variable_slope.CopyFoxVariableSlopeBlock",
    };

    @Test
    void allElevenCopyfoxBlockClassesAreRecognized() {
        assertEquals(11, COPYFOX_BLOCK_CLASSES.length, "CopyFoxBlocks 共 11 个方块");
        for (String className : COPYFOX_BLOCK_CLASSES) {
            assertTrue(CopyfoxOcclusionRules.isCopyfoxBlockClass(className), className);
        }
    }

    @Test
    void unrelatedClassNamesAreRejected() {
        assertFalse(CopyfoxOcclusionRules.isCopyfoxBlockClass(null));
        assertFalse(CopyfoxOcclusionRules.isCopyfoxBlockClass(""));
        assertFalse(CopyfoxOcclusionRules.isCopyfoxBlockClass("net.minecraft.world.level.block.Block"));
        assertFalse(CopyfoxOcclusionRules.isCopyfoxBlockClass("net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase"));
        assertFalse(CopyfoxOcclusionRules.isCopyfoxBlockClass("com.copycatsplus.content.copycat.CopycatBlock"));
        assertFalse(CopyfoxOcclusionRules.isCopyfoxBlockClass("com.copycatsplus.content.copycat.flat.CopycatFlatBlock"));
        assertFalse(CopyfoxOcclusionRules.isCopyfoxBlockClass("com.simibubi.create.content.decoration.copycat.CopycatBlock"));
        assertFalse(CopyfoxOcclusionRules.isCopyfoxBlockClass("com.simibubi.create.content.decoration.copycat.CopycatPanelBlock"));
        // 前缀必须带结尾的点，避免同前缀兄弟包误伤
        assertFalse(CopyfoxOcclusionRules.isCopyfoxBlockClass("com.verr1.copyfoxies"));
        assertFalse(CopyfoxOcclusionRules.isCopyfoxBlockClass("com.verr1.copyfoxiesx.FakeBlock"));
        assertFalse(CopyfoxOcclusionRules.isCopyfoxBlockClass("com.verr1.other.FakeBlock"));
    }

    @Test
    void blockInstanceCheckHandlesNullVanillaAndCachesNegativeResult() {
        assertFalse(CopyfoxOcclusionRules.isCopyfoxBlock(null));
        Block vanilla = Blocks.STONE;
        assertFalse(CopyfoxOcclusionRules.isCopyfoxBlock(vanilla));
        // 第二次命中类缓存，结果一致
        assertFalse(CopyfoxOcclusionRules.isCopyfoxBlock(vanilla));
    }
}