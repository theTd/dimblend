package dimblend.experience.compat.cdg;

import com.jesz.createdieselgenerators.CDGDataComponents;
import com.jesz.createdieselgenerators.CDGRegistries;
import com.jesz.createdieselgenerators.content.tools.lighter.LighterItem;
import com.jesz.createdieselgenerators.content.tools.lighter.LighterState;
import com.jesz.createdieselgenerators.fuel_type.FuelType;
import dimblend.experience.client.cdg.ClientFuelRegistry;
import dimblend.experience.ignition.FlintAndSteelRules;
import dimblend.experience.ignition.IgnitionRules;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;

public final class LighterParity {
    private static final ResourceKey<Item> LIGHTER = ResourceKey.create(
            Registries.ITEM, ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "lighter"));

    private LighterParity() {}

    public static boolean isLighter(ItemStack stack) {
        // The registry key also keeps the unconditional vanilla hooks safe without CDG.
        return !stack.isEmpty() && stack.getItemHolder().is(LIGHTER);
    }

    public static boolean isLitLighter(ItemStack stack, Level level) {
        return isLitLighter(stack, level.registryAccess());
    }

    // ItemAbility supplies no Level. Use the registry on the calling logical side.
    public static boolean isLitLighter(ItemStack stack) {
        if (!isLighter(stack)) {
            return false;
        }
        if (FMLEnvironment.dist.isClient()) {
            HolderLookup.Provider clientRegistry = ClientRegistry.onClientThread();
            if (clientRegistry != null) {
                return isLitLighter(stack, clientRegistry);
            }
        }
        var server = ServerLifecycleHooks.getCurrentServer();
        return server != null && isLitLighter(stack, server.registryAccess());
    }

    private static boolean isLitLighter(ItemStack stack, HolderLookup.Provider registries) {
        return isLighter(stack) && Cdg.isLit(stack, registries);
    }

    public static void consumeIgniteFuel(ItemStack stack, Level level, @Nullable LivingEntity actor) {
        if (!level.isClientSide() && isLighter(stack)) {
            Cdg.consumeFuel(stack, level, actor);
        }
    }

    // Vanilla ignition hooks can load LighterParity even when CDG is absent.
    static final class Cdg {
        private static boolean isLit(ItemStack stack, HolderLookup.Provider registries) {
            if (!(stack.getItem() instanceof LighterItem lighter)
                    || stack.get(CDGDataComponents.LIGHTER_STATE) != LighterState.OPEN_IGNITED) {
                return false;
            }
            FluidStack fuel = lighter.readFluid(stack);
            return IgnitionRules.canLightWithLighter(true, fuel.getAmount(),
                    !fuel.isEmpty() && fuelType(registries, fuel).isFlammable());
        }

        private static void consumeFuel(ItemStack stack, Level level, @Nullable LivingEntity actor) {
            if (!(stack.getItem() instanceof LighterItem lighter)
                    || stack.get(CDGDataComponents.LIGHTER_STATE) != LighterState.OPEN_IGNITED) {
                return;
            }
            FluidStack fuel = lighter.readFluid(stack);
            if (fuel.isEmpty() || !fuelType(level.registryAccess(), fuel).isFlammable()) {
                stack.set(CDGDataComponents.LIGHTER_STATE, LighterState.OPEN);
                return;
            }
            int remaining = IgnitionRules.remainingLighterFuel(
                    fuel.getAmount(), FlintAndSteelRules.hasInfiniteMaterials(actor));
            if (remaining != fuel.getAmount()) {
                fuel.setAmount(remaining);
                lighter.writeFluid(stack, fuel);
            }
            if (remaining == 0) {
                stack.set(CDGDataComponents.LIGHTER_STATE, LighterState.OPEN);
            }
        }

        static FuelType fuelType(HolderLookup.Provider registries, FluidStack fuel) {
            return FuelType.getTypeFor(registries.lookup(CDGRegistries.FUEL_TYPE).orElse(null), fuel.getFluid());
        }
    }

    private static final class ClientRegistry {
        private static HolderLookup.Provider onClientThread() {
            return ClientFuelRegistry.onClientThread();
        }
    }
}
