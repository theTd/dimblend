package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.bowls.CeramicBowls;
import dimblend.experience.compat.bowls.PlacedBowlData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.List;

@Mixin(targets = "org.kaleidoscope_sculk.block.FoodBiteBlock", remap = false)
abstract class SculkPlacedBowlMixin {
    @WrapOperation(method = "eat", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;destroyBlock"
                    + "(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$clearDish(Level level, BlockPos pos, boolean drops, Entity eater,
                                       Operation<Boolean> original) {
        boolean ceramic = PlacedBowlData.ceramic(level, pos, level.getBlockState(pos));
        boolean cleared = original.call(level, pos, drops, eater);
        if (cleared && ceramic && eater instanceof Player player && !player.hasInfiniteMaterials()) {
            Block.popResource(level, pos, CeramicBowls.emptyBowl(1));
        }
        return cleared;
    }

    @WrapOperation(method = "onFinishEating", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 2, allow = 2)
    private boolean dimblend$skipWoodDrop(Level level, Entity entity, Operation<Boolean> original) {
        return !(entity instanceof ItemEntity drop && drop.getItem().is(Items.BOWL)) && original.call(level, entity);
    }

    @ModifyReturnValue(method = "getDrops", at = @At("RETURN"), require = 1, allow = 1)
    private List<ItemStack> dimblend$recoverClearedDish(List<ItemStack> original, BlockState state, LootParams.Builder params) {
        // This block omits its usual bowl drop after the last bite and during explosions without a player.
        Vec3 origin = params.getOptionalParameter(LootContextParams.ORIGIN);
        if (origin == null || !(state.getBlock().getStateDefinition().getProperty("bites") instanceof IntegerProperty bites)
                || state.getValue(bites) == 0 || original.stream().anyMatch(stack -> stack.is(Items.BOWL))
                || !PlacedBowlData.ceramicForDrops(params.getLevel(), BlockPos.containing(origin), state)) {
            return original;
        }
        List<ItemStack> drops = new ArrayList<>(original);
        ItemStack bowl = CeramicBowls.emptyBowl(1);
        if (!bowl.isEmpty()) {
            drops.add(bowl);
        }
        return drops;
    }
}
