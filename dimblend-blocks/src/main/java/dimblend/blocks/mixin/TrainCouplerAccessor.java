package dimblend.blocks.mixin;

import java.util.UUID;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.core.BlockPos;

@Pseudo
@Mixin(targets = "com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity", remap = false)
public interface TrainCouplerAccessor {
    @Accessor("partnerPos")
    BlockPos dimblendBlocks$getPartnerPos();

    @Accessor("partnerSubLevelID")
    UUID dimblendBlocks$getPartnerId();
}
