package dimblend.blocks.mixin.compat.create;

import java.util.ArrayList;
import java.util.List;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import dimblend.blocks.compat.create.redstonelink.MiniTorchCarrier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Returns the mini redstone torch on every drop path that goes through
 * {@code BlockBehaviour#getDrops(BlockState, LootParams.Builder)}: player mining, wrench sneak-dismantle,
 * explosions, piston breaks and loss of the supporting block. Creative breaks do not drop, as usual.
 *
 * <p>Vanilla target class: keep the default {@code remap = true}; {@code DimBlendBlocksMixinPlugin} only
 * applies this mixin when Create is loaded because it references {@code AllBlocks.REDSTONE_LINK}.</p>
 */
@Mixin(BlockBehaviour.class)
public abstract class BlockBehaviourMiniTorchDropsMixin {

    @Inject(method = "getDrops(Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/level/storage/loot/LootParams$Builder;)Ljava/util/List;",
            at = @At("RETURN"), cancellable = true, require = 1, allow = 1)
    private void dimblend$returnMiniTorch(BlockState state, LootParams.Builder params,
            CallbackInfoReturnable<List<ItemStack>> cir) {
        if (!state.is(AllBlocks.REDSTONE_LINK.get())) {
            return;
        }
        BlockEntity blockEntity = params.getOptionalParameter(LootContextParams.BLOCK_ENTITY);
        if (!(blockEntity instanceof RedstoneLinkBlockEntity link)
                || !((MiniTorchCarrier) link).dimblend$hasMiniTorch()) {
            return;
        }
        List<ItemStack> drops = new ArrayList<>(cir.getReturnValue());
        drops.add(new ItemStack(Items.REDSTONE_TORCH));
        cir.setReturnValue(drops);
    }
}
