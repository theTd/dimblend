package dimblend.experience.mixin.ignition;

import com.jesz.createdieselgenerators.CDGDataComponents;
import com.jesz.createdieselgenerators.CDGTags;
import com.jesz.createdieselgenerators.content.tools.lighter.LighterItem;
import com.jesz.createdieselgenerators.content.tools.lighter.LighterState;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.cdg.LighterParity;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = LighterItem.class, remap = false)
abstract class LighterItemParityMixin extends Item {
    private LighterItemParityMixin(Properties properties) {
        super(properties);
    }

    @Override
    public boolean canPerformAction(ItemStack stack, ItemAbility ability) {
        if ((ability == ItemAbilities.FIRESTARTER_LIGHT || ability == ItemAbility.get("light_campfire"))
                && LighterParity.isLitLighter(stack)) {
            return true;
        }
        return super.canPerformAction(stack, ability);
    }

    @Inject(method = "useOn(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$useLitLighter(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        ItemStack stack = context.getItemInHand();
        if (stack.get(CDGDataComponents.LIGHTER_STATE) != LighterState.OPEN_IGNITED) {
            return; // CDG handles opening and closing the lighter.
        }
        Level level = context.getLevel();
        if (!LighterParity.isLitLighter(stack, level)) {
            stack.set(CDGDataComponents.LIGHTER_STATE, LighterState.OPEN);
            cir.setReturnValue(InteractionResult.FAIL);
            return;
        }
        Player player = context.getPlayer();
        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);
        BlockState modified = state.getToolModifiedState(context, ItemAbilities.FIRESTARTER_LIGHT, false);
        if (modified == null && state.is(CDGTags.LIGHTER_LIGHTABLE)
                && state.hasProperty(BlockStateProperties.LIT) && !state.getValue(BlockStateProperties.LIT)) {
            modified = state.setValue(BlockStateProperties.LIT, true);
        }
        if (modified != null) {
            if (!level.setBlock(pos, modified, 11)) {
                cir.setReturnValue(InteractionResult.FAIL);
                return;
            }
            level.gameEvent(GameEvent.BLOCK_CHANGE, pos, GameEvent.Context.of(player, modified));
        } else {
            BlockPos firePos = pos.relative(context.getClickedFace());
            if (!BaseFireBlock.canBePlacedAt(level, firePos, context.getHorizontalDirection())) {
                var result = player == null ? InteractionResult.PASS
                        : ((LighterItem) (Object) this).use(level, player, context.getHand()).getResult();
                cir.setReturnValue(result);
                return;
            }
            BlockState fire = BaseFireBlock.getState(level, firePos);
            if (!level.setBlock(firePos, fire, 11)) {
                cir.setReturnValue(InteractionResult.FAIL);
                return;
            }
            level.gameEvent(player, GameEvent.BLOCK_PLACE, firePos);
            if (player instanceof ServerPlayer serverPlayer) {
                CriteriaTriggers.PLACED_BLOCK.trigger(serverPlayer, firePos, stack);
            }
            pos = firePos;
        }
        level.playSound(player, pos, SoundEvents.FLINTANDSTEEL_USE, SoundSource.BLOCKS,
                1.0F, level.getRandom().nextFloat() * 0.4F + 0.8F);
        LighterParity.consumeIgniteFuel(stack, level, player);
        cir.setReturnValue(InteractionResult.sidedSuccess(level.isClientSide()));
    }

    @WrapOperation(method = "use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;"
            + "Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResultHolder;",
            at = @At(value = "INVOKE", target = "Lcom/jesz/createdieselgenerators/content/tools/lighter/LighterItem;"
                    + "writeFluid(Lnet/minecraft/world/item/ItemStack;Lnet/neoforged/neoforge/fluids/FluidStack;)V"),
            require = 1, allow = 1)
    private void dimblend$useFuelOnOpening(LighterItem lighter, ItemStack stack, FluidStack after,
                                          Operation<Void> original, Level level, Player player) {
        if (!player.hasInfiniteMaterials()) {
            original.call(lighter, stack, after);
            if (after.isEmpty()) {
                stack.set(CDGDataComponents.LIGHTER_STATE, LighterState.OPEN);
            }
        }
    }
}
