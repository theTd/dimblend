package dimblend.experience.mixin.compat.createitemdrawers;

import dimblend.experience.compat.createitemdrawers.CreateItemDrawersAccess;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes {@code create_item_drawers}' package unpacking all-or-nothing: the original
 * {@code unpack} writes slot by slot and returns {@code false} mid-way on overflow, leaving a
 * partially unpacked package behind. The HEAD hook delegates to
 * {@link CreateItemDrawersAccess#unpackAtomic} which plans the complete package first and only
 * then inserts everything and calls {@code setChangedAndSync()} once.
 *
 * <p>The {@code PackageOrderWithCrafts} parameter is @Coerce Object so this mixin has no
 * compile-time reference to Create's order class while the full JVM descriptor still pins the
 * exact target method.</p>
 */
@Pseudo
@Mixin(targets = "dev.emythiel.createitemdrawers.storage.DrawerUnpackingHandler", remap = false)
public abstract class DrawerUnpackingHandlerMixin {

    @Inject(
            method = "unpack(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;"
                    + "Ljava/util/List;"
                    + "Lcom/simibubi/create/content/logistics/stockTicker/PackageOrderWithCrafts;Z)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1
    )
    private void dimblend$unpackAtomically(
            Level level, BlockPos pos, BlockState state, Direction side,
            List<ItemStack> items, @Coerce Object orderContext, boolean simulate,
            CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(CreateItemDrawersAccess.unpackAtomic(level, pos, items, simulate));
    }
}