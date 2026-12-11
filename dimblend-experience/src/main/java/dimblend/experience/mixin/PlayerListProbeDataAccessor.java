package dimblend.experience.mixin;

import java.util.Map;
import java.util.UUID;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.players.PlayerList;
import net.minecraft.stats.ServerStatsCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * {@link PlayerList} 的两张按 UUID 索引的玩家数据表本身没有移除 API（{@code remove} 只在
 * {@code playersByUUID} 里查得到玩家时才清条目）。GameTest 的假探针不经过
 * {@code PlayerList#add}，构造时却会经 {@code getPlayerAdvancements} / {@code getPlayerStats}
 * 往两张表里各插一条；必须用这个口子把它们收回去，否则每次 GameTest 都会在服务端留下
 * 永不释放的 {@link PlayerAdvancements} 与 {@link ServerStatsCounter}（连同各自的 FileIO）。
 */
@Mixin(PlayerList.class)
public interface PlayerListProbeDataAccessor {
    @Accessor("advancements")
    Map<UUID, PlayerAdvancements> dimblend$advancements();

    @Accessor("stats")
    Map<UUID, ServerStatsCounter> dimblend$stats();
}
