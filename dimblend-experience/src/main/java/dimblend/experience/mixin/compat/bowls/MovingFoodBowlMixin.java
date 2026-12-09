package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import dimblend.experience.compat.bowls.CeramicBowls;
import dimblend.experience.compat.bowls.MovingBowlData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "com.sshakusora.kaleidoscope_contraption.content.behaviour.interaction.FoodBiteBlockMovingInteraction",
        remap = false)
abstract class MovingFoodBowlMixin {
    private static final String STRUCTURE_INFO_CONSTRUCTOR =
            "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/nbt/CompoundTag;)"
                    + "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate$StructureBlockInfo;";

    @WrapOperation(method = {"dropLootItems", "dropDefaultLootItems"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 2, allow = 2)
    private boolean dimblend$dropBowl(Level level, Entity entity, Operation<Boolean> original,
                                      BlockState state, AbstractContraptionEntity contraption, BlockPos pos) {
        if (entity instanceof ItemEntity drop && drop.getItem().is(Items.BOWL)) {
            if (!MovingBowlData.isCeramic(contraption.getContraption().getBlocks().get(pos))) {
                return false;
            }
            ItemStack bowl = CeramicBowls.emptyBowl(drop.getItem().getCount());
            if (bowl.isEmpty()) {
                return false;
            }
            drop.setItem(bowl);
        }
        return original.call(level, entity);
    }

    @WrapOperation(method = "handleReplacement", at = @At(value = "NEW", target = STRUCTURE_INFO_CONSTRUCTOR),
            require = 1, allow = 1)
    private StructureBlockInfo dimblend$replaceDish(BlockPos pos, BlockState state, CompoundTag tag,
                                                    Operation<StructureBlockInfo> original, @Local ItemStack held) {
        return MovingBowlData.withBowl(original.call(pos, state, tag), CeramicBowls.isMarked(held));
    }

    @WrapOperation(method = {"replaceWithOneByTwoBlock", "replaceWithThreeByThreeBlock", "placeSingleBlock"},
            at = @At(value = "NEW", target = STRUCTURE_INFO_CONSTRUCTOR), require = 4, allow = 4)
    private StructureBlockInfo dimblend$replaceDishFromArgument(BlockPos pos, BlockState state, CompoundTag tag,
                                                                Operation<StructureBlockInfo> original,
                                                                @Local(argsOnly = true) ItemStack held) {
        return MovingBowlData.withBowl(original.call(pos, state, tag), CeramicBowls.isMarked(held));
    }
}
