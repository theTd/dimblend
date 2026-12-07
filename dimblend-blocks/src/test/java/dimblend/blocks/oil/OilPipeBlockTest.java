package dimblend.blocks.oil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import dimblend.blocks.testing.RecordingLevel;
import dimblend.blocks.testing.TestRegistries;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.fml.loading.LoadingModList;

/**
 * 抽油管道的方块语义：只有竖直两向、连接白名单只认 id、10×10 竖管形状、石镐门槛与活塞免疫。
 *
 * <p>Create 的"装置不可捕捉"是另一条注册（{@code BlockMovementChecks}），本测试不碰
 * Create 类型，只钉住本类自身的行为与那张允许清单——清单少一个 id，管道柱就会在
 * Create 流体管/机械泵之间断开，而这只能靠实机看。</p>
 */
class OilPipeBlockTest {

    private static final BlockPos POS = new BlockPos(0, 64, 0);

    @BeforeAll
    static void bootstrapRegistries() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static OilPipeBlock block;

    /** 用生产属性直接造方块（不重复写一套属性，避免测试替身与真实注册漂移）。 */
    private static OilPipeBlock newBlock() {
        if (block == null) {
            TestRegistries.unfreezeBuiltIns();
            block = new OilPipeBlock(OilPipes.oilPipeProps());
            block.defaultBlockState().initCache();
        }
        return block;
    }

    private static ResourceLocation rl(String id) {
        return ResourceLocation.parse(id);
    }

    /** 默认状态是"两端都没接"的盲管，blockstate 会因此画出上下端面。 */
    @Test
    void defaultStateHasNoConnections() {
        BlockState state = newBlock().defaultBlockState();
        assertFalse(state.getValue(OilPipeBlock.UP));
        assertFalse(state.getValue(OilPipeBlock.DOWN));
        assertEquals(2, state.getProperties().size(), "只允许 up/down 两个属性（纯 Y 向）");
    }

    /** 连接只认自己、标签与白名单 id；石头/空气/水一律不连。 */
    @Test
    void connectsOnlyToItsOwnKindAndTheAllowedIds() {
        OilPipeBlock block = newBlock();
        assertTrue(OilPipeBlock.connectsTo(block.defaultBlockState(), block), "同类必须互连");
        assertFalse(OilPipeBlock.connectsTo(Blocks.STONE.defaultBlockState(), block));
        assertFalse(OilPipeBlock.connectsTo(Blocks.AIR.defaultBlockState(), block));
        assertFalse(OilPipeBlock.connectsTo(Blocks.WATER.defaultBlockState(), block),
                "水不是管道，不能把管道画成接通");
    }

    /** 白名单逐条锁定（少一个 id 就会在对应机器前断开）。 */
    @Test
    void allowListMatchesTheLockedSpec() {
        assertEquals(Set.of(
                rl("createdieselgenerators:pumpjack_hole"),
                rl("create:fluid_pipe"),
                rl("create:encased_fluid_pipe"),
                rl("create:glass_fluid_pipe"),
                rl("create:mechanical_pump"),
                rl("create:smart_fluid_pipe"),
                rl("create:fluid_valve")), OilPipeBlock.CONNECTABLE_IDS);
        assertEquals(rl("createdieselgenerators:pumpjack_pipe"), OilPipeBlock.PUMPJACK_PIPE.location());
    }

    /** 派生只看正上/正下两个邻居，横向邻居不参与。 */
    @Test
    void deriveLooksOnlyUpAndDown() {
        OilPipeBlock block = newBlock();
        RecordingLevel level = RecordingLevel.create();
        level.states.put(POS.above(), block.defaultBlockState());
        level.states.put(POS.below(), Blocks.AIR.defaultBlockState());
        level.states.put(POS.north(), block.defaultBlockState());

        BlockState derived = OilPipeBlock.derive(block.defaultBlockState(), level, POS);

        assertTrue(derived.getValue(OilPipeBlock.UP), "正上方是同类，up 必须为真");
        assertFalse(derived.getValue(OilPipeBlock.DOWN), "正下方是空气，down 必须为假");

        // 只剩横向邻居时两端都必须是断的：派生不看东西南北
        level.states.remove(POS.above());
        BlockState horizontalOnly = OilPipeBlock.derive(block.defaultBlockState(), level, POS);
        assertFalse(horizontalOnly.getValue(OilPipeBlock.UP), "侧向同类不该把 up 连上");
        assertFalse(horizontalOnly.getValue(OilPipeBlock.DOWN), "侧向同类不该把 down 连上");
    }

    /** 邻居更新只对 up/down 生效；侧向邻居变化原样返回（不重建状态，避免无谓的区块重发）。 */
    @Test
    void updateShapeOnlyReactsToVerticalNeighbours() {
        OilPipeBlock block = newBlock();
        RecordingLevel level = RecordingLevel.create();
        BlockState state = block.defaultBlockState();

        assertEquals(state, block.updateShape(state, Direction.NORTH, block.defaultBlockState(), level, POS,
                POS.north()), "侧向邻居不该改状态");
        assertTrue(block.updateShape(state, Direction.UP, block.defaultBlockState(), level, POS, POS.above())
                .getValue(OilPipeBlock.UP));
        assertTrue(block.updateShape(state, Direction.DOWN, block.defaultBlockState(), level, POS, POS.below())
                .getValue(OilPipeBlock.DOWN));
    }

    /** 碰撞/轮廓是 8×8 的通高竖管（`[4,0,4]..[12,16,12]` 像素，即 0.25~0.75 方块），堆叠时侧面严丝合缝。 */
    @Test
    void shapeIsAFullHeightEightByEightColumn() {
        OilPipeBlock block = newBlock();
        RecordingLevel level = RecordingLevel.create();
        VoxelShape shape = block.getShape(block.defaultBlockState(), level, POS, CollisionContext.empty());

        assertEquals(0.25, shape.min(Direction.Axis.X), 1.0E-9);
        assertEquals(0.75, shape.max(Direction.Axis.X), 1.0E-9);
        assertEquals(0.0, shape.min(Direction.Axis.Y), 1.0E-9);
        assertEquals(1.0, shape.max(Direction.Axis.Y), 1.0E-9);
        assertEquals(0.25, shape.min(Direction.Axis.Z), 1.0E-9);
        assertEquals(0.75, shape.max(Direction.Axis.Z), 1.0E-9);
        assertFalse(shape.isEmpty());
    }

    /** 石镐门槛 + 活塞免疫 + 铜音 + 自带 CODEC。 */
    @Test
    void blockIsStoneToolGatedAndPistonProof() {
        OilPipeBlock block = newBlock();
        BlockState state = block.defaultBlockState();
        RecordingLevel level = RecordingLevel.create();

        assertTrue(state.requiresCorrectToolForDrops(), "needs_stone_tool 要生效必须打开这个开关");
        assertEquals(PushReaction.BLOCK, state.getPistonPushReaction());
        assertEquals(SoundType.COPPER, state.getSoundType());
        assertEquals(3.0F, state.getDestroySpeed(level, POS), 1.0E-6F);
        assertFalse(state.isRandomlyTicking());
        assertFalse(state.canOcclude(), "细管必须不遮挡，否则会藏掉相邻方块的面");
        assertSame(OilPipeBlock.CODEC, block.codec());
    }
}
