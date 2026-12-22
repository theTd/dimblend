package dimblend.experience.compat.cookery;

import dimblend.experience.DimBlend;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Unconditional registration for {@code dimblend_experience:steamer_campfire} (block, block item
 * and block entity type). No block fluid-handler capability is registered: decision #6 option 2
 * allows manual right-click pouring only, so pipes, pumps and taps can never inject water into the
 * tank.
 */
public final class SteamerCampfireBlocks {

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(DimBlend.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(DimBlend.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(net.minecraft.core.registries.Registries.BLOCK_ENTITY_TYPE, DimBlend.MODID);

    public static final DeferredBlock<SteamerCampfireBlock> STEAMER_CAMPFIRE = BLOCKS.registerBlock(
            "steamer_campfire", SteamerCampfireBlock::new, SteamerCampfireBlock.defaultProperties());

    public static final DeferredItem<BlockItem> STEAMER_CAMPFIRE_ITEM = ITEMS.register("steamer_campfire",
            () -> new BlockItem(STEAMER_CAMPFIRE.get(), new Item.Properties()));

    public static final net.neoforged.neoforge.registries.DeferredHolder<BlockEntityType<?>, BlockEntityType<SteamerCampfireBlockEntity>>
            STEAMER_CAMPFIRE_ENTITY = BLOCK_ENTITY_TYPES.register("steamer_campfire",
            () -> BlockEntityType.Builder.of(SteamerCampfireBlockEntity::new, STEAMER_CAMPFIRE.get()).build(null));

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITY_TYPES.register(modBus);
    }

    private SteamerCampfireBlocks() {
    }
}