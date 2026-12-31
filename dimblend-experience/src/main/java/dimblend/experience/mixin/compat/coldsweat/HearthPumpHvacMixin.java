package dimblend.experience.mixin.compat.coldsweat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.momosoftworks.coldsweat.common.block.IceboxBlock;
import com.momosoftworks.coldsweat.common.blockentity.BoilerBlockEntity;
import com.momosoftworks.coldsweat.common.blockentity.HearthBlockEntity;
import com.momosoftworks.coldsweat.common.blockentity.IceboxBlockEntity;
import com.momosoftworks.coldsweat.util.world.SpreadPath;
import com.momosoftworks.coldsweat.util.world.WorldHelper;
import dimblend.experience.compat.coldsweat.PumpDrivenHvacAccess;
import dimblend.experience.compat.coldsweat.TrainHvacHelper;
import dimblend.experience.compat.coldsweat.TrainHvacRules;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Cold Sweat {@link HearthBlockEntity} 的两项扩展：
 * <ol>
 *   <li>铜机壳烟囱（{@code dimblend_blocks:copper_encased_smokestack}）被原版壁炉/锅炉/冷冻盒识别为合法直通烟囱；</li>
 *   <li>强加载 Sable 载具上，锅炉/冷冻盒周边存在背对其的高压水泵时进入「泵驱虚拟烟囱模式」：
 *       {@code hasSmokestack = true}、无外观变化、不与真烟囱联动、受红石驱动、遵循 Q5 耗燃策略。</li>
 * </ol>
 */
@Mixin(value = HearthBlockEntity.class, remap = false)
public abstract class HearthPumpHvacMixin implements PumpDrivenHvacAccess {

    @Shadow
    boolean hasSmokestack;

    @Shadow
    boolean isHeatingOn;

    @Shadow
    boolean isCoolingOn;

    @Shadow
    boolean usingHotFuel;

    @Shadow
    boolean usingColdFuel;

    @Shadow
    public int ticksExisted;

    @Shadow
    List<SpreadPath> paths;

    @Shadow
    Set<BlockPos> pathLookup;

    @Shadow
    Map<BlockPos, Direction> pipeEnds;

    @Shadow
    public abstract void checkInputSignal();

    @Shadow
    public abstract int getFuelDrainInterval();

    @Shadow
    public abstract int getHotFuel();

    @Shadow
    public abstract int getColdFuel();

    @Shadow
    public abstract void drainHotFuel(int amount, boolean update);

    @Shadow
    public abstract void drainColdFuel(int amount, boolean update);

    @Shadow
    abstract void resetPaths();

    @Unique
    private boolean dimblend$pumpAttached;

    @Unique
    private int dimblend$servedVentCount;

    @Unique
    private static final String DIMBLEND_PUMP_ATTACHED_TAG = "DimBlendPumpAttached";

    @Unique
    @Override
    public boolean dimblend$isPumpAttached() {
        return this.dimblend$pumpAttached;
    }

    @Unique
    @Override
    public void dimblend$setPumpAttached(boolean attached) {
        this.dimblend$pumpAttached = attached;
    }

    @Unique
    @Override
    public int dimblend$getServedVentCount() {
        return this.dimblend$servedVentCount;
    }

    @Unique
    @Override
    public void dimblend$setServedVentCount(int vents) {
        this.dimblend$servedVentCount = Math.max(0, vents);
    }

    @Unique
    @Override
    public void dimblend$refreshPumpAttachment() {
        HearthBlockEntity self = (HearthBlockEntity) (Object) this;
        if (!TrainHvacHelper.isBoilerOrIcebox(self)) {
            return;
        }
        Level level = self.getLevel();
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        BlockPos pos = self.getBlockPos();
        boolean nowAttached = TrainHvacHelper.hasOutwardHighPressurePumpOnForceLoadedSable(serverLevel, pos);
        if (nowAttached == this.dimblend$pumpAttached) {
            if (nowAttached && !this.hasSmokestack) {
                this.hasSmokestack = true;
                this.checkInputSignal();
            }
            return;
        }
        this.dimblend$pumpAttached = nowAttached;
        if (!nowAttached) {
            this.dimblend$servedVentCount = 0;
        }
        // 切换泵驱/原版模式时彻底清空本地扩散与管端缓存（避免旧种子污染或摘泵后残留占位种子）
        this.pipeEnds.clear();
        this.resetPaths();
        self.checkForSmokestack();
        this.checkInputSignal();

        // 冷冻盒切换泵驱模式时必须保证外观不出现烟囱孔（SMOKESTACK=false）
        if (self instanceof IceboxBlockEntity) {
            BlockState state = self.getBlockState();
            if (state.hasProperty(IceboxBlock.SMOKESTACK)) {
                boolean desiredVisual = !nowAttached
                        && TrainHvacHelper.isVanillaOrCopperSmokestack(serverLevel.getBlockState(pos.above()));
                if (state.getValue(IceboxBlock.SMOKESTACK) != desiredVisual) {
                    serverLevel.setBlock(pos, state.setValue(IceboxBlock.SMOKESTACK, desiredVisual), Block.UPDATE_ALL);
                }
            }
        }
        WorldHelper.syncBlockEntityData(self);
        serverLevel.getChunkSource().blockChanged(pos);
        serverLevel.invalidateCapabilities(pos);
        serverLevel.updateNeighborsAt(pos, self.getBlockState().getBlock());
        TrainHvacHelper.markTubeClimateDirty(serverLevel);
    }

    @Inject(method = "tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V",
            at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$periodicRefreshPumpAttachment(Level level, BlockPos pos, CallbackInfo ci) {
        if (!(level instanceof ServerLevel) || !TrainHvacHelper.isBoilerOrIcebox(this)) {
            return;
        }
        if (this.ticksExisted == 1 || this.ticksExisted % 10 == 0) {
            this.dimblend$refreshPumpAttachment();
        }
    }

    @Inject(method = "checkForSmokestack()Z", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$checkPumpOrCopperSmokestack(CallbackInfoReturnable<Boolean> cir) {
        HearthBlockEntity self = (HearthBlockEntity) (Object) this;
        Level level = self.getLevel();
        if (level == null) {
            return;
        }
        if (TrainHvacHelper.isBoilerOrIcebox(self)) {
            if (level instanceof ServerLevel serverLevel) {
                this.dimblend$pumpAttached =
                        TrainHvacHelper.hasOutwardHighPressurePumpOnForceLoadedSable(serverLevel, self.getBlockPos());
            }
            if (this.dimblend$pumpAttached) {
                this.hasSmokestack = true;
                this.pipeEnds.clear();
                this.pathLookup.clear();
                if (!this.paths.isEmpty()) {
                    this.resetPaths();
                }
                cir.setReturnValue(true);
                return;
            }
        }
        // 非泵驱模式下，正上方是铜机壳烟囱时同样视为接入烟囱
        BlockState above = level.getBlockState(self.getBlockPos().above());
        if (TrainHvacHelper.isCopperEncasedSmokestack(above)) {
            boolean had = this.hasSmokestack;
            this.hasSmokestack = true;
            if (!had) {
                self.getBlockState().updateNeighbourShapes(level, self.getBlockPos(), Block.UPDATE_ALL);
            }
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "tickDrainFuel()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$applyPumpFuelPolicy(CallbackInfo ci) {
        if (!this.dimblend$pumpAttached || !TrainHvacHelper.isBoilerOrIcebox(this)) {
            return;
        }
        int interval = this.getFuelDrainInterval();
        if (interval > 0 && this.ticksExisted % interval == 0) {
            if ((Object) this instanceof BoilerBlockEntity) {
                int amount = TrainHvacRules.fuelDrainAmountForTick(
                        TrainHvacRules.FUEL_POLICY, this.isHeatingOn, this.getHotFuel(), this.dimblend$servedVentCount);
                if (amount > 0) {
                    this.drainHotFuel(amount, true);
                }
            } else if ((Object) this instanceof IceboxBlockEntity) {
                int amount = TrainHvacRules.fuelDrainAmountForTick(
                        TrainHvacRules.FUEL_POLICY, this.isCoolingOn, this.getColdFuel(), this.dimblend$servedVentCount);
                if (amount > 0) {
                    this.drainColdFuel(amount, true);
                }
            }
        }
        ci.cancel();
    }

    @WrapOperation(
            method = "tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/Set;add(Ljava/lang/Object;)Z"),
            require = 1,
            allow = 1
    )
    private boolean dimblend$skipLocalSeedLookupWhenPumpDriven(
            Set<Object> lookup, Object pos, Operation<Boolean> original) {
        if (this.dimblend$pumpAttached) {
            return false;
        }
        return original.call(lookup, pos);
    }

    @Inject(method = "searchForPipeEnds(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)V",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$skipPipeEndSearchWhenPumpDriven(BlockPos pos, Direction dir, CallbackInfo ci) {
        if (this.dimblend$pumpAttached) {
            ci.cancel();
        }
    }

    @Inject(method = "areaContainsEntity(Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockLocalAreaCheckWhenPumpDriven(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (this.dimblend$pumpAttached) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "insulateEntity(Lnet/minecraft/world/entity/LivingEntity;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockLocalInsulationWhenPumpDriven(LivingEntity entity, CallbackInfoReturnable<Boolean> cir) {
        if (this.dimblend$pumpAttached) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isSmartEnabled()Z", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$disableSmartModeWhenPumpDriven(CallbackInfoReturnable<Boolean> cir) {
        if (this.dimblend$pumpAttached) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "spawnRandomAirParticles()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$suppressLocalAirParticlesWhenPumpDriven(CallbackInfo ci) {
        if (this.dimblend$pumpAttached) {
            ci.cancel();
        }
    }

    @Inject(method = "hasCoolingSignal()Z", at = @At("RETURN"), cancellable = true, require = 2, allow = 2)
    private void dimblend$allowTopRedstoneOnPumpDrivenIcebox(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() || !this.dimblend$pumpAttached || !((Object) this instanceof IceboxBlockEntity)) {
            return;
        }
        HearthBlockEntity self = (HearthBlockEntity) (Object) this;
        Level level = self.getLevel();
        if (level != null && level.hasSignal(self.getBlockPos().above(), Direction.UP)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "getUpdateTag(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;",
            at = @At("RETURN"), require = 1, allow = 1)
    private void dimblend$writePumpAttachedTag(HolderLookup.Provider registries,
            CallbackInfoReturnable<CompoundTag> cir) {
        CompoundTag tag = cir.getReturnValue();
        if (tag != null) {
            tag.putBoolean(DIMBLEND_PUMP_ATTACHED_TAG, this.dimblend$pumpAttached);
        }
    }

    @Inject(method = "handleUpdateTag(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$readPumpAttachedTag(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        this.dimblend$pumpAttached = tag.getBoolean(DIMBLEND_PUMP_ATTACHED_TAG);
    }

    // ------------------------------------------------------------------ 铜机壳烟囱在原版壁炉链路中的连通性

    @Inject(method = "isTransferPipe(Lnet/minecraft/world/level/block/state/BlockState;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$treatCopperEncasedSmokestackAsPipe(BlockState state,
            CallbackInfoReturnable<Boolean> cir) {
        if (TrainHvacHelper.isCopperEncasedSmokestack(state)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "pipePointingTo(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$copperEncasedSmokestackPointsAlongAxis(BlockState state, BlockState otherState,
            Direction direction, CallbackInfoReturnable<Boolean> cir) {
        Direction facing = TrainHvacHelper.copperEncasedSmokestackFacing(state);
        if (facing != null) {
            cir.setReturnValue(facing.getAxis() == direction.getAxis());
        }
    }

    @Inject(method = "canSpread(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/core/Direction;Lcom/momosoftworks/coldsweat/util/world/SpreadPath;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$canSpreadThroughCopperEncasedSmokestack(Level level, BlockPos fromPos, BlockPos toPos,
            BlockState fromState, Direction fromDirection, Direction toDirection, SpreadPath newPath,
            CallbackInfoReturnable<Boolean> cir) {
        Direction facing = TrainHvacHelper.copperEncasedSmokestackFacing(fromState);
        if (facing != null) {
            if (facing.getAxis() == toDirection.getAxis()) {
                newPath.setOrigin(toPos);
                cir.setReturnValue(true);
            } else {
                cir.setReturnValue(false);
            }
        }
    }
}
