package dimblend.experience.compat.cookery;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Block entity for the steamer campfire: 1500 mB insert-only water tank (1 mB/s while lit),
 * persisted tick counter, and the original plain campfire id for drops / clone / restoration.
 *
 * <p>Deliberately exposes no {@code IFluidHandler}: water is poured manually by right-click only
 * (decision #6 option 2), with the strict full-amount space gate in
 * {@link SteamerCampfireRules#decideFill(int, int, int)}.</p>
 */
public class SteamerCampfireBlockEntity extends BlockEntity {

    public static final String TAG_WATER_MB = "WaterMb";
    public static final String TAG_WATER_TICK_COUNTER = "WaterTickCounter";
    public static final String TAG_SOURCE_CAMPFIRE = "SourceCampfire";

    private int waterMb;
    private int waterTickCounter;
    private String sourceCampfireId = CookwareHeatRules.CAMPFIRE_ID;

    public SteamerCampfireBlockEntity(BlockPos pos, BlockState state) {
        super(SteamerCampfireBlocks.STEAMER_CAMPFIRE_ENTITY.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, SteamerCampfireBlockEntity be) {
        if (level.isClientSide) {
            return;
        }
        int previousWater = be.waterMb;
        SteamerCampfireRules.TickResult result = SteamerCampfireRules.tickWater(
                be.waterMb,
                StoveSmolderProperty.isLit(state),
                StoveSmolderProperty.isSmoldering(state),
                be.waterTickCounter);
        if (!result.changed()) {
            return;
        }
        be.waterTickCounter = result.tickCounter();
        if (result.waterMb() != previousWater) {
            be.waterMb = result.waterMb();
            be.syncWaterState(level, pos, state);
        }
        be.setChanged();
    }

    private void syncWaterState(Level level, BlockPos pos, BlockState state) {
        boolean hasWater = SteamerCampfireRules.hasWater(this.waterMb);
        if (state.hasProperty(SteamerCampfireBlock.HAS_WATER)
                && state.getValue(SteamerCampfireBlock.HAS_WATER) != hasWater) {
            level.setBlock(pos, state.setValue(SteamerCampfireBlock.HAS_WATER, hasWater),
                    Block.UPDATE_ALL | Block.UPDATE_KNOWN_SHAPE);
        } else {
            level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
        }
    }

    public int getWaterMb() {
        return this.waterMb;
    }

    public void setWaterMb(int waterMb) {
        this.waterMb = SteamerCampfireRules.clampWaterMb(waterMb);
        if (this.level != null) {
            BlockState state = this.getBlockState();
            if (state.hasProperty(SteamerCampfireBlock.HAS_WATER)) {
                boolean hasWater = SteamerCampfireRules.hasWater(this.waterMb);
                if (state.getValue(SteamerCampfireBlock.HAS_WATER) != hasWater) {
                    this.level.setBlock(this.worldPosition,
                            state.setValue(SteamerCampfireBlock.HAS_WATER, hasWater),
                            Block.UPDATE_ALL | Block.UPDATE_KNOWN_SHAPE);
                } else {
                    this.level.sendBlockUpdated(this.worldPosition, state, state, Block.UPDATE_CLIENTS);
                }
            }
            this.setChanged();
        }
    }

    /** Adds up to the remaining capacity and returns how many mB were actually stored. */
    public int addWater(int amountMb) {
        int added = SteamerCampfireRules.addedMb(this.waterMb, amountMb);
        if (added > 0) {
            this.setWaterMb(this.waterMb + added);
        }
        return added;
    }

    public int getWaterTickCounter() {
        return this.waterTickCounter;
    }

    public void setWaterTickCounter(int waterTickCounter) {
        this.waterTickCounter = SteamerCampfireRules.clampTickCounter(waterTickCounter);
    }

    public String getSourceCampfireId() {
        return this.sourceCampfireId;
    }

    public void setSourceCampfireId(String sourceCampfireId) {
        this.sourceCampfireId = SteamerCampfireRules.normalizeSourceCampfireId(sourceCampfireId);
        this.setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt(TAG_WATER_MB, this.waterMb);
        tag.putInt(TAG_WATER_TICK_COUNTER, this.waterTickCounter);
        tag.putString(TAG_SOURCE_CAMPFIRE, this.sourceCampfireId);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.waterMb = SteamerCampfireRules.clampWaterMb(tag.getInt(TAG_WATER_MB));
        this.waterTickCounter = SteamerCampfireRules.clampTickCounter(tag.getInt(TAG_WATER_TICK_COUNTER));
        this.sourceCampfireId = SteamerCampfireRules.normalizeSourceCampfireId(tag.getString(TAG_SOURCE_CAMPFIRE));
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return this.saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}