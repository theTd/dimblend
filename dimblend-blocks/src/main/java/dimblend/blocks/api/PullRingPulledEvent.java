package dimblend.blocks.api;

import java.util.Objects;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 拉环开关被「拉下」事件，在服务端 {@link NeoForge#EVENT_BUS} 上发布。
 *
 * <p>发布点在 {@code PullRingSwitchBlockEntity#pull} 里：开关自己的保持时长/活跃索引已经
 * 登记，但 {@code updatePoweredState(true)} 还没跑。因此监听者<b>先于</b> Create link 网络与
 * 邻居方块（含列车汽笛的同步 {@code neighborChanged}）收到这次拉下，汽笛在起播当拍就能
 * 把「谁拉了拉环」对上号。潜行、扳手（含主手空手递让副手扳手）以及客户端分支都在
 * {@code useItemOn} / {@code useWithoutItem} 的入口处排除，所以一次右键拉下恰好发一次。</p>
 *
 * <p>事件不可取消：拉下已经生效。只从服务端发布，客户端永远收不到。</p>
 */
public final class PullRingPulledEvent extends Event {

    private final ServerLevel level;
    private final ServerPlayer player;
    private final BlockPos pos;
    private final long gameTime;

    public PullRingPulledEvent(ServerLevel level, ServerPlayer player, BlockPos pos, long gameTime) {
        this.level = Objects.requireNonNull(level, "level");
        this.player = Objects.requireNonNull(player, "player");
        this.pos = Objects.requireNonNull(pos, "pos").immutable();
        this.gameTime = gameTime;
    }

    /** 开关所在的维度。 */
    public ServerLevel getLevel() {
        return level;
    }

    /** 拉下拉环的玩家。 */
    public ServerPlayer getPlayer() {
        return player;
    }

    /** 开关坐标；构造时已取不可变副本，事后改原 pos 不影响事件。 */
    public BlockPos getPos() {
        return pos;
    }

    /** 拉下发生时的 {@code level.getGameTime()}（同维度 tick 计数）。 */
    public long getGameTime() {
        return gameTime;
    }
}
