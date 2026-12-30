package dimblend.experience.compat.create;

import com.simibubi.create.content.kinetics.RotationPropagator;
import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.transmission.GearshiftBlock;

import dimblend.experience.ModSounds;
import dimblend.experience.mixin.compat.create.RotationPropagatorInvoker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.TickPriority;
import net.neoforged.fml.ModList;

/**
 * 离合器 / 反向离合器转速匹配耦合的服务端逻辑与反馈（音效、粒子）。
 *
 * <p>触发时机：红石信号把离合器从「断开」切到「尝试耦合」的瞬间（{@code neighborChanged} HEAD，
 * 此时离合器尚未重新 attach，两侧网络各自独立、转速稳定可读）。匹配则正常合闸并播一次
 * 自动车钩合钩音 + 红石尘粒子；不匹配则置 {@code couplingRejected} 并 sync 到客户端
 * （{@code getRotationSpeedModifier} 恒 0、护目镜红字），同时立刻播一次过载音 + 附魔之击粒子，
 * 之后每 20 tick 重复一次，直到红石信号撤销耦合尝试。</p>
 */
public final class ClutchCouplingLogic {

    public static final int SOUND_INTERVAL_TICKS = 20;
    public static final float REJECT_SOUND_VOLUME = 0.5F;
    public static final int REJECT_PARTICLE_COUNT = 18;
    public static final double REJECT_PARTICLE_SPEED = 0.08D;
    public static final int DUST_PARTICLE_COUNT = 28;
    /** 粒子位置与三维高斯散布参考未开启战利品箱（UnvisitedLootParticleRules.GAUSSIAN_SPREAD = 0.42）。 */
    public static final double PARTICLE_SPREAD = 0.42D;

    private static final ResourceLocation SIMURAIL_COUPLER_CONNECT =
            ResourceLocation.fromNamespaceAndPath("simurail", "block.coupler.connect");

    /** 红石信号变化钩子（只在服务端由 block mixin 调用）。 */
    public static void onNeighborChanged(ServerLevel level, BlockPos pos, BlockState state,
            boolean nowPowered, boolean invertedClutch) {
        boolean wasPowered = state.getValue(GearshiftBlock.POWERED);
        if (wasPowered == nowPowered) {
            return;
        }
        if (!(level.getBlockEntity(pos) instanceof ClutchCouplingAccessor clutch)
                || !(clutch instanceof KineticBlockEntity be)) {
            return;
        }
        if (ClutchCouplingRules.isCouplingAttemptStart(wasPowered, nowPowered, invertedClutch)) {
            boolean exempt = isExemptClutch(level, pos);
            boolean allowed;
            if (exempt) {
                allowed = ClutchCouplingRules.canCouple(0.0F, 0.0F, true);
            } else {
                Direction.Axis axis = state.getValue(BlockStateProperties.AXIS);
                float a = connectedSideSpeed(level, pos,
                        Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE));
                float b = connectedSideSpeed(level, pos,
                        Direction.fromAxisAndDirection(axis, Direction.AxisDirection.NEGATIVE));
                allowed = ClutchCouplingRules.canCouple(a, b, false);
            }
            if (allowed) {
                clearRejected(clutch, be);
                playCoupleSuccess(level, pos);
            } else {
                clutch.dimblend$setCouplingRejected(true);
                clutch.dimblend$setRejectTicks(0);
                be.sendData();
                playRejectEffects(level, pos);
            }
        } else if (ClutchCouplingRules.isCouplingAttemptEnd(wasPowered, nowPowered, invertedClutch)) {
            clearRejected(clutch, be);
        }
    }

    /** BE 每 tick 钩子（仅服务端生效）：拒绝期间累计计时并每 20 tick 播一次过载音+粒子；天域奖励车厢旧档自愈。 */
    public static void serverTick(KineticBlockEntity be) {
        if (!(be instanceof ClutchCouplingAccessor clutch) || !clutch.dimblend$isCouplingRejected()) {
            return;
        }
        if (!(be.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (isExemptClutch(level, be.getBlockPos())) {
            clearRejected(clutch, be);
            BlockPos pos = be.getBlockPos();
            RotationPropagator.handleRemoved(level, pos, be);
            level.scheduleTick(pos, be.getBlockState().getBlock(), 1, TickPriority.EXTREMELY_HIGH);
            return;
        }
        int ticks = clutch.dimblend$getRejectTicks() + 1;
        if (ticks <= 0 || ticks >= 1_000_000) {
            ticks = 1; // 溢出保护；1_000_000 是 20 的倍数，模 20 节拍不漂
        }
        clutch.dimblend$setRejectTicks(ticks);
        if (ticks % SOUND_INTERVAL_TICKS == 0) {
            playRejectEffects(level, be.getBlockPos());
        }
    }

    private static void clearRejected(ClutchCouplingAccessor clutch, KineticBlockEntity be) {
        if (clutch.dimblend$isCouplingRejected() || clutch.dimblend$getRejectTicks() != 0) {
            clutch.dimblend$setCouplingRejected(false);
            clutch.dimblend$setRejectTicks(0);
            be.sendData();
        }
    }

    /**
     * 沿轴向某一侧的「实际端面带符号转速」：邻居区块已加载 + 邻居是沿该方向对接的 IRotate 轴座 +
     * 邻居 BE 是 KineticBlockEntity → 用与 Create {@code RotationPropagator#getRotationSpeedModifier}
     * 完全一致的 {@code getAxisModifier(neighbor, direction.getOpposite())} 修正齿轮箱反向与分轴断联；
     * 否则按未连接 0 计。
     */
    private static float connectedSideSpeed(ServerLevel level, BlockPos pos, Direction direction) {
        BlockPos neighborPos = pos.relative(direction);
        if (level.getChunkSource().getChunkNow(neighborPos.getX() >> 4, neighborPos.getZ() >> 4) == null) {
            return 0.0F;
        }
        BlockState neighborState = level.getBlockState(neighborPos);
        Direction neighborFace = direction.getOpposite();
        if (neighborState.getBlock() instanceof IRotate rotate
                && rotate.hasShaftTowards(level, neighborPos, neighborState, neighborFace)
                && level.getBlockEntity(neighborPos) instanceof KineticBlockEntity neighbor) {
            float axisModifier = RotationPropagatorInvoker.dimblend$getAxisModifier(neighbor, neighborFace);
            return ClutchCouplingRules.effectiveFaceSpeed(neighbor.getTheoreticalSpeed(), axisModifier);
        }
        return 0.0F;
    }

    private static void playCoupleSuccess(ServerLevel level, BlockPos pos) {
        Vec3 at = worldPosition(level, pos);
        level.playSound(null, at.x, at.y, at.z, couplerConnectSound(), SoundSource.BLOCKS, 1.0F, 1.0F);
        level.sendParticles(DustParticleOptions.REDSTONE, at.x, at.y, at.z,
                DUST_PARTICLE_COUNT, PARTICLE_SPREAD, PARTICLE_SPREAD, PARTICLE_SPREAD, 0.0D);
    }

    private static void playRejectEffects(ServerLevel level, BlockPos pos) {
        Vec3 at = worldPosition(level, pos);
        level.playSound(null, at.x, at.y, at.z, ModSounds.ELECTRIC_MOTOR_OVERSTRESS.get(),
                SoundSource.BLOCKS, REJECT_SOUND_VOLUME, 1.0F);
        level.sendParticles(ParticleTypes.ENCHANTED_HIT, at.x, at.y, at.z,
                REJECT_PARTICLE_COUNT, PARTICLE_SPREAD, PARTICLE_SPREAD, PARTICLE_SPREAD, REJECT_PARTICLE_SPEED);
    }

    private static SoundEvent couplerConnectSound() {
        return BuiltInRegistries.SOUND_EVENT.getOptional(SIMURAIL_COUPLER_CONNECT)
                .orElse(SoundEvents.COPPER_TRAPDOOR_CLOSE);
    }

    /** Sable 子层级上的方块先投影到世界坐标，再在该坐标播声/粒子（不在子层级时恒等）。 */
    private static Vec3 worldPosition(ServerLevel level, BlockPos pos) {
        Vec3 center = Vec3.atCenterOf(pos);
        if (!ModList.get().isLoaded("sable")) {
            return center;
        }
        try {
            Vec3 projected = dev.ryanhcode.sable.Sable.HELPER.projectOutOfSubLevel(level, center);
            return projected == null ? center : projected;
        } catch (Throwable missing) {
            return center;
        }
    }

    /** 仅天域动车奖励车厢的离合器豁免转速匹配限制；Sable 缺席时不加载奖励车厢类。 */
    private static boolean isExemptClutch(ServerLevel level, BlockPos pos) {
        if (!ModList.get().isLoaded("sable")) {
            return false;
        }
        return AetherWagonExemption.matches(level, pos);
    }

    private static final class AetherWagonExemption {
        private static boolean matches(ServerLevel level, BlockPos pos) {
            return dimblend.experience.reward.RewardWagonEvents.isAetherMotorWagon(level, pos);
        }

        private AetherWagonExemption() {
        }
    }

    private ClutchCouplingLogic() {
    }
}