package dimblend.blocks.power.solar;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nullable;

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
 * 光伏发电板方块实体：发电、联排共享储能池、向下推送与护目镜显示快照同步。
 *
 * <h2>能量模型（按块存、按时序汇总）</h2>
 * <ul>
 *   <li>每块 BE 存自己的 {@code energy ∈ [0, 100]} 与小数发电缓冲 {@code buffer}；</li>
 *   <li>同 Y 四邻连通的同类面板构成「联排」——每 {@link #RATE_REFRESH_TICKS} tick（或邻格变化时）
 *       用纯 BFS 刷新一次成员表；</li>
 *   <li>本块产出先填自己（满 100 后溢出按确定顺序——自己优先，其余按 {@code BlockPos.asLong()}
 *       升序——填同组其他面板），全组满则丢弃；</li>
 *   <li>对外从任意面板底面抽取时从同一时序（自己优先，其余按 asLong 升序）扣减，
 *       因此任意一块都能取到整组储能，拆掉/切开面板也不会丢或复制 FE；</li>
 *   <li>每 tick 尝试向正下方（{@code pos.below()}，上下文 {@code Direction.UP}）推送最多
 *       {@link SolarPanelRules#PUSH_PER_TICK} FE/t。</li>
 * </ul>
 *
 * <h2>显示同步（护目镜）</h2>
 * <p>每 {@link #DISPLAY_SYNC_TICKS} tick 在刷新点计算一次显示快照（本块 FE/s、联排 FE/s、块数、
 * 联排储能/容量），仅当快照与上次发出的值不同才 {@code sendBlockUpdated}（每秒最多 1 包/块）；
 * 显示字段随 {@code getUpdateTag} 一起下发给客户端。本类不引用 Create 类型，护目镜接口由
 * Create 在场时的子类 {@code SolarPanelGoggleBlockEntity} 实现。</p>
 */
public class SolarPanelBlockEntity extends BlockEntity {
    /** 环境倍率 / 联排快照的刷新间隔（tick）。 */
    public static final int RATE_REFRESH_TICKS = 20;
    /** 护目镜显示快照的同步间隔（tick）：每秒最多 1 包。 */
    public static final int DISPLAY_SYNC_TICKS = 20;

    static final String TAG_ENERGY = "Energy";
    static final String TAG_BUFFER = "Buffer";
    static final String TAG_SELF_RATE = "SelfRate";
    static final String TAG_GROUP_RATE = "GroupRate";
    static final String TAG_GROUP_COUNT = "GroupCount";
    static final String TAG_GROUP_STORED = "GroupStored";
    static final String TAG_GROUP_MAX = "GroupMax";

    /** 本块储能（0..100 FE），持久化并同步。 */
    private int energy;
    /** 小数发电缓冲，持久化（避免重载丢小数）。 */
    private double buffer;

    /** 护目镜显示快照（同步给客户端；仅在刷新点变化时发包）。 */
    private float displaySelfRate;
    private float displayGroupRate;
    private int displayGroupCount = 1;
    private int displayGroupStored;
    private int displayGroupMax = SolarPanelRules.CAPACITY_PER_PANEL;

    /** 本块当前环境倍率（服务端每 RATE_REFRESH_TICKS 重算一次）。 */
    private double currentFactor;
    /** 服务端刷新倒计时。 */
    private int rateCooldown;
    /** 服务端联排快照（用于向下推送的可用量提示，避免每 tick 扫全组）。 */
    private int groupStoredSnapshot;
    /** 带加载守卫的联排成员缓存（含自身），邻格变化或刷新点置空。 */
    @Nullable
    private List<BlockPos> groupCache;

    private final SolarPanelEnergyStorage energyStorage = new SolarPanelEnergyStorage(this);

    public SolarPanelBlockEntity(BlockPos pos, BlockState state) {
        super(SolarPanels.SOLAR_PANEL_BE.get(), pos, state);
    }

    /** 对外储能门面（仅在底面 Direction.DOWN 由能力注册回调返回）。 */
    public IEnergyStorage energyStorage() {
        return energyStorage;
    }

    public int getEnergyStored() {
        return energy;
    }

    public int getCapacity() {
        return SolarPanelRules.CAPACITY_PER_PANEL;
    }

    public float getDisplaySelfRate() {
        return displaySelfRate;
    }

    public float getDisplayGroupRate() {
        return displayGroupRate;
    }

    public int getDisplayGroupCount() {
        return displayGroupCount;
    }

    public int getDisplayGroupStored() {
        return displayGroupStored;
    }

    public int getDisplayGroupMax() {
        return displayGroupMax;
    }

    public double getCurrentFactor() {
        return currentFactor;
    }

    /** 邻格变化时由方块调用：下一次访问联排成员时重新 BFS。 */
    public void invalidateGroup() {
        groupCache = null;
    }

    // ------------------------------------------------------------------ 持久化 / 同步

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt(TAG_ENERGY, energy);
        tag.putDouble(TAG_BUFFER, buffer);
        tag.putFloat(TAG_SELF_RATE, displaySelfRate);
        tag.putFloat(TAG_GROUP_RATE, displayGroupRate);
        tag.putInt(TAG_GROUP_COUNT, displayGroupCount);
        tag.putInt(TAG_GROUP_STORED, displayGroupStored);
        tag.putInt(TAG_GROUP_MAX, displayGroupMax);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        energy = clampEnergy(tag.getInt(TAG_ENERGY));
        buffer = tag.contains(TAG_BUFFER) ? Math.max(0.0D, tag.getDouble(TAG_BUFFER)) : 0.0D;
        displaySelfRate = tag.getFloat(TAG_SELF_RATE);
        displayGroupRate = tag.getFloat(TAG_GROUP_RATE);
        displayGroupCount = Math.max(1, tag.getInt(TAG_GROUP_COUNT));
        displayGroupStored = Math.max(0, tag.getInt(TAG_GROUP_STORED));
        displayGroupMax = Math.max(displayGroupCount * SolarPanelRules.CAPACITY_PER_PANEL,
                tag.getInt(TAG_GROUP_MAX));
        // 服务端首 tick 立即重算环境倍率与联排快照。
        rateCooldown = 0;
        groupCache = null;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        // 同步包带上能量、小数缓冲与护目镜显示快照（saveAdditional 已包含全部字段）。
        return saveWithoutMetadata(registries);
    }

    @Override
    @Nullable
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    // ------------------------------------------------------------------ 服务端 tick

    /** 服务端每 tick 调用：刷新环境倍率/联排快照、按缓冲发电、向下推送、必要时同步显示。 */
    public void serverTick(ServerLevel level, BlockPos pos, BlockState state) {
        if (rateCooldown-- <= 0) {
            rateCooldown = RATE_REFRESH_TICKS - 1;
            refreshSnapshot(level, pos, state);
        }

        if (currentFactor > 0.0D) {
            SolarPanelRules.BufferTick tick = SolarPanelRules.advance(buffer, currentFactor);
            buffer = tick.buffer();
            if (tick.generatedFe() > 0) {
                depositToGroup(level, tick.generatedFe());
            }
        }

        int availableHint = Math.max(energy, groupStoredSnapshot);
        if (availableHint > 0 && level.getCapability(Capabilities.EnergyStorage.BLOCK, pos.below(), Direction.UP) != null) {
            pushDown(level, pos, availableHint);
        }
    }

    private void refreshSnapshot(ServerLevel level, BlockPos pos, BlockState state) {
        currentFactor = SolarPanelEnvironment.factor(level, pos);
        groupCache = null;
        List<BlockPos> group = group(level);
        int stored = 0;
        int count = 0;
        double groupRate = 0.0D;
        for (BlockPos memberPos : group) {
            SolarPanelBlockEntity member = panelAt(level, memberPos);
            if (member == null) {
                continue;
            }
            stored += member.energy;
            count++;
            double factor = member == this ? currentFactor : member.currentFactor;
            groupRate += SolarPanelRules.perSecondRate(factor);
        }
        groupStoredSnapshot = stored;

        float newSelfRate = (float) SolarPanelRules.perSecondRate(currentFactor);
        float newGroupRate = (float) groupRate;
        int newCount = Math.max(1, count);
        int newStored = stored;
        int newMax = newCount * SolarPanelRules.CAPACITY_PER_PANEL;
        boolean changed = Float.compare(newSelfRate, displaySelfRate) != 0
                || Float.compare(newGroupRate, displayGroupRate) != 0
                || newCount != displayGroupCount
                || newStored != displayGroupStored
                || newMax != displayGroupMax;
        if (changed) {
            displaySelfRate = newSelfRate;
            displayGroupRate = newGroupRate;
            displayGroupCount = newCount;
            displayGroupStored = newStored;
            displayGroupMax = newMax;
            level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
        }
    }

    // ------------------------------------------------------------------ 联排成员

    /** 同 Y 四邻连通的联排成员（含自身）；区块未加载的成员不在表内。 */
    public List<BlockPos> group(ServerLevel level) {
        if (groupCache == null) {
            List<BlockPos> found = SolarPanelRules.collectConnected(worldPosition, SolarPanelRules.MAX_GROUP_PANELS,
                    candidate -> {
                        BlockState state = PowerLevelAccess.stateNow(level, candidate);
                        return state != null && state.getBlock() instanceof SolarPanelBlock;
                    });
            groupCache = found.isEmpty() ? List.of(worldPosition) : found;
        }
        return groupCache;
    }

    @Nullable
    private SolarPanelBlockEntity panelAt(ServerLevel level, BlockPos pos) {
        if (pos.equals(worldPosition)) {
            return this;
        }
        BlockState state = PowerLevelAccess.stateNow(level, pos);
        if (state == null || !(state.getBlock() instanceof SolarPanelBlock)) {
            return null;
        }
        return PowerLevelAccess.blockEntityNow(level, pos) instanceof SolarPanelBlockEntity panel ? panel : null;
    }

    /** 其余成员按 {@code BlockPos.asLong()} 升序的确定顺序表（自身在首位）。 */
    private List<BlockPos> depositOrder(ServerLevel level) {
        List<BlockPos> group = group(level);
        List<BlockPos> order = new ArrayList<>(group.size() + 1);
        order.add(worldPosition);
        List<BlockPos> others = new ArrayList<>(group.size());
        for (BlockPos memberPos : group) {
            if (!memberPos.equals(worldPosition)) {
                others.add(memberPos);
            }
        }
        others.sort(Comparator.comparingLong(BlockPos::asLong));
        order.addAll(others);
        return order;
    }

    // ------------------------------------------------------------------ 储能池读写

    /** 收入 {@code amount} FE：先填自己，再按确定顺序填同组其他面板；全组满则丢弃。 */
    private void depositToGroup(ServerLevel level, int amount) {
        if (amount <= 0) {
            return;
        }
        int remaining = amount;
        int storedDelta = 0;
        for (BlockPos memberPos : depositOrder(level)) {
            if (remaining <= 0) {
                break;
            }
            SolarPanelBlockEntity member = panelAt(level, memberPos);
            if (member == null) {
                continue;
            }
            int room = SolarPanelRules.CAPACITY_PER_PANEL - member.energy;
            if (room <= 0) {
                continue;
            }
            int put = Math.min(room, remaining);
            member.energy += put;
            member.setChanged();
            remaining -= put;
            storedDelta += put;
        }
        groupStoredSnapshot += storedDelta;
    }

    /** 能力侧抽取入口：从整片联排（自身优先，其余按 asLong 升序）最多扣 {@code maxExtract} FE。 */
    int extractFromGroupCapability(ServerLevel level, int maxExtract, boolean simulate) {
        if (maxExtract <= 0) {
            return 0;
        }
        int remaining = maxExtract;
        int extracted = 0;
        for (BlockPos memberPos : depositOrder(level)) {
            if (remaining <= 0) {
                break;
            }
            SolarPanelBlockEntity member = panelAt(level, memberPos);
            if (member == null || member.energy <= 0) {
                continue;
            }
            int take = Math.min(member.energy, remaining);
            if (!simulate) {
                member.energy -= take;
                member.setChanged();
            }
            remaining -= take;
            extracted += take;
        }
        if (!simulate && extracted > 0) {
            groupStoredSnapshot = Math.max(0, groupStoredSnapshot - extracted);
        }
        return extracted;
    }

    /** 整片联排当前存量（实时汇总）；用于能力查询。 */
    public int getGroupStored(ServerLevel level) {
        int stored = energy;
        for (BlockPos memberPos : group(level)) {
            if (memberPos.equals(worldPosition)) {
                continue;
            }
            SolarPanelBlockEntity member = panelAt(level, memberPos);
            if (member != null) {
                stored += member.energy;
            }
        }
        return stored;
    }

    /** 整片联排总容量（块数 × 100 FE）；用于能力查询。 */
    public int getGroupMaxStored(ServerLevel level) {
        return group(level).size() * SolarPanelRules.CAPACITY_PER_PANEL;
    }

    /** 向正下方推送：先模拟目标可接收量，再从联排池扣减并实际灌入；目标少收的部分退回池中。 */
    private void pushDown(ServerLevel level, BlockPos pos, int availableHint) {
        IEnergyStorage target = level.getCapability(Capabilities.EnergyStorage.BLOCK, pos.below(), Direction.UP);
        if (target == null) {
            return;
        }
        int offer = Math.min(SolarPanelRules.PUSH_PER_TICK, availableHint);
        if (offer <= 0) {
            return;
        }
        int acceptedSim = target.receiveEnergy(offer, true);
        if (acceptedSim <= 0) {
            return;
        }
        int taken = extractFromGroupCapability(level, acceptedSim, false);
        if (taken <= 0) {
            return;
        }
        int accepted = target.receiveEnergy(taken, false);
        if (accepted < taken) {
            depositToGroup(level, taken - accepted);
        }
    }

    private static int clampEnergy(int value) {
        return Math.max(0, Math.min(SolarPanelRules.CAPACITY_PER_PANEL, value));
    }
}