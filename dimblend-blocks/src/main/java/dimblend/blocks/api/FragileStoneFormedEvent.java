package dimblend.blocks.api;

import java.util.Objects;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 易碎圆石 / 易碎石头「成形」事件，在服务端 {@link NeoForge#EVENT_BUS} 上发布。
 *
 * <p>只有两条成形路径会发它：</p>
 * <ul>
 *   <li>流体交互：岩浆遇水时把原版圆石 / 石头的产物换成易碎变体
 *       （{@link dimblend.blocks.fragile.FragileFluidResults}）。通知在
 *       {@code FluidPlaceBlockEvent} 的 {@code LOWEST} 优先级发出——此时更高优先级的
 *       监听者已经跑完，事件没有被取消、最终产物仍是易碎变体（可能被别的监听者再改写，
 *       也可能被改回原版石头，后者不发）；方块由事件方在事件返回后写入；</li>
 *   <li>水桶 / 蓝冰浇岩浆：16 格内回溯到岩浆源头时，沿途岩浆流变成易碎石头
 *       （{@link dimblend.blocks.fragile.WaterBucketLavaQuench}）。通知在
 *       {@code setBlockAndUpdate} 返回 {@code true} 之后发出，方块已真正写入。</li>
 * </ul>
 *
 * <p>事件不可取消，仅作只读通知用（统计、成就、联动脚本等）。
 * 只从服务端发布，客户端永远收不到。</p>
 */
public final class FragileStoneFormedEvent extends Event {

    private final ServerLevel level;
    private final BlockPos pos;
    private final BlockState state;

    public FragileStoneFormedEvent(ServerLevel level, BlockPos pos, BlockState state) {
        this.level = Objects.requireNonNull(level, "level");
        this.pos = Objects.requireNonNull(pos, "pos").immutable();
        this.state = Objects.requireNonNull(state, "state");
    }

    /** 成形的维度。 */
    public ServerLevel getLevel() {
        return level;
    }

    /** 成形坐标；构造时已取不可变副本，事后改原 pos 不影响事件。 */
    public BlockPos getPos() {
        return pos;
    }

    /** 将要写入的方块状态，只可能是易碎圆石或易碎石头。 */
    public BlockState getState() {
        return state;
    }
}
