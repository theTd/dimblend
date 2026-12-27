package dimblend.blocks.compat.enderstorage;

import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.simibubi.create.api.contraption.storage.SyncedMountedStorage;
import com.simibubi.create.api.contraption.storage.item.MountedItemStorage;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.foundation.utility.CreateLang;

import codechicken.enderstorage.api.Frequency;
import codechicken.enderstorage.config.EnderStorageConfig;
import codechicken.enderstorage.manager.EnderStorageManager;
import codechicken.enderstorage.storage.EnderItemStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import dimblend.blocks.compat.enderstorage.TrainChestRegistry.Key;
import dimblend.blocks.compat.enderstorage.TrainChestRegistry.Member;

/**
 * 列车末影物流箱在 Create 动态装置上的挂载存储实现（对齐 {@code createenderstorage}，
 * 绑定 {@link TrainEnderItemStorage#TYPE} 通道）。
 *
 * <p>频率永远是不带 owner 的公开频道：{@link ChestData} 的紧凑构造器在声明与编解码往返时都会
 * 剥掉旧动态装置 NBT 里遗留的 owner / ownerName。
 */
public class TrainEnderChestMountedStorage extends MountedItemStorage implements SyncedMountedStorage {

    record ChestData(Frequency frequency, int rotation, Optional<UUID> source, int renderStatus) {
        ChestData(Frequency frequency, int rotation, Optional<UUID> source) {
            this(frequency, rotation, source, TrainChestStatus.UNAVAILABLE_POSITION.id());
        }

        ChestData(Frequency frequency, int rotation) {
            this(frequency, rotation, Optional.empty());
        }

        static final MapCodec<ChestData> CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
                Frequency.CODEC.fieldOf("chest_frequency").forGetter(ChestData::frequency),
                Codec.INT.fieldOf("rotation").forGetter(ChestData::rotation),
                UUIDUtil.CODEC.optionalFieldOf("source_sable").forGetter(ChestData::source),
                Codec.INT.optionalFieldOf("render_status", TrainChestStatus.UNAVAILABLE_POSITION.id())
                        .forGetter(ChestData::renderStatus))
                .apply(inst, ChestData::new));

        /** Train ender chests are always public: a legacy owner on {@code chest_frequency} is stripped. */
        ChestData {
            frequency = TrainEnderChestBlockEntity.publicFrequency(frequency);
        }
    }

    public static final MapCodec<TrainEnderChestMountedStorage> CODEC =
            ChestData.CODEC.xmap(TrainEnderChestMountedStorage::new, mounted -> mounted.data);

    private ChestData data;
    private boolean dirty;

    private TrainChestAccess access;
    private ServerLevel level;
    private Key key;
    private BooleanSupplier onSource;
    private AbstractContraptionEntity owner;

    static TrainEnderChestMountedStorage mount(Level level, BlockPos pos, TrainEnderChestBlockEntity chest) {
        UUID source = level instanceof ServerLevel server ? TrainChestCoordinator.carriage(server, pos) : null;
        return new TrainEnderChestMountedStorage(new ChestData(chest.getFrequency(), chest.rotation,
                Optional.ofNullable(source)));
    }

    public TrainEnderChestMountedStorage(Frequency frequency, int rotation) {
        this(new ChestData(frequency, rotation));
    }

    private TrainEnderChestMountedStorage(ChestData data) {
        super(TrainEnderChestCreateCompat.TRAIN_ENDER_CHEST_MOUNTED_STORAGE.get());
        this.data = data;
    }

    public Frequency getFrequency() {
        return this.data.frequency();
    }

    public int getRotation() {
        return this.data.rotation();
    }

    void attach(ServerLevel server, AbstractContraptionEntity entity, BlockPos local) {
        if (entity == owner) {
            return;
        }
        detach(true);
        level = server;
        owner = entity;
        key = new Key(TrainChestCoordinator.dimension(server), local.asLong(), entity.getUUID());
        UUID source = data.source().orElse(null);
        onSource = () -> validSource() && TrainChestPolicy.sameCarriage(source,
                TrainChestCoordinator.carriage(server, entity.blockPosition()));
        TrainChestCoordinator.get(server).mount(new Member(key, getFrequency().toString(), source), onSource);
        dirty = true;
    }

    // The serialized status is a render hint only. Server access always checks live membership.
    @Override
    public boolean isDirty() {
        int current = status().id();
        if (data.renderStatus() != current) {
            data = new ChestData(getFrequency(), getRotation(), data.source(), current);
            dirty = true;
        }
        return dirty;
    }

    @Override
    public void markClean() {
        dirty = false;
    }

    @Override
    public void afterSync(Contraption contraption, BlockPos localPos) {
        // The virtual BE may be constructed lazily after the initial storage sync.
        var info = contraption.getBlocks().get(localPos);
        if (info != null && info.nbt() != null) {
            info.nbt().putByte("TrainChestStatus", (byte) data.renderStatus());
        }
        if (contraption.getBlockEntityClientSide(localPos) instanceof TrainEnderChestBlockEntity chest) {
            chest.setMountedStatus(TrainChestStatus.fromId(data.renderStatus()));
        }
    }

    void leave(AbstractContraptionEntity entity, boolean destroyed) {
        if (entity == owner) {
            detach(destroyed);
        }
    }

    private void detach(boolean destroyed) {
        if (access != null) {
            access.revoke();
            access = null;
        }
        if (level != null) {
            TrainChestCoordinator.get(level).leave(key, onSource, destroyed);
            level = null;
            owner = null;
            key = null;
            onSource = null;
        }
    }

    private boolean validSource() {
        return level != null && level.getServer().isSameThread() && owner.level() == level
                && !owner.isRemoved() && owner.getContraption() != null
                && owner.getContraption().getStorage().getAllItemStorages().get(BlockPos.of(key.position())) == this;
    }

    public TrainChestStatus status() {
        return validSource() ? TrainChestCoordinator.get(level).status(level, key)
                : TrainChestStatus.UNAVAILABLE_POSITION;
    }

    private TrainChestAccess access() {
        EnderStorageManager manager = EnderStorageManager.instance(false);
        if (access == null || access.manager != manager) {
            if (access != null) {
                access.revoke();
            }
            access = new TrainChestAccess(manager, getFrequency(), this::validSource, this::status);
        }
        return access;
    }

    public IItemHandler getItemHandler() {
        return access().handler;
    }

    public EnderItemStorage getStorage() {
        return access();
    }

    @Override
    public void unmount(Level level, BlockState blockState, BlockPos blockPos, @Nullable BlockEntity blockEntity) {
        detach(true);
        if (!(blockEntity instanceof TrainEnderChestBlockEntity enderChest)) {
            return;
        }
        if (level instanceof ServerLevel serverLevel) {
            ClientboundBlockUpdatePacket packet = new ClientboundBlockUpdatePacket(blockPos, blockState);
            for (ServerPlayer player : serverLevel.getChunkSource().chunkMap.getPlayers(new ChunkPos(blockPos), false)) {
                player.connection.send(packet);
            }
        }
        enderChest.rotation = Math.floorMod(getRotation(), 4);
        enderChest.setFreq(getFrequency());
    }

    @Override
    public void setStackInSlot(int slot, ItemStack stack) {
        access().handler.setStackInSlot(slot, stack);
    }

    @Override
    public int getSlots() {
        return EnderItemStorage.sizes[EnderStorageConfig.storageSize];
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return getItemHandler().getStackInSlot(slot);
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        return this.getItemHandler().insertItem(slot, stack, simulate);
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        return this.getItemHandler().extractItem(slot, amount, simulate);
    }

    @Override
    public int getSlotLimit(int slot) {
        return this.getItemHandler().getSlotLimit(slot);
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        return this.getItemHandler().isItemValid(slot, stack);
    }

    @Override
    public boolean handleInteraction(ServerPlayer player, Contraption contraption,
            StructureTemplate.StructureBlockInfo info) {
        MutableComponent chestName = Component.translatable(info.state().getBlock().getDescriptionId());
        MutableComponent movingName = CreateLang.translateDirect("contraptions.moving_container", chestName);
        return owner != null && owner.getContraption() == contraption && access().open(player, movingName);
    }
}
