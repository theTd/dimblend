package dimblend.experience.mixin.compat.creatorsword;

import dimblend.experience.compat.creatorsword.SturdyEnchantmentClamp;
import java.util.OptionalInt;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ServerPlayer.class, remap = false)
public abstract class SturdyContainerOpenMixin {
    @Inject(method = "openMenu(Lnet/minecraft/world/MenuProvider;Ljava/util/function/Consumer;)Ljava/util/OptionalInt;",
            at = @At(value = "INVOKE", target = "Ljava/util/OptionalInt;of(I)Ljava/util/OptionalInt;"),
            require = 1, allow = 1)
    private void dimblend$clampOpenedMenu(MenuProvider provider, Consumer<RegistryFriendlyByteBuf> extraData,
            CallbackInfoReturnable<OptionalInt> cir) {
        SturdyEnchantmentClamp.onMenuOpened((ServerPlayer) (Object) this, provider);
    }
}
