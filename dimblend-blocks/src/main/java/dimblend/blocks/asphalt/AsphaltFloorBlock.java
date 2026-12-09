package dimblend.blocks.asphalt;

import com.mojang.serialization.MapCodec;

import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * 沥青地板（{@code dimblend_blocks:asphalt_floor}）：把沥青的"石质手感"铺成 1/16 厚的地板。
 *
 * <p>直接继承原版 {@link CarpetBlock}，形状/支撑/回读全部照抄，不覆写任何行为：</p>
 * <ul>
 *   <li>{@code SHAPE = Block.box(0.0, 0.0, 0.0, 16.0, 1.0, 16.0)}（CarpetBlock.java:16）——
 *       碰撞箱只有 1/16 高，走上去不会顶到半砖那样抬升视线；</li>
 *   <li>{@code canSurvive} 只要求下方不是空气（{@code CarpetBlock.java:42-44}），
 *       {@code updateShape} 在支撑消失时返回空气（CarpetBlock.java:33-39），
 *       引擎随后走 {@code Block#updateOrDestroy} → {@code destroyBlock(pos, true)} 把地板弹成掉落物；</li>
 *   <li>行走速度不吃"1/16 高度"的亏：{@code Entity#getBlockSpeedFactor}
 *       （原版 mcsrc-1.21.1 {@code Entity.java:835-843}，NeoForge 补丁源为 851-855）
 *       先读 {@code blockPosition()} 的方块，脚踩在地板上时命中的就是本方块，
 *       因此注册处的 {@code speedFactor(1.25F)} 与整块沥青（CDG {@code asphalt_block}）完全等效；</li>
 *   <li>没有 CODEC 覆写就会在存档回读时退回原版地毯，所以自带一份 {@link #CODEC}。</li>
 * </ul>
 */
public class AsphaltFloorBlock extends CarpetBlock {

    public static final MapCodec<AsphaltFloorBlock> CODEC = simpleCodec(AsphaltFloorBlock::new);

    public AsphaltFloorBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends CarpetBlock> codec() {
        return CODEC;
    }
}
