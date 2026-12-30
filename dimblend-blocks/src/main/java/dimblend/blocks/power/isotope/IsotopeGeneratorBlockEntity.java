package dimblend.blocks.power.isotope;

import org.jetbrains.annotations.Nullable;

import dimblend.blocks.power.PowerCompat;
import dimblend.blocks.power.PowerLevelAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;

/**
 * 同位素发电机核心方块实体：工作维度判定、储能生产、4 端口向外交付与显示同步。
 *
 * <h2>运行判定</h2>
 * <p>每 {@link IsotopeGeneratorRules#REGION_REFRESH_TICKS} tick（或刚加载/首 tick）按
 * {@link PowerCompat#projectToWorldPos} 投影核心坐标 → 读原始维度 + {@link PowerCompat#laneAt} 分带 →
 * {@link IsotopeGeneratorRules#isWorkingRegion} 判定工作区域。每 tick：
 * {@code wantActive = workingRegion && stillIntact()}（核心 + 4 个端口结构块仍在）。状态变化时才写
 * 核心与 26 个结构块的 {@code ACTIVE} 属性（{@code UPDATE_CLIENTS}，见 {@link IsotopeGeneratorStructure#setActive}）。</p>
 *
 * <h2>能量</h2>
 * <p>运行时每 tick +100 FE（{@link IsotopeGeneratorRules#RATED_FE_PER_TICK}）灌入内部
 * {@link IsotopeGeneratorRules#CAPACITY} FE 缓冲；每 tick 遍历 4 个端口（北/南/西/东下层正中结构块，
 * 校验该格确为对应 part 的结构块），向端口外邻（{@code targetPos}，能力上下文为外法向的相反方向）
 * 推送最多 {@link IsotopeGeneratorRules#PUSH_PER_PORT_PER_TICK} FE/t。外部抽取走 {@link #energyStorage()}。</p>
 *
 * <h2>显示同步</h2>
 * <p>每 {@link IsotopeGeneratorRules#DISPLAY_SYNC_TICKS} tick 比较储能显示值，变化时
 * {@code sendBlockUpdated(state, state, Block.UPDATE_CLIENTS)}（1 包/s）。客户端护目镜读显示字段。
 * 本类不直接引用 Create 类型，护目镜接口由 Create 在场时的子类实现。</p>
 */
public class IsotopeGeneratorBlockEntity extends BlockEntity {
    static final String TAG_ENERGY = "Energy";
    static final String TAG_DISPLAY_ENERGY = "DisplayEnergy";
    static final String TAG_WORKING = "Working";
    static final String TAG_ACTIVE = "Active";

    /** 权威储能（服务端）。 */
    private int energy;
    /** 同步给客户端的显示储能快照。 */
    private int displayEnergy;
    /** 区域判定刷新倒计时。 */
    private int regionCooldown;
    /** 显示同步倒计时。 */
    private int displayCooldown;
    /** 当前是否处于工作区域（服务端缓存）。 */
    private boolean workingRegion;
    /** 上次同步到方块状态的运行标记。 */
    private boolean activeFlag;
    /** 跨区块角点结构在某邻区未就绪时延迟补齐 27 格 ACTIVE 状态。 */
    private boolean activeStateSyncPending;

    private final IsotopeGeneratorEnergyStorage energyStorage = new IsotopeGeneratorEnergyStorage(this);

    public IsotopeGeneratorBlockEntity(BlockPos pos, BlockState state) {
        super(IsotopeGenerators.BLOCK_ENTITY.get(), pos, state);
    }

    /** 统一储能门面（核心与 4 个结构端口对外都用它）。 */
    public IEnergyStorage energyStorage() {
        return energyStorage;
    }

    public int getEnergyStored() {
        return energy;
    }

    public int getDisplayEnergy() {
        return displayEnergy;
    }

    public boolean isWorkingRegionNow() {
        return workingRegion;
    }

    /** 当前方块状态上的 ACTIVE 属性（测试/护目镜用）。 */
    public boolean isActiveState() {
        BlockState state = getBlockState();
        return state.hasProperty(IsotopeGeneratorBlock.ACTIVE) && state.getValue(IsotopeGeneratorBlock.ACTIVE);
    }

    // ------------------------------------------------------------------ 持久化 / 同步

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt(TAG_ENERGY, IsotopeGeneratorRules.clampStored(energy));
        tag.putInt(TAG_DISPLAY_ENERGY, IsotopeGeneratorRules.clampStored(displayEnergy));
        tag.putBoolean(TAG_WORKING, workingRegion);
        tag.putBoolean(TAG_ACTIVE, activeFlag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        energy = IsotopeGeneratorRules.clampStored(tag.getInt(TAG_ENERGY));
        displayEnergy = IsotopeGeneratorRules.clampStored(tag.getInt(TAG_DISPLAY_ENERGY));
        workingRegion = tag.getBoolean(TAG_WORKING);
        activeFlag = tag.getBoolean(TAG_ACTIVE);
        // 首 tick 立即重算区域与状态，并在全部 27 格区块就绪后对账 ACTIVE 属性。
        regionCooldown = 0;
        displayCooldown = 0;
        activeStateSyncPending = true;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    @Nullable
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    // ------------------------------------------------------------------ 服务端 tick

    /** 服务端每 tick 调用：判定工作区域 → 切 ACTIVE → 发电 → 向 4 端口推送 → 同步显示。 */
    public void serverTick(ServerLevel level, BlockPos pos, BlockState state) {
        boolean refreshedThisTick = false;
        if (regionCooldown-- <= 0) {
            regionCooldown = IsotopeGeneratorRules.REGION_REFRESH_TICKS - 1;
            workingRegion = computeWorkingRegion(level, pos);
            refreshedThisTick = true;
        }

        boolean intact = isStructureIntact(level, pos);
        boolean wantActive = workingRegion && intact;
        if (wantActive != activeFlag || state.getValue(IsotopeGeneratorBlock.ACTIVE) != wantActive) {
            activeFlag = wantActive;
            state = state.setValue(IsotopeGeneratorBlock.ACTIVE, wantActive);
            activeStateSyncPending = !IsotopeGeneratorStructure.setActive(level, pos, wantActive);
            setChanged();
        } else if (activeStateSyncPending && (intact || refreshedThisTick)) {
            activeStateSyncPending = !IsotopeGeneratorStructure.setActive(level, pos, activeFlag);
        }

        if (wantActive) {
            int nextEnergy = IsotopeGeneratorRules.nextStored(energy, true, true);
            if (nextEnergy != energy) {
                energy = nextEnergy;
                setChanged();
            }
        }

        if (energy > 0) {
            pushToPorts(level, pos);
        }

        if (displayCooldown-- <= 0) {
            displayCooldown = IsotopeGeneratorRules.DISPLAY_SYNC_TICKS - 1;
            if (energy != displayEnergy) {
                displayEnergy = energy;
                level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
            }
        }
    }

    private static boolean computeWorkingRegion(ServerLevel level, BlockPos corePos) {
        BlockPos worldPos = PowerCompat.projectToWorldPos(level, corePos);
        String dimensionId = level.dimension().location().toString();
        String lane = PowerCompat.laneAt(level, worldPos.getX());
        return IsotopeGeneratorRules.isWorkingRegion(dimensionId, lane);
    }

    /**
     * 结构是否完整：全部 27 格（核心 + 26 格对应 part 编号的结构块）均已加载且匹配，
     * 任一格未加载或缺失均返回 {@code false}（绝不触发同步区块加载）。
     */
    public boolean isStructureIntact(ServerLevel level, BlockPos corePos) {
        for (int part = 0; part < IsotopeGeneratorLayout.PART_COUNT; part++) {
            BlockPos cell = IsotopeGeneratorLayout.cellPos(corePos, part);
            BlockState state = PowerLevelAccess.stateNow(level, cell);
            if (state == null) {
                return false;
            }
            if (part == IsotopeGeneratorLayout.CENTER_PART) {
                if (!(state.getBlock() instanceof IsotopeGeneratorBlock)) {
                    return false;
                }
            } else if (!IsotopeGeneratorStructuralBlock.matchesPart(state, part)) {
                return false;
            }
        }
        return true;
    }

    /** 向 4 个端口的外邻推送：先确认目标区块已就绪，再模拟可接收量、扣减并实际灌入，少收的退回内部储能。 */
    private void pushToPorts(ServerLevel level, BlockPos corePos) {
        for (IsotopeGeneratorLayout.Port port : IsotopeGeneratorLayout.PORTS) {
            if (energy <= 0) {
                return;
            }
            BlockPos portPos = port.cellPos(corePos);
            BlockState portState = PowerLevelAccess.stateNow(level, portPos);
            if (portState == null || !IsotopeGeneratorStructuralBlock.matchesPart(portState, port.part())) {
                continue;
            }
            Direction outDir = port.outward();
            BlockPos targetPos = portPos.relative(outDir);
            if (PowerLevelAccess.stateNow(level, targetPos) == null) {
                continue;
            }
            // 相邻方块的能力查询上下文：目标方块朝向本端口的一面（外法向的反方向）。
            IEnergyStorage target = level.getCapability(Capabilities.EnergyStorage.BLOCK, targetPos, outDir.getOpposite());
            if (target == null) {
                continue;
            }
            int offer = Math.min(IsotopeGeneratorRules.PUSH_PER_PORT_PER_TICK, energy);
            if (offer <= 0) {
                continue;
            }
            int acceptedSim = target.receiveEnergy(offer, true);
            if (acceptedSim <= 0) {
                continue;
            }
            int taken = Math.min(energy, acceptedSim);
            if (taken <= 0) {
                continue;
            }
            energy -= taken;
            int accepted = target.receiveEnergy(taken, false);
            if (accepted < taken) {
                energy = IsotopeGeneratorRules.clampStored(energy + (taken - accepted));
            }
            setChanged();
        }
    }

    // ------------------------------------------------------------------ 能量读写（服务端权威）

    /** 能力侧抽取：{@code maxExtract} 受 {@link IsotopeGeneratorRules#MAX_EXTRACT_PER_CALL} 限制。 */
    int extractEnergy(ServerLevel level, int maxExtract, boolean simulate) {
        int amount = IsotopeGeneratorRules.extractable(energy, maxExtract);
        if (amount <= 0) {
            return 0;
        }
        if (!simulate) {
            energy -= amount;
            setChanged();
        }
        return amount;
    }

    /** 当前对外显示输出速率（FE/s）：运行中按额定 2000 FE/s 显示（即使满速外推致缓存为 0），休眠为 0。 */
    public double currentOutputPerSecond() {
        return isActiveState() ? (double) IsotopeGeneratorRules.RATED_FE_PER_SECOND : 0.0D;
    }

    // ------------------------------------------------------------------ 燃料棒动画辅助（客户端/渲染共用）

    /** 当前世界游戏时间（客户端渲染用 {@code level.getGameTime()}，服务端兜底 0）。 */
    public long worldGameTime() {
        Level level = getLevel();
        return level == null ? 0L : level.getGameTime();
    }

    /** 第 {@code rodIndex} 根燃料棒的下潜偏移：直接转到纯函数 {@link IsotopeGeneratorRules#rodDip}。 */
    public float rodDip(int rodIndex, float partialTick) {
        return IsotopeGeneratorRules.rodDip(rodIndex, worldGameTime(), partialTick, isActiveState());
    }
}