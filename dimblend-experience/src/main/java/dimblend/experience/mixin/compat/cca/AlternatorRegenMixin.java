package dimblend.experience.mixin.compat.cca;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.mrh0.createaddition.blocks.alternator.AlternatorBlock;
import com.mrh0.createaddition.blocks.alternator.AlternatorBlockEntity;
import com.mrh0.createaddition.energy.InternalEnergyStorage;
import dimblend.experience.compat.cca.AlternatorRegenAccess;
import dimblend.experience.compat.cca.AlternatorRegenRules;
import dimblend.experience.compat.simurail.ConsistBrakeStrength;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 交流发电机物理转向架再生制动（2026-12-28，Item 8）。
 *
 * <p>贴装条件：{@code FACING == DOWN} 且正下方方块为 {@code simurail:physics_bogey}。
 * 服务端 tick HEAD 读取转向架 {@code getMovementSpeed()/getBrakeStrength()}，按
 * {@link AlternatorRegenRules} 算出 regenRpm 后用 {@code setSpeed(regenRpm)} 直接驱动
 * 转速（原版 tick 随后按 CCA 产能公式产电 + 六面输出），并仅在启动/停止或 RPM 变化
 * >= 1 时 {@code sendData()} 同步；贴装时 {@code calculateStressApplied()} 恒 0，
 * 不会进入过载或触发过载锁存。所有新增成员 private / 实例。</p>
 */
/**
 * 交流发电机物理转向架再生制动（2026-12-28，Item 8）。
 *
 * <p>优先级设为 900（低于默认 1000 的 {@code AlternatorIdleDrainMixin}），确保同 tick 内
 * 先采样最新转向架贴装态 / 速度 / 再生转速，再由漏电 mixin 按同一帧快照执行低速衰减判定。</p>
 */
@Mixin(value = AlternatorBlockEntity.class, priority = 900)
public abstract class AlternatorRegenMixin implements AlternatorRegenAccess {

    @Unique
    private static final ResourceLocation dimblend$PHYSICS_BOGEY_ID =
            ResourceLocation.fromNamespaceAndPath("simurail", "physics_bogey");

    @Shadow(remap = false)
    @Final
    protected InternalEnergyStorage energy;

    @Unique
    private boolean dimblend$bogeyMounted;
    @Unique
    private boolean dimblend$regenActive;
    @Unique
    private float dimblend$regenRpm;
    @Unique
    private double dimblend$bogeySpeedMs;
    @Unique
    private double dimblend$prevAbsSpeed;
    @Unique
    private float dimblend$lastSyncedRpm;
    @Unique
    private boolean dimblend$lastSyncedActive;
    @Unique
    private boolean dimblend$lastSyncedMounted;
    @Unique
    private boolean dimblend$wasRegenControlled;

    @Unique
    private int dimblend$decelGraceTicks;

    @Inject(method = "tick()V", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$updateRegen(CallbackInfo ci) {
        AlternatorBlockEntity self = (AlternatorBlockEntity) (Object) this;
        if (!(self.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        BlockState state = self.getBlockState();
        boolean mounted = state.hasProperty(AlternatorBlock.FACING)
                && state.getValue(AlternatorBlock.FACING) == Direction.DOWN
                && dimblend$isPhysicsBogey(serverLevel.getBlockState(self.getBlockPos().below()));
        this.dimblend$bogeyMounted = mounted;

        double absSpeed = 0.0D;
        boolean braking = false;
        double brakeStrength = 0.0D;
        double prevAbsSpeed = this.dimblend$prevAbsSpeed;
        if (mounted && serverLevel.getBlockEntity(self.getBlockPos().below())
                instanceof PhysicsBogeyBlockEntity bogey) {
            absSpeed = Math.abs(bogey.getMovementSpeed());
            if (absSpeed < 1.0E-4D) {
                absSpeed = ConsistBrakeStrength.subLevelLinearSpeed(serverLevel, self.getBlockPos().below());
            }
            // 读取整列联挂编组的最大刹车信号：转向架顶面装了交流发电机，无法再从同一格顶面输入红石信号。
            brakeStrength = ConsistBrakeStrength.effectiveAtPos(
                    serverLevel, self.getBlockPos().below(), bogey.getBrakeStrength());
            boolean decelNow = AlternatorRegenRules.isBraking(prevAbsSpeed, absSpeed, brakeStrength,
                    brakeStrength >= 1.0D);
            if (decelNow) {
                this.dimblend$decelGraceTicks = 3;
            } else if (brakeStrength > 0.0D && absSpeed > AlternatorRegenRules.MIN_ABS_SPEED_MS
                    && absSpeed <= prevAbsSpeed + 0.005D && this.dimblend$decelGraceTicks > 0) {
                // 吸收物理子步 1–3 tick 内的速度量化平顶，防止发电闪烁断档；一旦提速或松闸立刻清零。
                this.dimblend$decelGraceTicks--;
                decelNow = true;
            } else {
                this.dimblend$decelGraceTicks = 0;
            }
            braking = decelNow;
            this.dimblend$prevAbsSpeed = absSpeed;
        } else {
            this.dimblend$prevAbsSpeed = 0.0D;
            this.dimblend$decelGraceTicks = 0;
        }
        this.dimblend$bogeySpeedMs = absSpeed;

        float newRpm = 0.0F;
        if (braking) {
            double decelFactor = Math.max(0.0D,
                    Math.min(1.0D, Math.max(0.0D, (prevAbsSpeed - absSpeed) * 10.0D)));
            newRpm = AlternatorRegenRules.regenRpm(absSpeed, brakeStrength, decelFactor,
                    AlternatorRegenRules.powerMode);
        }
        this.dimblend$regenRpm = newRpm;
        this.dimblend$regenActive = braking && newRpm > 0.0F;

        if (mounted) {
            // 贴装时由转向架直接驱动转速
            this.dimblend$wasRegenControlled = true;
            self.setSpeed(this.dimblend$regenActive ? newRpm : 0.0F);
        } else if (this.dimblend$wasRegenControlled) {
            // R2-2：再生制动期间拆除下方转向架时立即撤销残留模拟转速并恢复正常动力学网络更新，
            // 同时不覆盖已接入的真实外部动力源（hasSource == true）。
            this.dimblend$wasRegenControlled = false;
            if (AlternatorRegenRules.shouldClearResidualSpeed(true, false, self.hasSource())) {
                self.setSpeed(0.0F);
                self.detachKinetics();
                self.attachKinetics();
            }
        }

        boolean activeChanged = this.dimblend$regenActive != this.dimblend$lastSyncedActive;
        boolean mountedChanged = mounted != this.dimblend$lastSyncedMounted;
        boolean rpmJump = Math.abs(this.dimblend$lastSyncedRpm - newRpm) >= 1.0F;
        if (activeChanged || mountedChanged || rpmJump) {
            this.dimblend$lastSyncedActive = this.dimblend$regenActive;
            this.dimblend$lastSyncedMounted = mounted;
            this.dimblend$lastSyncedRpm = newRpm;
            self.sendData();
        }

        // HIGH_BURST_MASS_SCALED：视觉转速仍 <= 256，按减速度额外补一笔 FE（上限 1500 FE/t）
        if (mounted && braking && AlternatorRegenRules.powerMode == AlternatorRegenRules.PowerMode.HIGH_BURST_MASS_SCALED) {
            double decel = Math.max(0.0D, prevAbsSpeed - absSpeed);
            double massFactor = Math.max(0.0D, brakeStrength) * 1000.0D;
            int burst = AlternatorRegenRules.burstFePerTick(absSpeed, massFactor, decel);
            if (burst > 0) {
                this.energy.internalProduceEnergy(burst);
            }
        }
    }

    /**
     * 紧接 {@code super.tick()}（{@code KineticBlockEntity#tick()}）之后再次锁死再生转速，
     * 防止周期性 {@code validateKinetics()} / {@code attachKinetics()} 在无外部动力源时把
     * {@code speed} 清回 0，从而导致同 tick 紧随其后的产能判定跳过发电极化。
     */
    @Inject(
            method = "tick()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;tick()V",
                    shift = At.Shift.AFTER),
            require = 1,
            allow = 1)
    private void dimblend$reassertRegenSpeedAfterSuperTick(CallbackInfo ci) {
        AlternatorBlockEntity self = (AlternatorBlockEntity) (Object) this;
        if (!(self.getLevel() instanceof ServerLevel) || !this.dimblend$bogeyMounted) {
            return;
        }
        self.setSpeed(this.dimblend$regenActive ? this.dimblend$regenRpm : 0.0F);
    }

    @Inject(method = "calculateStressApplied()F", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$zeroStressWhenBogeyMounted(CallbackInfoReturnable<Float> cir) {
        AlternatorBlockEntity self = (AlternatorBlockEntity) (Object) this;
        BlockState state = self.getBlockState();
        boolean mounted = isBogeyMountedNow(self, state);
        if (mounted) {
            this.dimblend$bogeyMounted = true;
            // 不改父类字段 lastStressApplied（Mixin 禁止 shadow 目标类未声明的父类字段）；
            // 恒返回 0 即可让 Create 每次刷新应力时把缓存值写成 0。
            cir.setReturnValue(0.0F);
        }
    }

    @Unique
    private static boolean isBogeyMountedNow(AlternatorBlockEntity self, BlockState state) {
        if (self.getLevel() == null) {
            return false;
        }
        return state.hasProperty(AlternatorBlock.FACING)
                && state.getValue(AlternatorBlock.FACING) == Direction.DOWN
                && dimblend$isPhysicsBogey(self.getLevel().getBlockState(self.getBlockPos().below()));
    }

    @Unique
    private static boolean dimblend$isPhysicsBogey(BlockState below) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(below.getBlock());
        return dimblend$PHYSICS_BOGEY_ID.equals(id);
    }

    @Override
    public boolean dimblend$isBogeyMounted() {
        return this.dimblend$bogeyMounted;
    }

    @Override
    public boolean dimblend$isRegenActive() {
        return this.dimblend$regenActive;
    }

    @Override
    public float dimblend$getRegenRpm() {
        return this.dimblend$regenRpm;
    }

    @Override
    public double dimblend$getBogeySpeedMs() {
        return this.dimblend$bogeySpeedMs;
    }

    @Override
    public void dimblend$applyRegenClientSync(boolean mounted, boolean active, float rpm, double bogeySpeedMs) {
        this.dimblend$bogeyMounted = mounted;
        this.dimblend$regenActive = active;
        this.dimblend$regenRpm = rpm;
        this.dimblend$bogeySpeedMs = bogeySpeedMs;
    }
}