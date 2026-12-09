package dimblend.experience.mixin.compat.bowls;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dimblend.experience.compat.bowls.CeramicBowls;
import dimblend.experience.compat.bowls.PlacedBowlData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.block.food.FoodBiteBlock", remap = false)
abstract class TwilightCakeBowlMixin {
    @WrapMethod(method = "useWithoutItem", require = 1, allow = 1)
    private InteractionResult dimblend$returnBowlFromTwilightCake(BlockState state, Level level, BlockPos pos,
            Player player, BlockHitResult hit, Operation<InteractionResult> original) {
        // Twilight clears these two cakes with removeBlock instead of asking the loot table.
        String id = PlacedBowlData.id(state).toString();
        boolean ceramic = level instanceof ServerLevel && !player.hasInfiniteMaterials()
                && (id.equals("kaleidoscope_twilight:glacier_cake") || id.equals("kaleidoscope_twilight:witchcraft_cake"))
                && PlacedBowlData.ceramic(level, pos, state);
        InteractionResult result = original.call(state, level, pos, player, hit);
        if (ceramic && result.consumesAction() && !level.getBlockState(pos).is(state.getBlock())) {
            Block.popResource(level, pos, CeramicBowls.emptyBowl(1));
        }
        return result;
    }
}
