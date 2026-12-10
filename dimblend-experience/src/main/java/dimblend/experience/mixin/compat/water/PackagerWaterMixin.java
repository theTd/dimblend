package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.api.packager.unpacking.UnpackingHandler;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderWithCrafts;
import dimblend.experience.compat.water.WaterItems;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = PackagerBlockEntity.class, remap = false)
public abstract class PackagerWaterMixin {

    @WrapOperation(method = "unwrapBox(Lnet/minecraft/world/item/ItemStack;Z)Z", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/api/packager/unpacking/UnpackingHandler;unpack(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Ljava/util/List;Lcom/simibubi/create/content/logistics/stockTicker/PackageOrderWithCrafts;Z)Z"),
            require = 1, allow = 1)
    private boolean dimblend$rejectDirtyPackage(UnpackingHandler handler, Level level, BlockPos pos, BlockState state,
            Direction side, List<ItemStack> items, PackageOrderWithCrafts order, boolean simulate,
            Operation<Boolean> original) {
        return items.stream().noneMatch(WaterItems::dirty)
                && original.call(handler, level, pos, state, side, items, order, simulate);
    }
}
