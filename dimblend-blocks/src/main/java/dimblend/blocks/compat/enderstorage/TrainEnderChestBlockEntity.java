package dimblend.blocks.compat.enderstorage;

import org.jetbrains.annotations.Nullable;

import codechicken.enderstorage.api.Frequency;
import codechicken.enderstorage.config.EnderStorageConfig;
import codechicken.enderstorage.manager.EnderStorageManager;
import codechicken.enderstorage.storage.EnderItemStorage;
import codechicken.enderstorage.tile.TileFrequencyOwner;
import codechicken.lib.data.MCDataInput;
import codechicken.lib.data.MCDataOutput;
import codechicken.lib.math.MathHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import dimblend.blocks.compat.BlockInteractionTarget;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * 列车末影物流箱方块实体：直接继承 {@link TileFrequencyOwner}（避免 {@code TileEnderChest}
 * 硬编码 {@code ENDER_CHEST_TILE}），完整复刻 {@code TileEnderChest} 的频率同步、四向朝向、
 * 开合盖动画与音效、容器打开、红石比较器输出以及 {@link IItemHandler} 自动化接口。
 *
 * <p><b>永不持有 owner（个人上锁已取消）</b>：{@link #setFreq}、{@link #loadAdditional} 与
 * {@link #readFromPacket} 都经 {@link #publicFrequency} 把频率归一化为无 owner 的公开频道；
 * 旧存档里带 owner 的列车箱读档后也落到公开频道。
 */
public class TrainEnderChestBlockEntity extends TileFrequencyOwner {

    public double a_lidAngle;
    public double b_lidAngle;
    public int c_numOpen;
    public int rotation;

    @Nullable
    private TrainChestAccess access;
    private TrainChestStatus status = TrainChestStatus.UNAVAILABLE_POSITION;
    private boolean firstTick = true;

    public TrainEnderChestBlockEntity(BlockPos pos, BlockState state) {
        super(TrainEnderChests.TRAIN_ENDER_CHEST_BE.get(), pos, state);
    }

    @Override
    public void tick() {
        if (firstTick) {
            firstTick = false;
            track();
        }
        super.tick();
        assert this.level != null;
        if (!this.level.isClientSide
                && (this.level.getGameTime() % 20L == 0L || this.c_numOpen != this.getStorage().getNumOpen())) {
            this.c_numOpen = this.getStorage().getNumOpen();
            this.level.blockEvent(this.getBlockPos(), this.getBlockState().getBlock(), 1, this.c_numOpen);
            // 只广播比较器/红石输出信号变更；updateNeighborsAt 会走 neighborChanged，把 Create
            // 包装机的能力缓存打空（targetCapability=null），让工厂仪表每 20 tick 闪一次 0 库存。
            this.level.updateNeighbourForOutputSignal(this.worldPosition, this.getBlockState().getBlock());
        }
        this.b_lidAngle = this.a_lidAngle;
        this.a_lidAngle = MathHelper.approachLinear(this.a_lidAngle, this.c_numOpen > 0 ? 1.0 : 0.0, 0.1);
        if (this.b_lidAngle >= 0.5 && this.a_lidAngle < 0.5) {
            this.level.playSound(null, this.getBlockPos(),
                    EnderStorageConfig.useVanillaEnderChestSounds ? SoundEvents.ENDER_CHEST_CLOSE : SoundEvents.CHEST_CLOSE,
                    SoundSource.BLOCKS, 0.5f, this.level.random.nextFloat() * 0.1f + 0.9f);
        } else if (this.b_lidAngle == 0.0 && this.a_lidAngle > 0.0) {
            this.level.playSound(null, this.getBlockPos(),
                    EnderStorageConfig.useVanillaEnderChestSounds ? SoundEvents.ENDER_CHEST_OPEN : SoundEvents.CHEST_OPEN,
                    SoundSource.BLOCKS, 0.5f, this.level.random.nextFloat() * 0.1f + 0.9f);
        }
    }

    @Override
    public boolean triggerEvent(int id, int type) {
        if (id == 1) {
            this.c_numOpen = type;
            return true;
        }
        return false;
    }

    public double getRadianLidAngle(float frame) {
        double a = MathHelper.interpolate(this.b_lidAngle, this.a_lidAngle, frame);
        a = 1.0 - a;
        a = 1.0 - a * a * a;
        return a * 3.141593 * -0.5;
    }

    @Override
    public EnderItemStorage getStorage() {
        return access();
    }

    private TrainChestAccess access() {
        assert level != null;
        var manager = EnderStorageManager.instance(level.isClientSide);
        if (access == null || access.manager != manager) {
            revoke();
            access = new TrainChestAccess(manager, frequency, this::validSource, this::status);
        }
        return access;
    }

    private boolean validSource() {
        return !isRemoved() && level instanceof ServerLevel server && server.getServer().isSameThread()
                && BlockInteractionTarget.loadedBlockEntity(server, worldPosition) == this;
    }

    private void revoke() {
        if (access != null) {
            access.revoke();
            access = null;
        }
    }

    void track() {
        if (level instanceof ServerLevel server && server.getServer().isSameThread() && !isRemoved()) {
            TrainChestCoordinator.get(server).track(server, this);
        }
    }

    @Override
    public void setLevel(Level next) {
        if (level != next && level instanceof ServerLevel previous && previous.getServer().isSameThread()) {
            TrainChestCoordinator.get(previous).unload(previous, this);
        }
        firstTick = true;
        super.setLevel(next);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        track();
    }

    @Override
    public void setRemoved() {
        revoke();
        if (level instanceof ServerLevel server && server.getServer().isSameThread()) {
            TrainChestCoordinator.get(server).unload(server, this);
        }
        super.setRemoved();
    }

    public TrainChestStatus status() {
        if (level instanceof ServerLevel server) {
            if (!validSource()) {
                return TrainChestStatus.UNAVAILABLE_POSITION;
            }
            if (firstTick) {
                track();
            }
            return TrainChestCoordinator.get(server).status(server, TrainChestCoordinator.key(server, worldPosition));
        }
        return status;
    }

    void setMountedStatus(TrainChestStatus next) {
        // Create's virtual client level has no server BE update packet.
        status = next;
    }

    boolean needsStatusUpdate(TrainChestStatus next) {
        return !isRemoved() && status != next;
    }

    void syncStatus(TrainChestStatus next) {
        if (needsStatusUpdate(next)) {
            boolean changedInventory = status.usesChannel() != next.usesChannel();
            status = next;
            sendUpdatePacket();
            invalidateCapabilities();
            if (changedInventory && level != null) {
                level.updateNeighbourForOutputSignal(worldPosition, getBlockState().getBlock());
            }
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        tag.putByte("TrainChestStatus", (byte) status().id());
        return tag;
    }

    @Override
    public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
        super.handleUpdateTag(tag, registries);
        status = tag.contains("TrainChestStatus") ? TrainChestStatus.fromId(tag.getByte("TrainChestStatus"))
                : TrainChestStatus.UNAVAILABLE_POSITION;
    }

    @Override
    public void onFrequencySet() {
        revoke();
        this.invalidateCapabilities();
        track();
    }

    /**
     * Every way a frequency enters a train ender chest (placement, Create mount unmount, commands,
     * legacy saves) goes through here: an owner or owner name is stripped to the public channel.
     */
    @Override
    public void setFreq(Frequency frequency) {
        boolean handedOut = access != null;
        super.setFreq(publicFrequency(frequency));
        if (handedOut) {
            notifyHandlerReplaced();
        }
    }

    /**
     * 已经交出去的物品接口刚被 {@link #revoke()} 作废，让邻居重新取一次。
     *
     * <p>Create 的 {@code CapManipulationBehaviourBase} 不订阅能力失效，只在 {@code neighborChanged}
     * 或每 64 tick 才重取；不通知的话，换频后包装机最多 63 tick 会把旧接口看成空箱。
     * 只能用在换频这类一次性事件上：周期性调用会让工厂仪表每秒闪一次 0 库存（见 {@link #tick()}）。
     * 也不能挪进 {@link #onFrequencySet()}：{@code setLevel} 在区块加载途中同样会调它。</p>
     */
    private void notifyHandlerReplaced() {
        if (level != null && !level.isClientSide) {
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
        }
    }

    /**
     * Normalizes a frequency to the public channel ({@code withoutOwner()}) unless it is already
     * public. Handles legacy saves that still carry an owner / owner name on a train ender chest.
     */
    static Frequency publicFrequency(Frequency frequency) {
        return frequency.owner().isPresent() || frequency.ownerName().isPresent()
                ? frequency.withoutOwner()
                : frequency;
    }

    @Override
    public void writeToPacket(MCDataOutput packet) {
        super.writeToPacket(packet);
        packet.writeByte(this.rotation);
        packet.writeByte(status.id());
    }

    @Override
    public void readFromPacket(MCDataInput packet) {
        super.readFromPacket(packet);
        this.frequency = publicFrequency(this.frequency);
        this.rotation = packet.readUByte() & 3;
        status = TrainChestStatus.fromId(packet.readUByte());
    }

    @Override
    public void onPlaced(@Nullable LivingEntity entity) {
        assert this.level != null;
        this.rotation = entity != null ? (int) Math.floor(entity.getYRot() * 4.0f / 360.0f + 2.5) & 3 : 0;
        this.onFrequencySet();
        if (!this.level.isClientSide) {
            this.sendUpdatePacket();
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putByte("rot", (byte) this.rotation);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        // Legacy locked chests stored an owner on the frequency: normalize to the public channel.
        this.frequency = publicFrequency(this.frequency);
        this.rotation = tag.getByte("rot") & 3;
        boolean handedOut = access != null;
        revoke();
        if (level != null) {
            invalidateCapabilities();
            track();
            // 区块加载时接口还没交出去过，不会走到这里；只有 /data merge 之类改写在场方块实体才会。
            if (handedOut) {
                notifyHandlerReplaced();
            }
        }
    }

    @Override
    public boolean activate(Player player, int subHit, InteractionHand hand) {
        return access().open(player, Component.translatable(this.getBlockState().getBlock().getDescriptionId()));
    }

    @Override
    public boolean rotate() {
        assert this.level != null;
        if (!this.level.isClientSide) {
            this.rotation = (this.rotation + 1) % 4;
            this.sendUpdatePacket();
        }
        return true;
    }

    @Override
    public int comparatorOutput() {
        return access().handler.comparatorOutput();
    }

    public IItemHandler getItemHandler() {
        return access().handler;
    }
}
