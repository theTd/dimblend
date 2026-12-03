package dimblend.blocks.compat.createpropulsion;

import org.jetbrains.annotations.Nullable;

import dev.propulsionteam.propulsionsimulated.content.cable.fe.FeCableBlock;
import dimblend.blocks.compat.rail.TrainTubeBracketRules;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Create Propulsion 的 {@code createpropulsion:cable} 支架方位/生死规则（纯函数，不碰世界）。
 *
 * <p>形状口径与加压管道共用一份实现：{@link TrainTubeBracketRules#straightAxis(boolean, boolean, boolean,
 * boolean, boolean, boolean)} 逐行对齐 Create 6.0.10 的 {@code FluidPropagator#getStraightPipeAxis}
 * （恰两条同轴连接才算直通）。cable 的 6 个连接布尔就是 {@code FeCableBlock} 的
 * {@code NORTH/EAST/SOUTH/WEST/UP/DOWN}（{@code createpropulsion-1.1.4.jar} javap 核对，
 * 12 个属性 = 4096 状态），而 {@code *_disabled} 不需要单独读——
 * {@code FeCableBlock#updateShape}/{@code refreshConnections} 已经把禁用面写成连接布尔 false。</p>
 *
 * <p><b>为什么不能直接复用 Create 的 {@code BracketBlock#getSuitableBracket}</b>：
 * 它落到 {@code FluidPropagator.getStraightPipeAxis}，该方法先判 {@code FluidPipeBlock.isPipe}，
 * 对 cable 恒 {@code null} → 静默不放置。所以放置入口（见 {@link CableBracketSupport}）必须自算
 * 轴、面与 {@code AXIS_ALONG_FIRST_COORDINATE}。</p>
 */
public final class CableBracketRules {

    private CableBracketRules() {
    }

    /**
     * cable 的直通轴：恰有两条对向连接且同轴时返回该轴，其余形状（空管/端点/折角/三通/十字/全通）返回
     * {@code null}。
     *
     * <p>参数序固定为 {@code (north, south, east, west, up, down)}，与
     * {@link TrainTubeBracketRules#straightAxis(boolean, boolean, boolean, boolean, boolean, boolean)}
     * 的既有单测口径一致；不要按 {@code Direction.values()} 的顺序传，那个顺序是
     * {@code NORTH/EAST/SOUTH/WEST/UP/DOWN}。</p>
     */
    @Nullable
    public static Direction.Axis straightAxis(BlockState state) {
        if (!(state.getBlock() instanceof FeCableBlock)) {
            return null;
        }
        return TrainTubeBracketRules.straightAxis(
                state.getValue(FeCableBlock.NORTH),
                state.getValue(FeCableBlock.SOUTH),
                state.getValue(FeCableBlock.EAST),
                state.getValue(FeCableBlock.WEST),
                state.getValue(FeCableBlock.UP),
                state.getValue(FeCableBlock.DOWN));
    }

    /** 该状态能不能挂支架（= 直通）。 */
    public static boolean canHaveBracket(BlockState state) {
        return straightAxis(state) != null;
    }

    /**
     * 状态转换时支架该不该掉（{@code onRemove} 的唯一判据）。
     *
     * <p>旧口径是"任意状态变化就掉"，会把两件完全不该掉的事也当成失效：</p>
     * <ul>
     *   <li><b>等轴 {@code *_disabled} 翻转</b>：扳手把某个本就未连接的面的禁用位取反，
     *       连接布尔不变、轴不变，支架应留在原地；</li>
     *   <li><b>Sable 搬运</b>：{@code SubLevelAssemblyHelper} 把源格以
     *       {@code chunk.setBlockState(pos, air, true)}（{@code isMoving = true}）清理，
     *       支架已随 BE NBT 复制到目标 plot，源格再掉一件就是凭空多一件。</li>
     * </ul>
     *
     * <p>保留条件只有一种：仍是同一个 cable 方块、新状态仍是直通、且轴没变。
     * 旧轴为 {@code null}（历史脏支架挂在非直通状态上）也会在这里被清掉。</p>
     *
     * @param oldAxis  旧状态的直通轴（非 cable/非直通为 {@code null}）
     * @param newAxis  新状态的直通轴（非 cable/非直通为 {@code null}）
     * @param sameCable 新旧状态是否同一个方块（{@code false} = 被替换）
     * @param moving   是否动态结构搬运（{@code true} 一律保留）
     */
    public static boolean shouldDropForTransition(@Nullable Direction.Axis oldAxis, @Nullable Direction.Axis newAxis,
            boolean sameCable, boolean moving) {
        if (moving) {
            return false;
        }
        return !sameCable || newAxis == null || newAxis != oldAxis;
    }
}
