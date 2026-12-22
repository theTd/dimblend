package dimblend.experience.mixin.compat.cookery;

import dimblend.experience.compat.cookery.CookwareHeatRules;
import dimblend.experience.compat.cookery.SteamerHeatAccess;
import dimblend.experience.compat.cookery.SteamerHeatRules;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Strict heat-source whitelist and heat-loss shutdown for the Kaleidoscope Cookery steamer
 * ({@code SteamerBlockEntity}):
 * <ul>
 *   <li>Only {@code dimblend_experience:steamer_campfire} that is lit, not smoldering, and still
 *       holds water counts as a heat source. The five stoves and plain campfires are NOT steamer
 *       heat sources (stacked steamers still receive heat from the steamer below).</li>
 *   <li>Cookery's {@code updateLitLevel} leaves {@code litLevel} untouched when the block below is
 *       not a steamer, so losing the heat source (last 1 mB of water used, shovel extinguish, fuel
 *       turning into smoldering, heat source removed) kept a stale {@code litLevel = 4} and every
 *       stacked steamer kept inheriting {@code 3, 2, 1}. The RETURN hook clears it to {@code 0}
 *       when the stack's bottom layer is no longer genuinely heated.</li>
 *   <li>The {@code cookingTick} HEAD guard walks down the continuous steamer stack (max 8) and
 *       cancels cooking immediately (litLevel = 0, next tick cooldown) if the bottom lost heat,
 *       without waiting for the 5-tick update sweep.</li>
 * </ul>
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.SteamerBlockEntity", remap = false)
public abstract class SteamerBlockEntityHeatMixin extends BlockEntity implements SteamerHeatAccess {

    @Shadow(remap = false)
    private int litLevel;

    @Shadow(remap = false)
    public abstract boolean hasHeatSource(Level level);

    private SteamerBlockEntityHeatMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Inject(method = "hasHeatSource(Lnet/minecraft/world/level/Level;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$strictHeatSource(Level level, CallbackInfoReturnable<Boolean> cir) {
        if (level == null) {
            return;
        }
        cir.setReturnValue(CookwareHeatRules.hasHeatForSteamer(level, this.getBlockPos()));
    }

    @Inject(method = "updateLitLevel(Lnet/minecraft/world/level/Level;)V",
            at = @At("RETURN"), require = 1, allow = 1)
    private void dimblend$clearLitLevelOnHeatLoss(Level level, CallbackInfo ci) {
        if (level == null) {
            return;
        }
        BlockPos pos = this.getBlockPos();
        boolean ownHeat = this.hasHeatSource(level);
        BlockEntity below = level.getBlockEntity(pos.below());
        boolean belowIsFullLower = false;
        int belowLitLevel = 0;
        if (below instanceof SteamerHeatAccess belowAccess) {
            belowLitLevel = belowAccess.dimblend$getLitLevel();
            Boolean half = this.dimblend$readHalf(below.getBlockState());
            belowIsFullLower = SteamerHeatRules.isFullLowerHalf(half != null, Boolean.TRUE.equals(half));
        }
        boolean bottomHeated = this.dimblend$isStackBottomHeated(level, pos);
        if (SteamerHeatRules.shouldClearLitLevel(ownHeat, belowIsFullLower, belowLitLevel, bottomHeated)) {
            this.litLevel = 0;
        }
    }

    @Inject(
            method = "cookingTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lcom/github/ysbbbbbb/kaleidoscopecookery/blockentity/kitchen/SteamerBlockEntity;)V",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$interruptCookingWithoutBottomHeat(
            Level level, BlockPos pos, BlockState state, @Coerce Object steamer, CallbackInfo ci) {
        // cookingTick is a private instance method: Mixin 0.8.7 requires ALL target parameters
        // (including the trailing SteamerBlockEntity) before CallbackInfo, not a partial list.
        if (level == null || pos == null) {
            return;
        }
        if (SteamerHeatRules.mustInterruptCooking(this.dimblend$isStackBottomHeated(level, pos))) {
            this.litLevel = 0;
            ci.cancel();
        }
    }

    @Override
    public int dimblend$getLitLevel() {
        return this.litLevel;
    }

    @Override
    public boolean dimblend$hasOwnHeat(Level level) {
        return level != null && this.hasHeatSource(level);
    }

    private boolean dimblend$isStackBottomHeated(Level level, BlockPos pos) {
        BlockPos cursor = pos;
        SteamerHeatAccess bottom = this;
        for (int depth = 0; depth < SteamerHeatRules.MAX_STACK_DEPTH; depth++) {
            BlockEntity below = level.getBlockEntity(cursor.below());
            if (!(below instanceof SteamerHeatAccess access)) {
                break;
            }
            cursor = cursor.below();
            bottom = access;
        }
        if (bottom == this) {
            return this.hasHeatSource(level);
        }
        return bottom.dimblend$hasOwnHeat(level);
    }

    private Boolean dimblend$readHalf(BlockState state) {
        if (state == null) {
            return null;
        }
        for (Map.Entry<Property<?>, Comparable<?>> entry : state.getValues().entrySet()) {
            if (SteamerHeatRules.HALF_PROPERTY.equals(entry.getKey().getName())) {
                return Boolean.TRUE.equals(entry.getValue());
            }
        }
        return null;
    }
}