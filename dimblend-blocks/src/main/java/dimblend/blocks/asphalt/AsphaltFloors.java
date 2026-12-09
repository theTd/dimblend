package dimblend.blocks.asphalt;

import dimblend.blocks.DimBlendBlocks;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;

/**
 * 沥青地板（{@code dimblend_blocks:asphalt_floor}）的注册点。
 *
 * <p>属性按"石质沥青"锁定（决策 #6 {@code carpet_shape_stone_feel}），逐项对齐 CDG 的
 * {@code createdieselgenerators:asphalt_block}（CDGBlocks.java:297-305）：</p>
 * <ul>
 *   <li>{@code speedFactor(1.25F)}：与沥青块完全同一数值，走上去的加速手感一致
 *       （1/16 高度不影响判定，见 {@link AsphaltFloorBlock} 的类注释）；</li>
 *   <li>{@code SoundType.STONE} + {@code MapColor.COLOR_BLACK}：石音、近黑的沥青色；</li>
 *   <li>{@code strength(0.6F, 6.0F)} + {@code requiresCorrectToolForDrops()}：硬度比整块沥青
 *       （1.5F）软，铺路更快、徒手误挖也不至于一下就没；爆抗仍取沥青的 6.0F；
 *       掉不掉东西由镐档位决定（配 {@code #minecraft:mineable/pickaxe}）。</li>
 * </ul>
 *
 * <p>不加 {@code ignitedByLava()}、不进羊毛/易燃 tag：沥青地板不烧。</p>
 *
 * <p>无外部依赖（贴图借 CDG 的命名空间，但类上不引用任何 CDG 类型），常驻注册。</p>
 */
public final class AsphaltFloors {

    /** 与 CDG {@code asphalt_block} 的 {@code speedFactor(1.25f)} 同一数值；单测与 GameTest 直接复用。 */
    public static final float ASPHALT_SPEED_FACTOR = 1.25F;

    /** 生产属性；包内可见，单测直接复用，避免测试替身与真实注册漂移。 */
    static BlockBehaviour.Properties asphaltFloorProps() {
        return BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_BLACK)
                .speedFactor(ASPHALT_SPEED_FACTOR)
                .sound(SoundType.STONE)
                .strength(0.6F, 6.0F)
                .requiresCorrectToolForDrops();
    }

    public static final DeferredBlock<AsphaltFloorBlock> ASPHALT_FLOOR =
            DimBlendBlocks.BLOCKS.register("asphalt_floor",
                    () -> new AsphaltFloorBlock(asphaltFloorProps()));

    public static final DeferredItem<BlockItem> ASPHALT_FLOOR_ITEM =
            DimBlendBlocks.ITEMS.register("asphalt_floor",
                    () -> new BlockItem(ASPHALT_FLOOR.get(), new Item.Properties()));

    /** 触发类加载（BLOCKS/ITEMS 为主类静态字段，注册发生在类初始化时）。 */
    public static void init() {
    }

    private AsphaltFloors() {
    }
}
