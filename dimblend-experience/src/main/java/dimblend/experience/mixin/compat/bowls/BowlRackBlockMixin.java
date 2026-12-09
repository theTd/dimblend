package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.experience.compat.bowls.BowlRack;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.ArrayList;
import java.util.List;

@Mixin(targets = "com.bmt.kaleidoscope_chinesefood.block.BowlStackBlock", remap = false)
abstract class BowlRackBlockMixin {
    @WrapOperation(method = "lambda$useWithoutItem$1", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/world/item/Item;)Z"),
            require = 1, allow = 1)
    private static boolean dimblend$insertCeramic(ItemStack held, Item wooden, Operation<Boolean> original) {
        return CeramicBowls.isEmptyCeramic(held);
    }

    @WrapOperation(method = "lambda$useWithoutItem$1", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;addItem(Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 1, allow = 1)
    private static boolean dimblend$giveBowl(Player player, ItemStack bowl, Operation<Boolean> original) {
        if (!original.call(player, bowl)) {
            player.drop(bowl, false);
        }
        return true;
    }

    @WrapOperation(method = "lambda$useWithoutItem$1", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"), require = 1, allow = 1)
    private static void dimblend$shrinkAfterInsert(ItemStack held, int count, Operation<Void> original) {
        // Commit the hand debit only after the rack accepted the actual stack.
    }

    @WrapOperation(method = "lambda$useWithoutItem$1", at = @At(value = "INVOKE",
            target = "Lcom/bmt/kaleidoscope_chinesefood/block/entity/BowlStackBlockEntity;addBowl()Z"),
            require = 1, allow = 1)
    private static boolean dimblend$insertHeldStack(@Coerce Object rack, Operation<Boolean> original,
                                                     @Local(argsOnly = true) Player player) {
        IItemHandler inventory = BowlRack.inventory((BlockEntity) rack);
        ItemStack held = player.getMainHandItem();
        if (inventory == null || !inventory.insertItem(0, held.copyWithCount(1), false).isEmpty()) {
            return false;
        }
        if (!player.hasInfiniteMaterials()) {
            held.shrink(1);
        }
        return true;
    }

    @ModifyReturnValue(method = "getDrops", at = @At("RETURN"), require = 1, allow = 1)
    private List<ItemStack> dimblend$storedDrops(List<ItemStack> drops, BlockState state, LootParams.Builder params) {
        BlockEntity rack = params.getOptionalParameter(LootContextParams.BLOCK_ENTITY);
        IItemHandler inventory = BowlRack.inventory(rack);
        List<ItemStack> result = new ArrayList<>(drops.size() + 1);
        for (ItemStack drop : drops) {
            if (!drop.is(Items.BOWL)) {
                result.add(drop);
            } else if (inventory == null) {
                result.add(BowlRack.storedBowl(drop));
            }
        }
        if (inventory != null) {
            ItemStack stored = BowlRack.storedBowl(inventory.getStackInSlot(0)).copy();
            if (!stored.isEmpty()) {
                result.add(stored);
            }
        }
        return result;
    }

    @WrapOperation(method = "playerDestroy", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/Containers;dropItemStack"
                    + "(Lnet/minecraft/world/level/Level;DDDLnet/minecraft/world/item/ItemStack;)V"),
            require = 1, allow = 1)
    private void dimblend$avoidSecondDrop(Level level, double x, double y, double z, ItemStack bowls,
                                          Operation<Void> original) {
        // playerWillDestroy handles creative removal, and getDrops reads the stored contents for normal loot.
    }
}
