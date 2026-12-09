package dimblend.experience.compat.bowls;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.function.IntFunction;

public final class BowlRack {
    private BowlRack() {}

    public static ItemStack storedBowl(ItemStack stack) {
        return storedBowl(stack, CeramicBowls::emptyBowl);
    }

    static ItemStack storedBowl(ItemStack stack, IntFunction<ItemStack> emptyBowl) {
        if (!stack.is(Items.BOWL)) {
            return stack;
        }
        ItemStack ceramic = emptyBowl.apply(stack.getCount());
        return ceramic.isEmpty() ? stack : stack.transmuteCopy(ceramic.getItem(), stack.getCount());
    }

    public static ItemStack stateBowls(BlockState state) {
        if (state.getBlock().getStateDefinition().getProperty("bowl_count") instanceof IntegerProperty count) {
            return storedBowl(new ItemStack(Items.BOWL, state.getValue(count)));
        }
        return ItemStack.EMPTY;
    }

    public static IItemHandler inventory(BlockEntity rack) {
        if (rack == null || rack.getLevel() == null) {
            return null;
        }
        return Capabilities.ItemHandler.BLOCK.getCapability(
                rack.getLevel(), rack.getBlockPos(), rack.getBlockState(), rack, null);
    }

    public static void pullFromBelow(Level level, BlockPos pos, IItemHandler rack) {
        if (rack.getStackInSlot(0).getCount() >= rack.getSlotLimit(0)
                || level.getBlockEntity(pos.below()) instanceof HopperBlockEntity) {
            return;
        }
        IItemHandler source = level.getCapability(Capabilities.ItemHandler.BLOCK, pos.below(), Direction.UP);
        if (source == null) {
            return;
        }
        for (int slot = 0; slot < source.getSlots(); slot++) {
            if (!CeramicBowls.isEmptyCeramic(source.getStackInSlot(slot))) {
                continue;
            }
            ItemStack candidate = source.extractItem(slot, 1, true);
            if (!CeramicBowls.isEmptyCeramic(candidate) || !rack.insertItem(0, candidate, true).isEmpty()) {
                continue;
            }
            ItemStack extracted = source.extractItem(slot, 1, false);
            ItemStack leftover = CeramicBowls.isEmptyCeramic(extracted) ? rack.insertItem(0, extracted, false) : extracted;
            if (!leftover.isEmpty()) {
                Block.popResource(level, pos, source.insertItem(slot, leftover, false));
            }
            return;
        }
    }

}
