package dimblend.experience.compat.water;

import dimblend.experience.DimBlend;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid = DimBlend.MODID)
public final class WaterInteractionEvents {

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void useBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!WaterItems.dirty(event.getItemStack())) {
            return;
        }
        var level = event.getLevel();
        var state = level.getBlockState(event.getPos());
        var block = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (WaterRules.ITEM_DRAIN.equals(block)) {
            return;
        }
        if (WaterRules.FLUID_HATCH.equals(block) && state.hasProperty(BlockStateProperties.FACING)) {
            Direction attached = state.getValue(BlockStateProperties.FACING);
            var target = level.getBlockState(event.getPos().relative(attached));
            if (WaterRules.acceptsDirtyPipeWater(BuiltInRegistries.BLOCK.getKey(target.getBlock()))) {
                return;
            }
        }
        // Consume the block hit on both sides so it cannot fall through to bucket placement or the other hand.
        WaterItems.reject(event.getEntity());
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    private WaterInteractionEvents() {
    }
}
