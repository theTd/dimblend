package dimblend.blocks.api;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;

/**
 * 一处<b>岩浆源</b>被玩家冷却（固化）时在服务端触发。
 *
 * <p>触发口径只有两条，源头都必须是真正的岩浆源方块：</p>
 * <ol>
 *   <li>玩家（水桶 / 蓝冰）右键命中岩浆<b>源头</b>，{@code 3x3x3} 固化结算之后；</li>
 *   <li>玩家右键命中岩浆<b>流</b>，回溯到 16 格内的上游源头并把那一格写成黑曜石之后
 *       （写入没生效——区块没就位或那一格已不是纯岩浆——则不触发）。</li>
 * </ol>
 *
 * <p>以下情况<b>不</b>触发：孤立岩浆流（回溯不到源头，只会把流写成易碎石头）、
 * 源头在 16 格以外（只播烟雾与音效、截断前几格岩浆流）、消防喷头水雾
 * （{@code WaterBucketLavaQuench#quenchAsBlueIce} 没有玩家归属），以及任何
 * 非玩家的岩浆冷却路径。</p>
 *
 * <p>事件不可取消：固化已经落盘，监听者只能在事后追加效果（进度、统计、日志等）。</p>
 */
public class LavaSourceQuenchedEvent extends Event {

    private final ServerLevel level;
    private final BlockPos sourcePos;
    private final ServerPlayer player;
    private final boolean viaBlueIce;

    public LavaSourceQuenchedEvent(ServerLevel level, BlockPos sourcePos, ServerPlayer player, boolean viaBlueIce) {
        this.level = level;
        this.sourcePos = sourcePos.immutable();
        this.player = player;
        this.viaBlueIce = viaBlueIce;
    }

    /** 事件发生的服务端维度。 */
    public ServerLevel getLevel() {
        return this.level;
    }

    /** 被固化成黑曜石的那一格岩浆<b>源头</b>（不是玩家右键命中的岩浆流格）。 */
    public BlockPos getSourcePos() {
        return this.sourcePos;
    }

    /** 触发这次冷却的玩家（永不为 {@code null}）。 */
    public ServerPlayer getPlayer() {
        return this.player;
    }

    /** {@code true} 表示用蓝冰冷却，{@code false} 表示用水桶冷却。 */
    public boolean isViaBlueIce() {
        return this.viaBlueIce;
    }
}
