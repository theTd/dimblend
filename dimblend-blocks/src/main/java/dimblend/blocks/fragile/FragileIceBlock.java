package dimblend.blocks.fragile;

import javax.annotation.Nullable;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 脆冰（{@code dimblend_blocks:fragile_ice}）：原版 {@link IceBlock} 的"不放水"变体。
 *
 * <p>三处与原版冰的差异，全部是 1207 锁定规范 item07 的硬要求：</p>
 * <ul>
 *   <li><b>破坏不放水</b>：{@code playerDestroy} 只做原版 {@code Block#playerDestroy} 的三件事
 *       （记统计、耗饱食、掉战利品），不调 {@code super}，因此高温维度/下方挡块两条放水分支整段消失。
 *       掉落物由战利品表决定（精准采集掉自身，否则什么都不掉）。</li>
 *   <li><b>融化必成空气</b>：{@code melt} 只写 {@code Blocks.AIR}，不写水、也不调
 *       {@code neighborChanged}（原版那条调用是为了让新放的水开始流）。</li>
 *   <li><b>相邻面剔除</b>：与自身/{@code ICE}/{@code BLUE_ICE}/{@code FROSTED_ICE} 相邻时跳过面渲染，
 *       避免整片冰原里大量半透明面互相透视闪烁。</li>
 * </ul>
 *
 * <p>光照融化沿用原版 {@code randomTick}（方块光 &gt; 11 才融），只把产物换成空气；
 * {@code randomTicks()} 由注册处给出。</p>
 */
public class FragileIceBlock extends IceBlock {

    public static final MapCodec<FragileIceBlock> CODEC = simpleCodec(FragileIceBlock::new);

    public FragileIceBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends IceBlock> codec() {
        return CODEC;
    }

    /**
     * 原版 {@code Block#playerDestroy} 的正文（{@code player.awardStat} / {@code causeFoodExhaustion} /
     * {@code dropResources}）。刻意不调 {@code super}：{@link IceBlock#playerDestroy} 会在
     * "非超热维度且下方有挡块"时把方块改写为水，脆冰不允许出现这个终态。
     */
    @Override
    public void playerDestroy(Level level, Player player, BlockPos pos, BlockState state,
            @Nullable BlockEntity blockEntity, ItemStack tool) {
        player.awardStat(Stats.BLOCK_MINED.get(this));
        player.causeFoodExhaustion(0.005F);
        dropResources(state, level, pos, blockEntity, player, tool);
    }

    /** 光照融化：只落空气（直接移除，不给水流留任何入口）。 */
    @Override
    protected void melt(BlockState state, Level level, BlockPos pos) {
        level.removeBlock(pos, false);
    }

    @Override
    protected boolean skipRendering(BlockState state, BlockState neighborState, Direction direction) {
        return neighborState.is(this)
                || neighborState.is(Blocks.ICE)
                || neighborState.is(Blocks.BLUE_ICE)
                || neighborState.is(Blocks.FROSTED_ICE)
                || super.skipRendering(state, neighborState, direction);
    }
}
