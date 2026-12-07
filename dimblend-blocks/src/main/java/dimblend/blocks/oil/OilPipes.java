package dimblend.blocks.oil;

import dimblend.blocks.DimBlendBlocks;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;

/**
 * 抽油管道（{@code dimblend_blocks:oil_pipe}）的注册点。
 *
 * <p>属性：铜音、硬度 3.0 / 爆抗 6.0、{@code requiresCorrectToolForDrops}（配合
 * {@code #minecraft:needs_stone_tool}，木/石镐以下的错误工具挖了不掉东西）、
 * {@code PushReaction.BLOCK}（活塞推不动）、{@code noOcclusion}（细管不遮挡相邻面）。</p>
 *
 * <p>没有配方，只能由 CDG 抽油机（或玩家在创造栏/指令里）放置；战利品表固定掉 1 个铜粒。</p>
 */
public final class OilPipes {

    /** 生产属性；包内可见，单测直接复用，避免测试替身与真实注册漂移。 */
    static BlockBehaviour.Properties oilPipeProps() {
        return BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_ORANGE)
                .strength(3.0F, 6.0F)
                .sound(SoundType.COPPER)
                .noOcclusion()
                .requiresCorrectToolForDrops()
                .pushReaction(PushReaction.BLOCK);
    }

    public static final DeferredBlock<OilPipeBlock> OIL_PIPE =
            DimBlendBlocks.BLOCKS.register("oil_pipe",
                    () -> new OilPipeBlock(oilPipeProps()));

    public static final DeferredItem<BlockItem> OIL_PIPE_ITEM =
            DimBlendBlocks.ITEMS.register("oil_pipe",
                    () -> new BlockItem(OIL_PIPE.get(), new Item.Properties()));

    /** 触发类加载（BLOCKS/ITEMS 为主类静态字段，注册发生在类初始化时）。 */
    public static void init() {
    }

    private OilPipes() {
    }
}
