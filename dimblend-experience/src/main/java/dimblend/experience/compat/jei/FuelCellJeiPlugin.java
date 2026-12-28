package dimblend.experience.compat.jei;

import com.jesz.createdieselgenerators.CDGRegistries;
import com.jesz.createdieselgenerators.fuel_type.FuelType;
import dimblend.experience.compat.propulsion.FuelCellCompat;
import dimblend.experience.compat.propulsion.FuelCellRules;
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
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 燃料电池（createpropulsion:coral_generator）燃料页（2026-12-28，Item 7）。
 * 燃料表由服务端同步，注册时机与 {@link CdgDieselEngineJeiPlugin} 相同（晚注册 +
 * 客户端 tick 等同步）；产电值按 CCA 配置与 {@code fuel_cell_extra_loss} 实时计算。
 */
@JeiPlugin
public final class FuelCellJeiPlugin implements IModPlugin {
    private static final RecipeTypeHolder TYPE = new RecipeTypeHolder();

    private final Consumer<ClientTickEvent.Post> lateRegistration = event -> registerSyncedFuels();
    private boolean registeredFuels;
    @Nullable
    private IJeiRuntime waitingRuntime;

    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath("dimblend_experience", "fuel_cell");
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        if (!available()) {
            return;
        }
        ItemStack catalyst = catalyst();
        if (catalyst.isEmpty()) {
            return;
        }
        registration.addRecipeCategories(new FuelCellJeiCategory(TYPE.get(),
                registration.getJeiHelpers().getGuiHelper(), catalyst));
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        if (!available()) {
            return;
        }
        ItemStack catalyst = catalyst();
        if (!catalyst.isEmpty()) {
            registration.addRecipeCatalyst(catalyst, TYPE.get());
        }
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        registeredFuels = false;
        if (!available()) {
            return;
        }
        var fuels = fuels();
        if (!fuels.isEmpty()) {
            registration.addRecipes(TYPE.get(), fuels);
            registeredFuels = true;
        }
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        if (!registeredFuels && available()) {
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
        var fuels = fuels();
        if (!fuels.isEmpty()) {
            waitingRuntime.getRecipeManager().addRecipes(TYPE.get(), fuels);
            registeredFuels = true;
            stopWaiting();
        }
    }

    private void stopWaiting() {
        waitingRuntime = null;
        NeoForge.EVENT_BUS.unregister(lateRegistration);
    }

    private static boolean available() {
        return ModList.get().isLoaded("createpropulsion") && FuelCellCompat.cdgLoaded();
    }

    private static ItemStack catalyst() {
        return BuiltInRegistriesCompat.item(FuelCellCompat.CORAL_GENERATOR_ID);
    }

    private static List<FuelCellFuelEntry> fuels() {
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null) {
            return List.of();
        }
        return Cdg.collect(connection.registryAccess());
    }

    /** 注册表 id 查物品（无额外硬依赖）。 */
    private static final class BuiltInRegistriesCompat {
        private static ItemStack item(ResourceLocation id) {
            return net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(id)
                    .map(ItemStack::new).orElse(ItemStack.EMPTY);
        }
    }

    /** CDG 引用集中在嵌套类；CDG 缺席时本类不加载。 */
    private static final class Cdg {
        private static List<FuelCellFuelEntry> collect(
                net.minecraft.core.RegistryAccess registryAccess) {
            var registry = registryAccess.lookup(CDGRegistries.FUEL_TYPE).orElse(null);
            if (registry == null) {
                return List.of();
            }
            double[] cca = FuelCellCompat.ccaValues();
            double extraLoss = FuelCellCompat.extraLoss();
            var entries = registry.listElements().map(type -> entry(type, cca, extraLoss)).toList();
            return FuelCellJeiFormatting.usableFuels(entries);
        }

        private static FuelCellFuelEntry entry(Holder.Reference<FuelType> holder, double[] cca,
                double extraLoss) {
            FuelType fuel = holder.value();
            var modular = fuel.modular();
            double fePerSec = modular == null ? 0.0D
                    : FuelCellRules.fePerSec(cca[0], cca[1], cca[2], extraLoss, modular.strength(),
                            modular.speed(), FuelCellRules.formulaMode);
            return new FuelCellFuelEntry(holder.key().location(),
                    fuel.fluid().stream().map(Holder::value).toList(), fePerSec);
        }
    }

    /** RecipeType 延迟持有，避免 CDG/推进模组缺席时提前触类初始化。 */
    private static final class RecipeTypeHolder {
        private mezz.jei.api.recipe.RecipeType<FuelCellFuelEntry> get() {
            return mezz.jei.api.recipe.RecipeType.create("dimblend_experience", "fuel_cell",
                    FuelCellFuelEntry.class);
        }
    }
}