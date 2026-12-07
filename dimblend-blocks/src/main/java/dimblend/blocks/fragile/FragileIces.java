package dimblend.blocks.fragile;

import dimblend.blocks.DimBlendBlocks;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;

/**
 * 脆冰（{@code dimblend_blocks:fragile_ice}）的注册点。
 *
 * <p>属性逐条对齐原版 {@code Blocks.ICE}（摩擦 0.98、硬度 0.5、玻璃音、不遮挡、随机 tick、
 * 刷怪位只认北极熊、不导电），只把方块类换成 {@link FragileIceBlock}。
 * 没有 {@code requiresCorrectToolForDrops}：徒手即可挖，掉不掉东西由战利品表（精准采集）决定，
 * 与原版冰一致。</p>
 *
 * <p>无外部依赖，常驻注册。</p>
 */
public final class FragileIces {

    /** 生产属性；包内可见，单测直接复用，避免测试替身与真实注册漂移。 */
    static BlockBehaviour.Properties fragileIceProps() {
        return BlockBehaviour.Properties.of()
                .mapColor(MapColor.ICE)
                .friction(0.98F)
                .strength(0.5F)
                .sound(SoundType.GLASS)
                .noOcclusion()
                .randomTicks()
                .isValidSpawn((state, level, pos, entityType) -> entityType == EntityType.POLAR_BEAR)
                .isRedstoneConductor((state, level, pos) -> false);
    }

    public static final DeferredBlock<FragileIceBlock> FRAGILE_ICE =
            DimBlendBlocks.BLOCKS.register("fragile_ice",
                    () -> new FragileIceBlock(fragileIceProps()));

    public static final DeferredItem<BlockItem> FRAGILE_ICE_ITEM =
            DimBlendBlocks.ITEMS.register("fragile_ice",
                    () -> new BlockItem(FRAGILE_ICE.get(), new Item.Properties()));

    /** 触发类加载（BLOCKS/ITEMS 为主类静态字段，注册发生在类初始化时）。 */
    public static void init() {
    }

    private FragileIces() {
    }
}
