package dimblend.experience.compat.create;

import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;

import dimblend.experience.Config;
import dimblend.experience.DimBlend;
import dimblend.experience.compat.sable.SableWorldPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;

/**
 * N6 分液池下界蒸发（全局功能，不限维度；与水/下界群系有关，与催熟/保湿/回注互不依赖）。
 *
 * <p>规则（需求口径）：分液池位于<b>下界群系</b>时，池内存水以
 * `itemDrainNetherEvaporationRateMbPerSecond`（默认 1 mB/s，范围 0–1500，0=不蒸发）
 * 的速度持续蒸发，直到完全排空；<b>只蒸发水</b>（{@code stored.is(Fluids.WATER)}，
 * 与保湿/催熟同一判据），岩浆等其它流体原样保留。管道回注与蒸发可同时进行——
 * 蒸发只是每拍从当拍实存水里扣，回注把水补回来即继续扣，互不阻断。</p>
 *
 * <p>节拍：调用方（{@code ItemDrainNetherEvaporationMixin} 挂
 * `ItemDrainBlockEntity.tick()V` HEAD）保证服务端、开关已开。
 * 遮挡期间清除余数，每 10 tick 结算蒸发。
 * 10 tick = 0.5 秒，故默认 1 mB/s 每两拍扣 1 mB（余数累加）。配置值不是 2 的倍数时用
 * 余数累加器保证长期平均仍为配置速率（例：3 mB/s 单拍 1.5 mB → 1、2 交替），
 * 而不是每拍向下取整永远为 0。单拍扣量上限 = 当拍实存水量，排空即止。</p>
 *
 * <p>扣水口径与 N2 催熟一致：DOWN 面公开 capability、SIMULATE 先验再 EXECUTE、
 * 探头派生自实存 stack（保数据组件，见 2026-10-23 "cannot drain" 事故），
 * 扣完 {@code setChanged()} + {@code sendData()}（capability 排液不走 behaviour 的
 * updateFluids）。SIMULATE 不足时本拍不扣，已累计的整数部分不补扣（避免停机后集中补扣）。</p>
 *
 * <p>群系口径：`level.getBiome(pos)` 同时认原版 {@link BiomeTags#IS_NETHER} 与
 * NeoForge 约定标签 {@link Tags.Biomes#IS_NETHER}。Sable 结构上的分液池坐标是 plot
 * 坐标，plot 区块群系是结构创建时烤入的——Sable 本体 `biome_projection` 会让
 * `level.getBiome(plotPos)` 返回结构当前世界位置的群系（见 spec §已知限制）；
 * 这里再显式投影一次世界坐标（世界坐标幂等、未装 Sable 原样返回），
 * 与集水器 `GutterOutletBiomeProjectionMixin` 同口径，不依赖 Sable 构建版本。
 * 因此列车开进旋转维度的下界带、池子随车移动时，按当前世界位置判定并蒸发。</p>
 */
public final class ItemDrainNetherEvaporation {

    /** 调用方节拍：每 10 tick 一次（与保湿/催熟一致）。 */
    public static final int TICKS_PER_BEAT = 10;
    /** 原版服务端每秒 tick 数。 */
    private static final int TICKS_PER_SECOND = 20;

    /** Mixin 侧持有的单池状态（内存态；区块卸载/拆除即丢，重新加载后从 0 余数开始）。 */
    public static final class State {
        /** 不足 1 mB 的余数（0..19 个 1/20 mB），跨拍累加保证长期平均速率精确。 */
        public int remainder;
    }

    /** Mixin 实现：提供 {@link State} 持有。 */
    public interface HasState {
        State dimblend$netherEvaporationState();
    }

    /** 单拍结算结果：本拍应扣的整数 mB 与留给下一拍的余数。 */
    public record Charge(int amountMb, int remainder) {
    }

    /**
     * 纯函数：把「上一拍余数 + 本拍应蒸发的 1/20 mB 数」结算成整数 mB 与余数。
     * 20 为每秒 tick 数；{@code ticksPerBeat} 为调用方节拍（10）。
     * 速率/节拍非法时返回 0（不蒸发）。
     */
    public static Charge charge(int remainder, int mbPerSecond, int ticksPerBeat) {
        if (mbPerSecond <= 0 || ticksPerBeat <= 0) {
            return new Charge(0, 0);
        }
        long numerator = (long) Math.max(0, remainder) + (long) mbPerSecond * ticksPerBeat;
        return new Charge((int) (numerator / TICKS_PER_SECOND), (int) (numerator % TICKS_PER_SECOND));
    }

    /**
     * 蒸发推进（调用方保证：服务端、开关已开）。遮挡时清零余数，且不结算蒸发。
     * 非下界群系/非水/空池直接跳过；速率 0 也不扣。每次只扣当拍实存水量以内的部分。
     */
    public static void tick(ServerLevel level, ItemDrainBlockEntity be, State state) {
        boolean beat = level.getGameTime() % TICKS_PER_BEAT == 0;
        if (!beat && state.remainder == 0) {
            return;
        }
        BlockPos pos = be.getBlockPos();
        if (ItemDrainOcclusion.isOccluded(level, pos)) {
            reset(state);
            return;
        }
        if (!beat) {
            return;
        }
        int mbPerSecond = Config.ITEM_DRAIN_NETHER_EVAPORATION_RATE_MB_PER_SECOND.get();
        if (mbPerSecond <= 0 || !isNetherBiome(level, pos)) {
            // 离开下界带即停：余数清零，重新进入时不补扣。
            reset(state);
            return;
        }
        Charge charge = charge(state.remainder, mbPerSecond, TICKS_PER_BEAT);
        state.remainder = charge.remainder();
        if (charge.amountMb() <= 0) {
            return;
        }
        IFluidHandler handler = level.getCapability(Capabilities.FluidHandler.BLOCK, be.getBlockPos(), Direction.DOWN);
        if (handler == null || handler.getTanks() < 1) {
            DimBlend.LOGGER.debug("drain evaporation skipped at {}: no DOWN fluid capability", be.getBlockPos());
            return;
        }
        FluidStack stored = handler.getFluidInTank(0);
        if (stored.isEmpty() || !stored.is(Fluids.WATER)) {
            state.remainder = 0;
            return;
        }
        // 单拍不超过实存水量：排空即止，绝不请求超过存量的排液
        int amount = Math.min(charge.amountMb(), stored.getAmount());
        // 探头派生自实存 stack（保数据组件）：FluidTank.drain 按类型+组件匹配，
        // 裸水探头对带组件的水（YAT 纯度等）会失配（2026-10-23 事故根因）
        FluidStack probe = stored.copyWithAmount(amount);
        if (handler.drain(probe.copy(), FluidAction.SIMULATE).getAmount() < amount) {
            DimBlend.LOGGER.debug("drain evaporation skipped at {}: cannot drain {} mb of {} (components={})",
                    be.getBlockPos(), amount, stored.getFluid(), stored.getComponentsPatch());
            return;
        }
        handler.drain(probe, FluidAction.EXECUTE);
        if (amount < charge.amountMb()) {
            // 存量不足整拍量：池子已排空，余数（含本拍未扣的整数部分）清零，
            // 避免回注后按"欠账"集中多扣
            state.remainder = 0;
        }
        // capability 排液不走 behaviour 的 updateFluids（ItemDrain 的 fluidUpdateCallback
        // 是 no-op），手动标脏 + 同步，保证存档与护目镜显示正确（与 N2 同口径）
        be.setChanged();
        be.sendData();
    }

    /**
     * 群系判定：投影到世界坐标后认下界标签。Sable 结构方块的 plot 坐标经
     * {@link SableWorldPosition#projectBlock} 换算；普通方块原样返回（幂等）。
     */
    public static boolean isNetherBiome(ServerLevel level, BlockPos pos) {
        return isNetherBiome((Level) level, pos);
    }

    /**
     * 群系判定（{@code Level} 版）：{@code getBiome} 是 {@code LevelReader} 的默认方法，
     * 客户端 level 同样可算。供双端都要判群系的调用方使用（「下界太热」②③④ 的
     * 客户端侧取消），避免再写第二套群系判据。
     */
    public static boolean isNetherBiome(Level level, BlockPos pos) {
        BlockPos worldPos = SableWorldPosition.projectBlock(level, pos);
        Holder<Biome> biome = level.getBiome(worldPos);
        return biome.is(BiomeTags.IS_NETHER) || biome.is(Tags.Biomes.IS_NETHER);
    }

    /** 复位（开关关闭/BE 销毁时调用，多次调用安全）。 */
    public static void reset(State state) {
        state.remainder = 0;
    }

    /** 每 tick 冒出云粒子的概率（稀疏，避免形成"烟囱"）。 */
    public static final float CLIENT_PARTICLE_CHANCE = 0.08F;
    /** 云粒子竖直初速。 */
    private static final double CLIENT_PARTICLE_VY = 0.03;

    /**
     * 客户端蒸发表现：下界群系 + 池内有水 + 未遮挡 + 开关开 + 速率 &gt; 0 时，每 tick 以
     * {@link #CLIENT_PARTICLE_CHANCE} 的概率在池面（y + 0.85）吐一朵上飘 {@code CLOUD}。
     *
     * <p>坐标先经 {@link SableWorldPosition#project} 投影到世界坐标再出粒子：Sable 结构上的
     * 池子坐标是 plot 坐标（千万级），直接喂给 {@code addParticle} 的 float 会在 ULP 上
     * 丢精度、粒子飘到几格外。世界坐标幂等（非 Sable 原样返回）。</p>
     *
     * <p>调用方：{@code ItemDrainNetherEvaporationMixin} 在客户端每 tick 调一次；
     * 内部读的是客户端 ConfigSync 副本，未加载（{@code Config.isLoaded()} false）直接跳过。</p>
     */
    public static void clientParticleTick(Level level, BlockPos pos, int waterMb) {
        if (level == null || waterMb <= 0 || !level.isClientSide) {
            return;
        }
        if (!Config.isLoaded() || !Config.ITEM_DRAIN_NETHER_EVAPORATION.get()) {
            return;
        }
        if (Config.ITEM_DRAIN_NETHER_EVAPORATION_RATE_MB_PER_SECOND.get() <= 0) {
            return;
        }
        if (!ItemDrainOcclusion.allowsEvaporation(isNetherBiome(level, pos),
                ItemDrainOcclusion.isOccluded(level, pos))) {
            return;
        }
        RandomSource random = level.getRandom();
        if (random.nextFloat() >= CLIENT_PARTICLE_CHANCE) {
            return;
        }
        Vec3 origin = SableWorldPosition.project(level, Vec3.atCenterOf(pos));
        level.addParticle(ParticleTypes.CLOUD,
                origin.x + (random.nextDouble() - 0.5) * 0.4,
                origin.y + 0.35,
                origin.z + (random.nextDouble() - 0.5) * 0.4,
                0.0, CLIENT_PARTICLE_VY, 0.0);
    }

    private ItemDrainNetherEvaporation() {
    }
}
