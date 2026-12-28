package dimblend.experience.mixin.compat.propulsion;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour;
import com.simibubi.create.foundation.fluid.SmartFluidTank;
import dev.propulsionteam.propulsionsimulated.content.platinum.CoralGeneratorBlockEntity;
import dimblend.experience.compat.propulsion.FuelCellCompat;
import dimblend.experience.compat.propulsion.FuelCellRules;
import dimblend.experience.compat.propulsion.FuelCellRules.EnergyStep;
import dimblend.experience.compat.propulsion.FuelCellStateAccess;
import dimblend.experience.compat.sable.SableWorldPosition;
import dimblend.experience.loot.UnvisitedLootParticleRules;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 燃料电池（{@code createpropulsion:coral_generator}）全面重做（2026-12-28，Item 7）。
 *
 * <p>目标类字节码基线（createpropulsion 1.1.4，javap 核实）：{@code CoralGeneratorBlockEntity}
 * 字段 {@code energyStored:int}、{@code tank:SmartFluidTankBehaviour}；{@code addBehaviours}
 * 内 {@code SmartFluidTankBehaviour.single(this, 8000)}；{@code getCoralCapacityMb()} 兜底
 * 8000；{@code tick()} 先 {@code super.tick()} 再走原版珊瑚燃烧 + 私有
 * {@code pushEnergyToNeighbors()}。</p>
 *
 * <ul>
 *   <li>油箱 8000 → 1000 mB（{@code @ModifyConstant} 覆盖 addBehaviours 与 getCoralCapacityMb
 *       两处 8000），旧存档读档钳定到 1000 并清除非 CDG 燃料（含珊瑚流体）。</li>
 *   <li>tick 在 {@code super.tick()} 之后（原版燃烧块之前）执行新逻辑：每 tick 产 FE、
 *       0.5 mB/t 消耗、有油就烧（满电也烧、溢出丢弃）、更新 {@code active}（燃烧当 tick 或
 *       停烧后 2 tick 内）、仅在 active 跳变时 {@code sendData()}。</li>
 *   <li>原版燃烧分支只认珊瑚燃料表，CDG 燃料在 {@code CoralGeneratorFuelManager} 查不到属性
 *       自然跳过；{@code pushEnergyToNeighbors()} 原样保留。</li>
 *   <li>激活时每 20 tick 冒一次环绕整块的黑烟（沿用 {@link UnvisitedLootParticleRules} 的
 *       精确参数：10 颗 {@code ParticleTypes.SMOKE}、高斯展布 1.25/3.0、速度 0、24 格视距；
 *       Sable 子层级先把方块中心投影到世界坐标再发给附近玩家）。</li>
 *   <li>实现 {@link IHaveGoggleInformation}：状态 / 当前 FE/s / 油量 / 储电。</li>
 *   <li>实现 {@link FuelCellStateAccess} 供 ColdSweat 热源门控使用（非阻塞）。</li>
 * </ul>
 */
@Mixin(CoralGeneratorBlockEntity.class)
public abstract class CoralGeneratorFuelCellMixin implements FuelCellStateAccess, IHaveGoggleInformation {

    @Unique
    private static final String dimblend$TAG_ACTIVE = "DimblendFuelCellActive";
    @Unique
    private static final String dimblend$TAG_FE_PER_SEC = "DimblendFuelCellFePerSec";
    @Unique
    private static final String dimblend$TAG_CREDIT_TICKS = "DimblendFuelCellCreditTicks";
    @Unique
    private static final String dimblend$TAG_CREDIT_FE_PER_TICK = "DimblendFuelCellCreditFePerTick";
    @Unique
    private static final String dimblend$TAG_ENERGY_REMAINDER = "DimblendFuelCellEnergyRemainder";

    @Shadow
    private int energyStored;

    @Shadow
    private SmartFluidTankBehaviour tank;

    @Unique
    private boolean dimblend$fuelCellActive;
    @Unique
    private double dimblend$fuelCellFePerSec;
    @Unique
    private int dimblend$burnCreditTicks;
    @Unique
    private double dimblend$burnCreditFePerTick;
    @Unique
    private double dimblend$energyRemainder;
    @Unique
    private int dimblend$ticksSinceBurn = 100;
    @Unique
    private boolean dimblend$pendingFuelValidation;
    @Unique
    private long dimblend$nextSmokeTick;

    /** 油箱容量 8000 → 1000 mB（addBehaviours 的 single(this, 8000) 与 getCoralCapacityMb 兜底）。 */
    @ModifyConstant(
            method = {"addBehaviours(Ljava/util/List;)V", "getCoralCapacityMb()I"},
            constant = @Constant(intValue = 8000),
            require = 2,
            allow = 2)
    private int dimblend$fuelCellTankCapacity(int original) {
        return FuelCellRules.TANK_CAPACITY_MB;
    }

    /** addBehaviours 结束后给油箱装校验器：只收合法 CDG 燃料（拒绝珊瑚流体）。 */
    @Inject(method = "addBehaviours(Ljava/util/List;)V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$installFuelFilter(CallbackInfo ci) {
        SmartFluidTankBehaviour behaviour = this.tank;
        if (behaviour == null) {
            return;
        }
        CoralGeneratorBlockEntity self = (CoralGeneratorBlockEntity) (Object) this;
        SmartFluidTank handler = behaviour.getPrimaryHandler();
        handler.setCapacity(FuelCellRules.TANK_CAPACITY_MB);
        handler.setValidator(stack -> FuelCellCompat.isValidFuel(self.getLevel(), stack.getFluid()));
    }

    /** 在 super.tick() 之后运行新的燃料电池服务端逻辑（位于原版燃烧块之前）。 */
    @Inject(
            method = "tick()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/simibubi/create/foundation/blockEntity/SmartBlockEntity;tick()V",
                    shift = At.Shift.AFTER),
            require = 1,
            allow = 1)
    private void dimblend$tickFuelCell(CallbackInfo ci) {
        CoralGeneratorBlockEntity self = (CoralGeneratorBlockEntity) (Object) this;
        if (!(self.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        SmartFluidTankBehaviour behaviour = this.tank;
        if (behaviour == null) {
            return;
        }
        SmartFluidTank handler = behaviour.getPrimaryHandler();
        FluidStack fluidStack = handler.getFluid();
        if (this.dimblend$pendingFuelValidation) {
            this.dimblend$pendingFuelValidation = false;
            if (!fluidStack.isEmpty() && !FuelCellCompat.isValidFuel(serverLevel, fluidStack.getFluid())) {
                handler.setFluid(FluidStack.EMPTY);
                self.setChanged();
                fluidStack = FluidStack.EMPTY;
            }
        }
        Fluid fluid = fluidStack.getFluid();
        boolean validFuel = !fluidStack.isEmpty() && FuelCellCompat.isValidFuel(serverLevel, fluid);
        double fePerSec = validFuel ? FuelCellCompat.fePerSec(serverLevel, fluid) : 0.0D;

        // R2-1：先实际扣除 1 mB 燃料，再发放 2 tick 燃烧额度，持久化额度与小数缓冲，杜绝泵入/抽回或重载白嫖。
        if (this.dimblend$burnCreditTicks <= 0
                && FuelCellRules.isBurning(fluidStack.getAmount(), validFuel)
                && Double.isFinite(fePerSec) && fePerSec > 0.0D) {
            FluidStack drained = handler.drain(1, IFluidHandler.FluidAction.EXECUTE);
            if (!drained.isEmpty() && drained.getAmount() >= 1) {
                this.dimblend$burnCreditTicks = FuelCellRules.TICKS_PER_MILLIBUCKET;
                this.dimblend$burnCreditFePerTick = FuelCellRules.fePerTick(fePerSec);
                self.setChanged();
            }
        }

        boolean burning = this.dimblend$burnCreditTicks > 0
                && Double.isFinite(this.dimblend$burnCreditFePerTick)
                && this.dimblend$burnCreditFePerTick > 0.0D;

        if (burning) {
            double activeRate = this.dimblend$burnCreditFePerTick;
            this.dimblend$burnCreditTicks--;
            if (this.dimblend$burnCreditTicks <= 0) {
                this.dimblend$burnCreditTicks = 0;
                this.dimblend$burnCreditFePerTick = 0.0D;
            }
            this.dimblend$fuelCellFePerSec = activeRate * FuelCellRules.TICKS_PER_SECOND;
            EnergyStep step = FuelCellRules.stepEnergy(this.energyStored, this.dimblend$energyRemainder, activeRate);
            this.dimblend$energyRemainder = step.remainder();
            this.energyStored = step.stored();
            self.setChanged();
            this.dimblend$ticksSinceBurn = 0;
        } else {
            this.dimblend$burnCreditTicks = 0;
            this.dimblend$burnCreditFePerTick = 0.0D;
            if (this.dimblend$ticksSinceBurn < 1_000_000) {
                this.dimblend$ticksSinceBurn++;
            }
        }

        boolean shouldBeActive = burning || this.dimblend$ticksSinceBurn <= 2;
        if (shouldBeActive != this.dimblend$fuelCellActive) {
            this.dimblend$fuelCellActive = shouldBeActive;
            if (!shouldBeActive) {
                this.dimblend$fuelCellFePerSec = 0.0D;
            }
            self.sendData();
        }

        if (this.dimblend$fuelCellActive && !burning) {
            // 停烧后的余温窗口保留上次速率显示；冷透后清零
            if (this.dimblend$ticksSinceBurn > 2) {
                this.dimblend$fuelCellFePerSec = 0.0D;
            }
        }

        if (this.dimblend$fuelCellActive) {
            long now = serverLevel.getGameTime();
            if (now >= this.dimblend$nextSmokeTick) {
                // Sable 子层级里方块坐标是 plot 坐标：先投影到世界坐标再发包，避免被 plot 碰撞裁剪。
                Vec3 center = SableWorldPosition.project(serverLevel, self.getBlockPos().getCenter());
                double spread = UnvisitedLootParticleRules.GAUSSIAN_SPREAD;
                boolean sent = false;
                for (ServerPlayer player : serverLevel.players()) {
                    if (!UnvisitedLootParticleRules.isWithin(player.position(), center,
                            UnvisitedLootParticleRules.VIEW_RADIUS)) {
                        continue;
                    }
                    if (serverLevel.sendParticles(player, ParticleTypes.SMOKE, false, center.x, center.y, center.z,
                            UnvisitedLootParticleRules.PARTICLES_PER_PULSE, spread, spread, spread, 0.0D)) {
                        sent = true;
                    }
                }
                if (sent) {
                    this.dimblend$nextSmokeTick = now + UnvisitedLootParticleRules.CONTAINER_COOLDOWN_TICKS;
                }
            }
        }
    }

    /**
     * 读档/同步后：客户端回写 active 与速率；磁盘读档仅做容量裁剪与珊瑚流体清理，
     * 依赖世界动态注册表的 CDG 燃料校验延迟至绑定 ServerLevel 后首 tick 执行
     * （原版 {@code BlockEntity.loadStatic} 在 {@code setLevel} 之前读取 NBT，此时 {@code level == null}）。
     */
    @Inject(method = "read", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$readFuelCell(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket,
            CallbackInfo ci) {
        CoralGeneratorBlockEntity self = (CoralGeneratorBlockEntity) (Object) this;
        SmartFluidTankBehaviour behaviour = this.tank;
        if (behaviour != null) {
            SmartFluidTank handler = behaviour.getPrimaryHandler();
            FluidStack current = handler.getFluid();
            if (!current.isEmpty()) {
                if (FuelCellCompat.isCoralFluid(current.getFluid())) {
                    handler.setFluid(FluidStack.EMPTY);
                    this.dimblend$pendingFuelValidation = false;
                } else {
                    if (current.getAmount() > FuelCellRules.TANK_CAPACITY_MB) {
                        FluidStack clamped = current.copy();
                        clamped.setAmount(FuelCellRules.TANK_CAPACITY_MB);
                        handler.setFluid(clamped);
                        current = clamped;
                    }
                    if (self.getLevel() != null) {
                        if (!FuelCellCompat.isValidFuel(self.getLevel(), current.getFluid())) {
                            handler.setFluid(FluidStack.EMPTY);
                        }
                        this.dimblend$pendingFuelValidation = false;
                    } else if (!clientPacket) {
                        this.dimblend$pendingFuelValidation = true;
                    }
                }
            } else if (!clientPacket) {
                this.dimblend$pendingFuelValidation = false;
            }
            handler.setCapacity(FuelCellRules.TANK_CAPACITY_MB);
        }
        if (clientPacket) {
            this.dimblend$fuelCellActive = tag.getBoolean(dimblend$TAG_ACTIVE);
            this.dimblend$fuelCellFePerSec = tag.getDouble(dimblend$TAG_FE_PER_SEC);
        } else {
            this.dimblend$fuelCellActive = false;
            int savedCredits = tag.contains(dimblend$TAG_CREDIT_TICKS)
                    ? Math.max(0, Math.min(FuelCellRules.TICKS_PER_MILLIBUCKET, tag.getInt(dimblend$TAG_CREDIT_TICKS)))
                    : 0;
            double savedRate = tag.contains(dimblend$TAG_CREDIT_FE_PER_TICK)
                    ? tag.getDouble(dimblend$TAG_CREDIT_FE_PER_TICK) : 0.0D;
            if (savedCredits > 0 && Double.isFinite(savedRate) && savedRate > 0.0D) {
                this.dimblend$burnCreditTicks = savedCredits;
                this.dimblend$burnCreditFePerTick = savedRate;
                this.dimblend$fuelCellFePerSec = savedRate * FuelCellRules.TICKS_PER_SECOND;
            } else {
                this.dimblend$burnCreditTicks = 0;
                this.dimblend$burnCreditFePerTick = 0.0D;
                this.dimblend$fuelCellFePerSec = 0.0D;
            }
            double savedRem = tag.contains(dimblend$TAG_ENERGY_REMAINDER)
                    ? tag.getDouble(dimblend$TAG_ENERGY_REMAINDER) : 0.0D;
            this.dimblend$energyRemainder = Double.isFinite(savedRem) && savedRem > 0.0D ? savedRem : 0.0D;
            this.dimblend$ticksSinceBurn = 100;
        }
    }

    /** 同步包写入客户端显示字段；存盘持久化未结算的燃烧额度与小数余数，防重载丢额度或白嫖。 */
    @Inject(method = "write", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$writeFuelCell(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket,
            CallbackInfo ci) {
        if (clientPacket) {
            tag.putBoolean(dimblend$TAG_ACTIVE, this.dimblend$fuelCellActive);
            tag.putDouble(dimblend$TAG_FE_PER_SEC, this.dimblend$fuelCellFePerSec);
            return;
        }
        if (this.dimblend$burnCreditTicks > 0 && Double.isFinite(this.dimblend$burnCreditFePerTick)
                && this.dimblend$burnCreditFePerTick > 0.0D) {
            tag.putInt(dimblend$TAG_CREDIT_TICKS, this.dimblend$burnCreditTicks);
            tag.putDouble(dimblend$TAG_CREDIT_FE_PER_TICK, this.dimblend$burnCreditFePerTick);
        }
        if (this.dimblend$energyRemainder > 0.0D && Double.isFinite(this.dimblend$energyRemainder)) {
            tag.putDouble(dimblend$TAG_ENERGY_REMAINDER, this.dimblend$energyRemainder);
        }
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        CoralGeneratorBlockEntity self = (CoralGeneratorBlockEntity) (Object) this;
        tooltip.add(Component.translatable("hud.dimblend_experience.fuel_cell.title")
                .withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable(this.dimblend$fuelCellActive
                        ? "hud.dimblend_experience.fuel_cell.status_active"
                        : "hud.dimblend_experience.fuel_cell.status_idle")
                .withStyle(this.dimblend$fuelCellActive ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        tooltip.add(Component.translatable("hud.dimblend_experience.fuel_cell.output",
                        formatNumber(this.dimblend$fuelCellFePerSec))
                .withStyle(ChatFormatting.GRAY));
        int amount = this.dimblend$getFuelAmountMb();
        boolean valid = this.dimblend$hasValidFuel();
        tooltip.add(Component.translatable("hud.dimblend_experience.fuel_cell.fuel", amount,
                        FuelCellRules.TANK_CAPACITY_MB)
                .append(valid || amount == 0 ? Component.empty()
                        : Component.translatable("hud.dimblend_experience.fuel_cell.fuel_invalid"))
                .withStyle(valid || amount == 0 ? ChatFormatting.GRAY : ChatFormatting.RED));
        tooltip.add(Component.translatable("hud.dimblend_experience.fuel_cell.energy",
                        formatNumber(self.getEnergyStoredFe()), formatNumber(self.getEnergyCapacityFe()))
                .withStyle(ChatFormatting.GRAY));
        return true;
    }

    @Unique
    private static String formatNumber(double value) {
        return String.format(java.util.Locale.ROOT, "%,d", Math.round(value));
    }

    @Override
    public boolean dimblend$isFuelCellActive() {
        return this.dimblend$fuelCellActive;
    }

    @Override
    public double dimblend$getActiveFePerSec() {
        return this.dimblend$fuelCellFePerSec;
    }

    @Override
    public int dimblend$getEnergyStoredFe() {
        return this.energyStored;
    }

    @Override
    public int dimblend$getFuelAmountMb() {
        SmartFluidTankBehaviour behaviour = this.tank;
        if (behaviour == null) {
            return 0;
        }
        FluidStack stack = behaviour.getPrimaryHandler().getFluid();
        return stack.isEmpty() ? 0 : stack.getAmount();
    }

    @Override
    public boolean dimblend$hasValidFuel() {
        CoralGeneratorBlockEntity self = (CoralGeneratorBlockEntity) (Object) this;
        SmartFluidTankBehaviour behaviour = this.tank;
        if (behaviour == null) {
            return false;
        }
        FluidStack stack = behaviour.getPrimaryHandler().getFluid();
        return !stack.isEmpty() && FuelCellCompat.isValidFuel(self.getLevel(), stack.getFluid());
    }
}