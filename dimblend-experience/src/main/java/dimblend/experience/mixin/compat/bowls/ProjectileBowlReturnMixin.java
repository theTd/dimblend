package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.content.equipment.potatoCannon.PotatoProjectileEntity;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = PotatoProjectileEntity.class, remap = false)
abstract class ProjectileBowlReturnMixin {
    @ModifyExpressionValue(method = {"onHitEntity", "onHitBlock"}, at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/api/equipment/potatoCannon/PotatoCannonProjectileType;"
                    + "dropStack()Lnet/minecraft/world/item/ItemStack;"), require = 2, allow = 2)
    private ItemStack dimblend$returnBowl(ItemStack drop) {
        if (!drop.is(Items.BOWL)) {
            return drop;
        }
        PotatoProjectileEntity projectile = (PotatoProjectileEntity) (Object) this;
        return CeramicBowls.isMarked(projectile.getItem())
                && (!(projectile.getOwner() instanceof Player owner) || !owner.hasInfiniteMaterials())
                ? CeramicBowls.emptyBowl(drop.getCount()) : ItemStack.EMPTY;
    }
}
