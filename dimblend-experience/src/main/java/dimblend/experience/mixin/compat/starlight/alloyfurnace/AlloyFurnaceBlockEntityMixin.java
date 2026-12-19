package dimblend.experience.mixin.compat.starlight.alloyfurnace;

import cn.leolezury.eternalstarlight.common.block.AlloyFurnaceBlock;
import cn.leolezury.eternalstarlight.common.block.entity.AlloyFurnaceBlockEntity;
import dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoAccess;
import dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoRules;
import dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoService;
import dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoState;
import java.util.Arrays;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Eternal Starlight 合金炉自动模式的服务端核心：
 *
 * <ul>
 *   <li>承载 {@link AlloyFurnaceAutoState}（开关 / 停机 / 暂停燃料 / 轮询游标）与 9 格幽灵过滤；</li>
 *   <li>接管 {@code tick} 的三处 {@code canBurn()} 门（点火 / 进度 / 完工），实现冷却、过热与废料保护；</li>
 *   <li>自动模式下改写自动标题、NBT 持久化、{@code WorldlyContainer} 面槽位/可插/可抽规则。</li>
 * </ul>
 *
 * <p>{@code canPlaceItemThroughFace} 在 RETURN 处修正（沿用 ES 原判定的 top-up 结果，避免递归调用自身）。</p>
 */
@Mixin(value = AlloyFurnaceBlockEntity.class, remap = false)
public abstract class AlloyFurnaceBlockEntityMixin implements AlloyFurnaceAutoAccess {

    @Shadow
    private NonNullList<ItemStack> items;

    @Shadow
    private int litTicks;

    @Shadow
    private int totalLitTicks;

    @Shadow
    private int burnTicks;

    @Shadow
    private int totalBurnTicks;

    @Shadow
    private int overheatTicks;

    @Shadow
    private int coolingTicks;

    @Shadow
    private boolean canBurn() {
        throw new AssertionError("shadow");
    }

    @Unique
    private final AlloyFurnaceAutoState dimblend$auto = new AlloyFurnaceAutoState();

    @Unique
    @Nullable
    private ItemStack[] dimblend$filters;

    // NB-3：跨 tick 记录 lit / stopped 初值，用于在恢复燃料或进入停机时补发方块更新与脏标记。
    @Unique
    private int dimblend$tickOldLit;

    @Unique
    private boolean dimblend$tickOldStopped;

    // 批次 1220：跨 tick 记录暂停燃料快照，停机/暂停燃料变化时同步给客户端（BER 蓝焰 + UI 蓝色燃料条）。
    @Unique
    private int dimblend$tickOldPausedLit;

    @Unique
    private int dimblend$tickOldPausedTotal;

    @Unique
    private boolean dimblend$pauseStateChanged() {
        return this.dimblend$auto.pausedLitTicks() != this.dimblend$tickOldPausedLit
                || this.dimblend$auto.pausedTotalLitTicks() != this.dimblend$tickOldPausedTotal;
    }

    @Unique
    private ItemStack[] dimblend$filterArray() {
        ItemStack[] filters = this.dimblend$filters;
        if (filters == null) {
            filters = new ItemStack[AlloyFurnaceAutoRules.GRID_COUNT];
            Arrays.fill(filters, ItemStack.EMPTY);
            this.dimblend$filters = filters;
        }
        return filters;
    }

    @Unique
    private boolean dimblend$originalCanBurn() {
        return this.canBurn();
    }

    // ------------------------------------------------------------------ AlloyFurnaceAutoAccess

    @Override
    public int litTicks() {
        return this.litTicks;
    }

    @Override
    public void setLitTicks(int value) {
        this.litTicks = value;
    }

    @Override
    public int totalLitTicks() {
        return this.totalLitTicks;
    }

    @Override
    public void setTotalLitTicks(int value) {
        this.totalLitTicks = value;
    }

    @Override
    public int burnTicks() {
        return this.burnTicks;
    }

    @Override
    public int totalBurnTicks() {
        return this.totalBurnTicks;
    }

    @Override
    public int overheatTicks() {
        return this.overheatTicks;
    }

    @Override
    public int coolingTicks() {
        return this.coolingTicks;
    }

    @Override
    public boolean recipeReady() {
        return this.canBurn();
    }

    @Override
    public boolean hasCoolant() {
        return this.coolingTicks > 0
                || AlloyFurnaceBlockEntity.isCoolingItem(this.items.get(AlloyFurnaceAutoRules.COOLANT_SLOT));
    }

    @Override
    public boolean hasWaste() {
        return !this.items.get(AlloyFurnaceAutoRules.WASTE_SLOT_A).isEmpty()
                || !this.items.get(AlloyFurnaceAutoRules.WASTE_SLOT_B).isEmpty();
    }

    @Override
    public boolean dimblend$isAutoMode() {
        return this.dimblend$auto.isAutoMode();
    }

    @Override
    public boolean dimblend$isStopped() {
        return this.dimblend$auto.isStopped();
    }

    @Override
    public int dimblend$getPausedLitTicks() {
        return this.dimblend$auto.pausedLitTicks();
    }

    @Override
    public int dimblend$getPausedTotalLitTicks() {
        return this.dimblend$auto.pausedTotalLitTicks();
    }

    @Override
    public boolean dimblend$tryEnableAutoMode() {
        return this.dimblend$auto.tryEnableAutoMode();
    }

    @Override
    public ItemStack dimblend$getFilter(int grid) {
        return AlloyFurnaceAutoRules.isGridSlot(grid) ? this.dimblend$filterArray()[grid] : ItemStack.EMPTY;
    }

    @Override
    public ItemStack[] dimblend$copyFilters() {
        // Sponge Mixin 0.15.2 在 transformMethodRef 中对数组 .clone()（INVOKEVIRTUAL [L...;::clone）
        // 调 ClassInfo.forName("[L...;") 返回 null 并抛 NPE，必须改用 Arrays.copyOf。
        ItemStack[] filters = this.dimblend$filterArray();
        return Arrays.copyOf(filters, filters.length);
    }

    @Override
    public void dimblend$setFilter(int grid, ItemStack stack) {
        if (!AlloyFurnaceAutoRules.isGridSlot(grid)) {
            return;
        }
        this.dimblend$filterArray()[grid] =
                stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
    }

    @Override
    public int dimblend$getRr() {
        return this.dimblend$auto.rrStart();
    }

    @Override
    public void dimblend$setRr(int value) {
        this.dimblend$auto.setRrStart(value);
    }

    @Override
    public void dimblend$markChanged() {
        ((BlockEntity) (Object) this).setChanged();
    }

    // ------------------------------------------------------------------ tick

    @Inject(method = "tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lcn/leolezury/eternalstarlight/common/block/entity/AlloyFurnaceBlockEntity;)V",
            at = @At("HEAD"), remap = false, require = 1, allow = 1)
    private static void dimblend$onTickHead(Level level, BlockPos pos, BlockState state,
            AlloyFurnaceBlockEntity entity, CallbackInfo ci) {
        if (level.isClientSide) {
            return;
        }
        AlloyFurnaceBlockEntityMixin self = (AlloyFurnaceBlockEntityMixin) (Object) entity;
        self.dimblend$tickOldLit = self.litTicks;
        self.dimblend$tickOldStopped = self.dimblend$auto.isStopped();
        self.dimblend$tickOldPausedLit = self.dimblend$auto.pausedLitTicks();
        self.dimblend$tickOldPausedTotal = self.dimblend$auto.pausedTotalLitTicks();
        self.dimblend$auto.onTickHead(self);
        // NB-3：tick HEAD 里恢复暂停燃料（0 → >0）或停机状态翻转时，补发方块更新与 setChanged，
        // 让客户端点燃贴图与区块脏状态保持一致（ES 原版只在自身检测到 lit 变化时同步）。
        boolean resumed = self.dimblend$tickOldLit <= 0 && self.litTicks > 0;
        boolean stoppedChanged = self.dimblend$auto.isStopped() != self.dimblend$tickOldStopped;
        boolean pauseChanged = self.dimblend$pauseStateChanged();
        if (resumed || stoppedChanged || pauseChanged) {
            level.sendBlockUpdated(pos, state, state, 3);
            entity.setChanged();
        }
        // 批次 1220：进入/退出停机或暂停燃料变化时，立即向打开界面的玩家重推同步包。
        if (stoppedChanged || pauseChanged) {
            AlloyFurnaceAutoService.broadcastStateChange(level, entity);
        }
    }

    @Inject(method = "tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lcn/leolezury/eternalstarlight/common/block/entity/AlloyFurnaceBlockEntity;)V",
            at = @At("RETURN"), remap = false, require = 1, allow = 1)
    private static void dimblend$onTickReturn(Level level, BlockPos pos, BlockState state,
            AlloyFurnaceBlockEntity entity, CallbackInfo ci) {
        if (level.isClientSide) {
            return;
        }
        AlloyFurnaceBlockEntityMixin self = (AlloyFurnaceBlockEntityMixin) (Object) entity;
        self.dimblend$auto.onTickReturn(self);
        // NB-3：tick RETURN 里刚进入停机（或 lit 是否点燃的布尔态翻转）时补发方块更新与 setChanged。
        boolean becameStopped = !self.dimblend$tickOldStopped && self.dimblend$auto.isStopped();
        boolean stoppedChanged = self.dimblend$auto.isStopped() != self.dimblend$tickOldStopped;
        boolean pauseChanged = self.dimblend$pauseStateChanged();
        boolean litFlipped = (self.dimblend$tickOldLit > 0) != (self.litTicks > 0);
        if (becameStopped || stoppedChanged || pauseChanged || litFlipped) {
            level.sendBlockUpdated(pos, state, state, 3);
            entity.setChanged();
        }
        // 批次 1220：进入停机 / 暂停燃料更新后立即重推同步包，界面与 BER 无需等下次开窗。
        if (stoppedChanged || pauseChanged) {
            AlloyFurnaceAutoService.broadcastStateChange(level, entity);
        }
    }

    @Redirect(method = "tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lcn/leolezury/eternalstarlight/common/block/entity/AlloyFurnaceBlockEntity;)V",
            at = @At(value = "INVOKE", target = "Lcn/leolezury/eternalstarlight/common/block/entity/AlloyFurnaceBlockEntity;canBurn()Z", ordinal = 0),
            remap = false, require = 1, allow = 1)
    private static boolean dimblend$filterIgnition(AlloyFurnaceBlockEntity entity) {
        AlloyFurnaceBlockEntityMixin self = (AlloyFurnaceBlockEntityMixin) (Object) entity;
        return self.dimblend$auto.filterIgnition(self, self.dimblend$originalCanBurn());
    }

    @Redirect(method = "tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lcn/leolezury/eternalstarlight/common/block/entity/AlloyFurnaceBlockEntity;)V",
            at = @At(value = "INVOKE", target = "Lcn/leolezury/eternalstarlight/common/block/entity/AlloyFurnaceBlockEntity;canBurn()Z", ordinal = 1),
            remap = false, require = 1, allow = 1)
    private static boolean dimblend$filterProgress(AlloyFurnaceBlockEntity entity) {
        AlloyFurnaceBlockEntityMixin self = (AlloyFurnaceBlockEntityMixin) (Object) entity;
        return self.dimblend$auto.filterProgress(self, self.dimblend$originalCanBurn());
    }

    @Redirect(method = "tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lcn/leolezury/eternalstarlight/common/block/entity/AlloyFurnaceBlockEntity;)V",
            at = @At(value = "INVOKE", target = "Lcn/leolezury/eternalstarlight/common/block/entity/AlloyFurnaceBlockEntity;canBurn()Z", ordinal = 2),
            remap = false, require = 1, allow = 1)
    private static boolean dimblend$filterCompletion(AlloyFurnaceBlockEntity entity) {
        AlloyFurnaceBlockEntityMixin self = (AlloyFurnaceBlockEntityMixin) (Object) entity;
        return self.dimblend$auto.filterCompletion(self, self.dimblend$originalCanBurn());
    }

    // ------------------------------------------------------------------ 标题 / NBT

    @Inject(method = "getDefaultName()Lnet/minecraft/network/chat/Component;", at = @At("HEAD"), cancellable = true,
            remap = false, require = 1, allow = 1)
    private void dimblend$getDefaultName(CallbackInfoReturnable<Component> cir) {
        if (this.dimblend$auto.isAutoMode()) {
            cir.setReturnValue(Component.translatable(AlloyFurnaceAutoRules.TITLE_KEY));
        }
    }

    @Inject(method = "saveAdditional(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V",
            at = @At("TAIL"), remap = false, require = 1, allow = 1)
    private void dimblend$saveAuto(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        AlloyFurnaceAutoState state = this.dimblend$auto;
        if (!state.isAutoMode()) {
            return;
        }
        tag.putBoolean(AlloyFurnaceAutoRules.TAG_AUTO_MODE, true);
        tag.putBoolean(AlloyFurnaceAutoRules.TAG_STOP_PENDING, state.isStopPending());
        tag.putBoolean(AlloyFurnaceAutoRules.TAG_STOPPED, state.isStopped());
        tag.putInt(AlloyFurnaceAutoRules.TAG_PAUSED_LIT_TICKS, state.pausedLitTicks());
        tag.putInt(AlloyFurnaceAutoRules.TAG_PAUSED_TOTAL_LIT_TICKS, state.pausedTotalLitTicks());
        tag.putInt(AlloyFurnaceAutoRules.TAG_RR_START, state.rrStart());
        NonNullList<ItemStack> list = NonNullList.withSize(AlloyFurnaceAutoRules.GRID_COUNT, ItemStack.EMPTY);
        ItemStack[] filters = this.dimblend$filterArray();
        for (int i = 0; i < AlloyFurnaceAutoRules.GRID_COUNT; i++) {
            list.set(i, filters[i]);
        }
        tag.put(AlloyFurnaceAutoRules.TAG_FILTERS,
                ContainerHelper.saveAllItems(new CompoundTag(), list, registries));
    }

    @Inject(method = "loadAdditional(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V",
            at = @At("TAIL"), remap = false, require = 1, allow = 1)
    private void dimblend$loadAuto(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        this.dimblend$auto.load(
                tag.getBoolean(AlloyFurnaceAutoRules.TAG_AUTO_MODE),
                tag.getBoolean(AlloyFurnaceAutoRules.TAG_STOP_PENDING),
                tag.getBoolean(AlloyFurnaceAutoRules.TAG_STOPPED),
                tag.getInt(AlloyFurnaceAutoRules.TAG_PAUSED_LIT_TICKS),
                tag.getInt(AlloyFurnaceAutoRules.TAG_PAUSED_TOTAL_LIT_TICKS),
                tag.getInt(AlloyFurnaceAutoRules.TAG_RR_START));
        ItemStack[] filters = this.dimblend$filterArray();
        Arrays.fill(filters, ItemStack.EMPTY);
        if (tag.contains(AlloyFurnaceAutoRules.TAG_FILTERS, Tag.TAG_COMPOUND)) {
            NonNullList<ItemStack> list = NonNullList.withSize(AlloyFurnaceAutoRules.GRID_COUNT, ItemStack.EMPTY);
            ContainerHelper.loadAllItems(tag.getCompound(AlloyFurnaceAutoRules.TAG_FILTERS), list, registries);
            for (int i = 0; i < AlloyFurnaceAutoRules.GRID_COUNT; i++) {
                ItemStack stack = list.get(i);
                filters[i] = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
            }
        }
    }

    // ------------------------------------------------------------------ WorldlyContainer 面规则

    @Inject(method = "getSlotsForFace(Lnet/minecraft/core/Direction;)[I", at = @At("HEAD"), cancellable = true,
            remap = false, require = 1, allow = 1)
    private void dimblend$getSlotsForFace(Direction side, CallbackInfoReturnable<int[]> cir) {
        cir.setReturnValue(AlloyFurnaceAutoService.slotsForFace(side, this.dimblend$auto.isAutoMode()));
    }

    @Inject(method = "canPlaceItemThroughFace(ILnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Direction;)Z",
            at = @At("RETURN"), cancellable = true, remap = false, require = 3, allow = 3)
    private void dimblend$canPlaceItemThroughFace(int index, ItemStack stack, Direction direction,
            CallbackInfoReturnable<Boolean> cir) {
        AlloyFurnaceBlockEntity self = (AlloyFurnaceBlockEntity) (Object) this;
        cir.setReturnValue(AlloyFurnaceAutoService.adjustCanPlaceThroughFace(self, index, stack, direction,
                cir.getReturnValueZ()));
    }

    @Inject(method = "canTakeItemThroughFace(ILnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Direction;)Z",
            at = @At("HEAD"), cancellable = true, remap = false, require = 1, allow = 1)
    private void dimblend$canTakeItemThroughFace(int index, ItemStack stack, Direction direction,
            CallbackInfoReturnable<Boolean> cir) {
        Direction facing = ((BlockEntity) (Object) this).getBlockState()
                .getOptionalValue(AlloyFurnaceBlock.FACING).orElse(null);
        cir.setReturnValue(AlloyFurnaceAutoService.canExtractThroughFace((AlloyFurnaceAutoAccess) (Object) this, facing,
                index, direction));
    }
}