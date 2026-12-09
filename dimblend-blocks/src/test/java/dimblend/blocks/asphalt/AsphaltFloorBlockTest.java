package dimblend.blocks.asphalt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import dimblend.blocks.testing.RecordingLevel;
import dimblend.blocks.testing.TestRegistries;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.loading.LoadingModList;

/**
 * 沥青地板的三条硬口径（决策 #6 {@code carpet_shape_stone_feel}）：地毯形状与支撑规则、
 * 与整块沥青同值的石质手感、自家 CODEC。
 *
 * <p>掉落物由战利品表决定（{@code AsphaltFloorAssetsTest} 校验 JSON），这里只校验方块属性与
 * {@code updateShape} 的支撑口径；GameTest {@code AsphaltFloorGameTest} 再在真实服务端世界里验
 * "踩上去的速度系数"和"抽掉支撑弹落"。</p>
 */
class AsphaltFloorBlockTest {

    private static final BlockPos POS = new BlockPos(0, 64, 0);

    @BeforeAll
    static void bootstrapRegistries() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static AsphaltFloorBlock block;

    /** 用生产属性直接造方块（不重复写一套属性，避免测试替身与真实注册漂移）。 */
    private static AsphaltFloorBlock newBlock() {
        if (block == null) {
            TestRegistries.unfreezeBuiltIns();
            block = new AsphaltFloorBlock(AsphaltFloors.asphaltFloorProps());
            block.defaultBlockState().initCache();
        }
        return block;
    }

    /** 形状与身份：原版地毯的 1/16 碰撞箱、继承 CarpetBlock、自带 CODEC。 */
    @Test
    void blockIsACarpetSubclassWithTheVanillaCarpetShape() {
        AsphaltFloorBlock block = newBlock();
        BlockState state = block.defaultBlockState();
        RecordingLevel level = RecordingLevel.create();

        assertInstanceOf(CarpetBlock.class, block, "沥青地板必须继承原版 CarpetBlock（形状/支撑/CODEC 全部继承）");
        assertSame(AsphaltFloorBlock.CODEC, block.codec(), "必须自带 CODEC，否则存档回读会退回原版地毯");

        AABB bounds = state.getShape(level, POS).bounds();
        assertEquals(0.0, bounds.minY, 1.0E-9, "碰撞箱必须从方块底面起");
        assertEquals(0.0625, bounds.maxY, 1.0E-9, "碰撞箱高度必须是 1/16（Block.box(0,0,0,16,1,16)）");
        assertEquals(1.0, bounds.maxX, 1.0E-9, "碰撞箱必须铺满整格 X");
        assertEquals(1.0, bounds.maxZ, 1.0E-9, "碰撞箱必须铺满整格 Z");
        assertFalse(state.isRandomlyTicking(), "沥青地板没有随机 tick");
    }

    /** 石质沥青手感：逐项对齐 CDG {@code asphalt_block}（速度系数 1.25、石音、黑、镐挖、爆抗 6.0）。 */
    @Test
    void stoneFeelMatchesTheDieselGeneratorsAsphaltBlock() {
        AsphaltFloorBlock block = newBlock();
        BlockState state = block.defaultBlockState();
        RecordingLevel level = RecordingLevel.create();

        assertEquals(1.25F, AsphaltFloors.ASPHALT_SPEED_FACTOR, 1.0E-6F,
                "注册常量必须锁死 1.25，与 CDG asphalt_block 的 speedFactor(1.25f) 同值");
        assertEquals(1.25F, block.getSpeedFactor(), 1.0E-6F,
                "速度系数必须是 1.25（与整块沥青完全同值），不能因为矮就退回默认 1.0");
        assertEquals(SoundType.STONE, state.getSoundType(), "必须是石音");
        assertTrue(state.requiresCorrectToolForDrops(), "必须要求正确工具（镐）才掉东西");
        assertEquals(0.6F, state.getDestroySpeed(level, POS), 1.0E-6F,
                "硬度锁定 0.6（比整块沥青的 1.5 软，方便铺路）");
        assertEquals(6.0F, block.getExplosionResistance(), 1.0E-6F, "爆抗沿用沥青的 6.0");
        assertEquals(MapColor.COLOR_BLACK, state.getMapColor(level, POS), "地图色必须是近黑");
        assertEquals(0.6F, block.getFriction(), 1.0E-6F, "不许改成冰面那样的打滑摩擦");
        assertFalse(state.ignitedByLava(), "沥青地板不可被岩浆点燃（不加 ignitedByLava）");
        assertFalse(state.isRandomlyTicking(), "没有随机 tick");
    }

    /** 支撑规则：下方非空气才存活；下方变空气时 updateShape 返回空气（引擎据此弹落掉落物）。 */
    @Test
    void supportRuleFollowsVanillaCarpetSurvival() {
        AsphaltFloorBlock block = newBlock();
        BlockState state = block.defaultBlockState();
        RecordingLevel level = RecordingLevel.create();
        level.states.put(POS, state);
        level.states.put(POS.below(), Blocks.STONE.defaultBlockState());

        assertEquals(state,
                state.updateShape(Direction.DOWN, Blocks.STONE.defaultBlockState(), level, POS, POS.below()),
                "支撑还在时，形状更新不该改动地板");
        assertEquals(state,
                state.updateShape(Direction.UP, Blocks.STONE.defaultBlockState(), level, POS, POS.above()),
                "上方邻居变化不该影响地板");

        level.states.remove(POS.below());
        assertEquals(Blocks.AIR.defaultBlockState(),
                state.updateShape(Direction.DOWN, Blocks.AIR.defaultBlockState(), level, POS, POS.below()),
                "支撑消失时 updateShape 必须返回空气（否则地板会浮在半空）");
    }
}
