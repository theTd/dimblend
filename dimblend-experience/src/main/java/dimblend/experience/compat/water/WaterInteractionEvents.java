package dimblend.experience.compat.water;

import dimblend.experience.DimBlend;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid = DimBlend.MODID)
public final class WaterInteractionEvents {

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void useBlock(PlayerInteractEvent.RightClickBlock event) {
        var player = event.getEntity();
        if (player.hasInfiniteMaterials() || !WaterItems.dirty(event.getItemStack())) {
            return;
        }
        var level = event.getLevel();
        var pos = event.getPos();
        var state = level.getBlockState(pos);
        var block = WaterFluids.blockId(state);
        if (WaterRules.ITEM_DRAIN.equals(block) || WaterRules.FILTER_FRAME.equals(block)) {
            return;
        }
        if (WaterRules.FLUID_HATCH.equals(block)) {
            var attached = pos.relative(state.getValue(BlockStateProperties.HORIZONTAL_FACING));
            if (WaterRules.acceptsDirtyPipeWater(WaterFluids.blockId(level.getBlockState(attached)))) {
                return;
            }
        } else if (!(state.getBlock() instanceof AbstractCauldronBlock)
                && !WaterRules.hasDirectFluidInteraction(block)
                && level.getCapability(Capabilities.FluidHandler.BLOCK, pos, event.getFace()) == null
                && level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null) == null) {
            return;
        }
        // Consume the block hit on both sides so it cannot fall through to bucket placement or the other hand.
        WaterItems.reject(player);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    private WaterInteractionEvents() {
    }
}
