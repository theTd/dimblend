package dimblend.experience.compat.jei;

import com.jesz.createdieselgenerators.CDGBlockEntityTypes;
import com.jesz.createdieselgenerators.CDGBlocks;
import com.jesz.createdieselgenerators.CDGRegistries;
import dimblend.experience.compat.cdg.CdgBurnerHeat;
import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

@JeiPlugin
public final class CdgBurnerJeiPlugin implements IModPlugin {
    private final Consumer<ClientTickEvent.Post> lateRegistration = event -> registerSyncedFuels();
    private boolean registeredFuels;
    @Nullable
    private IJeiRuntime waitingRuntime;

    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath("dimblend_experience", "cdg_burner_heat");
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        if (ModList.get().isLoaded("createdieselgenerators")) {
            registration.addRecipeCategories(new CdgBurnerHeatCategory(
                    registration.getJeiHelpers().getGuiHelper(), Cdg.catalyst()));
        }
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        if (ModList.get().isLoaded("createdieselgenerators")) {
            registration.addRecipeCatalyst(Cdg.catalyst(), CdgBurnerHeatCategory.TYPE);
        }
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        registeredFuels = false;
        if (!ModList.get().isLoaded("createdieselgenerators")) {
            return;
        }
        List<BurnerFuelEntry> fuels = Cdg.fuels();
        if (!fuels.isEmpty()) {
            registration.addRecipes(CdgBurnerHeatCategory.TYPE, fuels);
            registeredFuels = true;
        }
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        if (!registeredFuels && ModList.get().isLoaded("createdieselgenerators")) {
            waitingRuntime = runtime;
            NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, lateRegistration);
            registerSyncedFuels();
        }
    }

    @Override
    public void onRuntimeUnavailable() {
        if (waitingRuntime != null) {
            stopWaiting();
        }
    }

    private void registerSyncedFuels() {
        if (waitingRuntime == null) {
            return;
        }
        List<BurnerFuelEntry> fuels = Cdg.fuels();
        if (!fuels.isEmpty()) {
            waitingRuntime.getRecipeManager().addRecipes(CdgBurnerHeatCategory.TYPE, fuels);
            registeredFuels = true;
            stopWaiting();
        }
    }

    private void stopWaiting() {
        waitingRuntime = null;
        NeoForge.EVENT_BUS.unregister(lateRegistration);
    }

    private static final class Cdg {
        private static ItemStack catalyst() {
            return CDGBlocks.BURNER.asStack();
        }

        private static List<BurnerFuelEntry> fuels() {
            var connection = Minecraft.getInstance().getConnection();
            if (connection == null) {
                return List.of();
            }
            // JEI normally waits for tags and recipes. The synced registries live on the
            // connection even before Minecraft.level has been assigned.
            var registry = connection.registryAccess().lookup(CDGRegistries.FUEL_TYPE).orElse(null);
            if (registry == null) {
                return List.of();
            }
            var entries = registry.listElements()
                    .filter(entry -> entry.value().burnerStrength() > 0 && entry.value().fluid().size() > 0)
                    .toList();
            if (entries.isEmpty()) {
                return List.of();
            }
            // calculateHeatLevel reads no block-entity state. Use CDG's thresholds on a detached burner.
            var burner = CDGBlockEntityTypes.BURNER.get().create(BlockPos.ZERO, CDGBlocks.BURNER.getDefaultState());
            return entries.stream()
                    .map(entry -> new BurnerFuelEntry(entry.key().location(),
                            entry.value().fluid().stream().map(Holder::value).toList(),
                            burner.calculateHeatLevel(CdgBurnerHeat.maxValveHeat(entry.value().burnerStrength()))))
                    .toList();
        }
    }
}
