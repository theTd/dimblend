package dimblend.blocks.compat.create.pullswitch;

import java.util.List;
import java.util.UUID;

import com.simibubi.create.content.redstone.link.LinkBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;

import dimblend.blocks.api.PullRingPulledEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;

public final class PullRingSwitchBlockEntity extends SmartBlockEntity {
    private final PullRingSwitchTiming timing = new PullRingSwitchTiming();
    private float previousDrop;
    private float drop;

    public PullRingSwitchBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        behaviours.add(LinkBehaviour.transmitter(this, ValueBoxTransform.Dual.makeSlots(PullRingSwitchFrequencySlot::new),
                this::getTransmittedSignal));
    }

    public int getTransmittedSignal() {
        return level == null ? 0 : timing.signalAt(level.getGameTime());
    }

    void pull(ServerLevel serverLevel, Player player) {
        timing.pull(player.getUUID(), serverLevel.getGameTime());
        PullRingSwitchActiveHolds.register(player.getUUID(), this);
        // 发布必须在 updatePoweredState 之前：后者同步通知 Create 的 link 网络，汽笛的
        // neighborChanged 就在这一栈里起播，晚一步发事件会让「谁拉了拉环」的判定落空。
        if (player instanceof ServerPlayer serverPlayer) {
            NeoForge.EVENT_BUS.post(
                    new PullRingPulledEvent(serverLevel, serverPlayer, worldPosition, serverLevel.getGameTime()));
        }
        updatePoweredState(true);
    }

    /** Trims this switch's hold for {@code player} to the 0.2s release tail; a no-op on the client. */
    void release(UUID player) {
        if (level == null || level.isClientSide()) {
            return;
        }
        // An expired session was already dropped by the timing map, so the index entry is stale too.
        if (timing.release(player, level.getGameTime())) {
            PullRingSwitchActiveHolds.unregister(player, this);
        }
        updatePoweredState(true);
    }

    @Override
    public void initialize() {
        if (!level.isClientSide()) {
            // A saved or moved block can carry POWERED, but its hold sessions are never serialized.
            updatePoweredState(false);
        }
        super.initialize();
    }

    @Override
    public void tick() {
        super.tick();
        if (level.isClientSide()) {
            previousDrop = drop;
            drop = Mth.clamp(drop + (getBlockState().getValue(PullRingSwitchBlock.POWERED) ? 0.25F : -0.2F), 0, 1);
            return;
        }
        timing.prune(level.getGameTime(), player -> PullRingSwitchActiveHolds.unregister(player, this));
        updatePoweredState(true);
    }

    private void updatePoweredState(boolean announce) {
        BlockState state = getBlockState();
        boolean powered = getTransmittedSignal() > 0;
        if (state.getValue(PullRingSwitchBlock.POWERED) == powered) {
            return;
        }
        level.setBlock(worldPosition, state.setValue(PullRingSwitchBlock.POWERED, powered), Block.UPDATE_CLIENTS);
        if (announce) {
            getBehaviour(LinkBehaviour.TYPE).notifySignalChange();
            level.playSound(null, worldPosition, SoundEvents.CHAIN_STEP, SoundSource.BLOCKS,
                    0.35F, powered ? 1.15F : 0.9F);
        }
    }

    @Override
    public void sendData() {
        // LinkBehaviour#setFrequency syncs its items through this hook without marking the chunk dirty.
        setChanged();
        super.sendData();
    }

    @Override
    public void invalidate() {
        timing.clear(player -> PullRingSwitchActiveHolds.unregister(player, this));
        // Create removes the transmitter from the network and recomputes the receivers during unload.
        super.invalidate();
    }

    public float getDrop(float partialTick) {
        float progress = Mth.lerp(partialTick, previousDrop, drop);
        return progress * progress * (3 - 2 * progress);
    }

    @Override
    protected AABB createRenderBoundingBox() {
        return new AABB(worldPosition).expandTowards(0, -1, 0).expandTowards(0, 2.0 / 16, 0);
    }
}
