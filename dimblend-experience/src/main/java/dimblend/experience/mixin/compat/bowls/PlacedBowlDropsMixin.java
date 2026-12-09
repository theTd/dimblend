package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dimblend.experience.compat.bowls.PlacedBowlData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class PlacedBowlDropsMixin {
    @ModifyReturnValue(method = "getDrops", at = @At("RETURN"), require = 1, allow = 1)
    private List<ItemStack> dimblend$updateBowl(List<ItemStack> original, LootParams.Builder params) {
        BlockState state = (BlockState) (Object) this;
        if (!PlacedBowlData.isDish(state)) {
            return original;
        }
        Vec3 origin = params.getOptionalParameter(LootContextParams.ORIGIN);
        boolean ceramic = origin != null
                && PlacedBowlData.ceramicForDrops(params.getLevel(), BlockPos.containing(origin), state);
        return PlacedBowlData.drops(state, original, ceramic);
    }
}
