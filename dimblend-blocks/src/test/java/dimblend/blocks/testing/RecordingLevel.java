package dimblend.blocks.testing;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.dimension.DimensionType;
import sun.misc.Unsafe;

/**
 * 只记录方块写入的最小 {@code Level} 替身。
 *
 * <p>刻意继承 {@link ClientLevel}（而不是 {@code ServerLevel}）：{@code Block#dropResources} 只在
 * {@code level instanceof ServerLevel} 时才去取战利品表/掉落物，替身落在 ServerLevel 之外，
 * 掉落实体那一整条链路就是 no-op，测试只需要关心"有没有人往这个坐标写了什么"。</p>
 *
 * <p>实例一律用 {@link Unsafe} 分配，构造器（{@code super(null, ...)}）只为编译期合法，
 * 永远不会真的执行——真实世界、区块缓存、渲染器都不在场。</p>
 */
public class RecordingLevel extends ClientLevel {

    /** 给定坐标上的方块状态；未登记的坐标按空气回答。 */
    public Map<BlockPos, BlockState> states;
    /** 每一次写入（按顺序），断言"没有放水"用它。 */
    public List<BlockState> writes;
    /** {@code dimensionType()} 的返回值；默认非超热。 */
    public DimensionType dimension;

    private RecordingLevel() {
        super(null, null, null, null, 0, 0, null, null, false, 0L);
    }

    public static RecordingLevel create() {
        RecordingLevel level = allocate(RecordingLevel.class);
        // Unsafe 分配不执行字段初始化器，集合必须在这里手动建。
        level.states = new HashMap<>();
        level.writes = new ArrayList<>();
        level.dimension = allocate(DimensionType.class);
        return level;
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        return states.getOrDefault(pos, Blocks.AIR.defaultBlockState());
    }

    @Override
    public boolean setBlock(BlockPos pos, BlockState state, int flags, int recursionLeft) {
        states.put(pos.immutable(), state);
        writes.add(state);
        return true;
    }

    @Override
    public boolean removeBlock(BlockPos pos, boolean move) {
        return setBlock(pos, Blocks.AIR.defaultBlockState(), 3, 512);
    }

    @Override
    public DimensionType dimensionType() {
        return dimension;
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        return Fluids.EMPTY.defaultFluidState();
    }

    private static <T> T allocate(Class<T> type) {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            Unsafe unsafe = (Unsafe) field.get(null);
            return type.cast(unsafe.allocateInstance(type));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unsafe 分配失败: " + type, e);
        }
    }
}
