package dimblend.experience.compat.jei;

import com.jesz.createdieselgenerators.CDGBlocks;
import com.jesz.createdieselgenerators.CDGConfig;
import com.jesz.createdieselgenerators.CDGRegistries;
import com.jesz.createdieselgenerators.fuel_type.FuelType;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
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

/** 三台柴油引擎的燃料页。燃料表由服务端同步，注册时机与 {@link CdgBurnerJeiPlugin} 相同。 */
@JeiPlugin
public final class CdgDieselEngineJeiPlugin implements IModPlugin {
    private final Consumer<ClientTickEvent.Post> lateRegistration = event -> registerSyncedFuels();
    private boolean registeredFuels;
    @Nullable
    private IJeiRuntime waitingRuntime;

    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath("dimblend_experience", "cdg_diesel_engine_fuel");
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        if (!cdgLoaded()) {
            return;
        }
        var gui = registration.getJeiHelpers().getGuiHelper();
        for (CdgDieselEngineKind kind : CdgDieselEngineKind.values()) {
            registration.addRecipeCategories(
                    new CdgDieselEngineFuelCategory(kind, gui, Cdg.catalyst(kind), Cdg::turboMultiplier));
        }
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        if (!cdgLoaded()) {
            return;
        }
        for (CdgDieselEngineKind kind : CdgDieselEngineKind.values()) {
            registration.addRecipeCatalyst(Cdg.catalyst(kind), CdgDieselEngineFuelCategory.type(kind));
        }
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        registeredFuels = false;
        if (!cdgLoaded()) {
            return;
        }
        var fuels = Cdg.fuels();
        if (!fuels.isEmpty()) {
            fuels.forEach((kind, entries) ->
                    registration.addRecipes(CdgDieselEngineFuelCategory.type(kind), entries));
            registeredFuels = true;
        }
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        if (!registeredFuels && cdgLoaded()) {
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
        var fuels = Cdg.fuels();
        if (!fuels.isEmpty()) {
            var recipes = waitingRuntime.getRecipeManager();
            fuels.forEach((kind, entries) -> recipes.addRecipes(CdgDieselEngineFuelCategory.type(kind), entries));
            registeredFuels = true;
            stopWaiting();
        }
    }

    private void stopWaiting() {
        waitingRuntime = null;
        NeoForge.EVENT_BUS.unregister(lateRegistration);
    }

    private static boolean cdgLoaded() {
        return ModList.get().isLoaded("createdieselgenerators");
    }

    /** CDG 引用集中在此，CDG 缺席时本类不加载。 */
    private static final class Cdg {
        private static ItemStack catalyst(CdgDieselEngineKind kind) {
            return switch (kind) {
                case NORMAL -> CDGBlocks.DIESEL_ENGINE.asStack();
                case MODULAR -> CDGBlocks.MODULAR_DIESEL_ENGINE.asStack();
                case HUGE -> CDGBlocks.HUGE_DIESEL_ENGINE.asStack();
            };
        }

        /** 涡轮倍率是服务端配置，进服同步前读取会抛异常，此时返回空。 */
        private static OptionalDouble turboMultiplier() {
            return CDGConfig.SERVER_SPEC.isLoaded()
                    ? OptionalDouble.of(CDGConfig.TURBOCHARGED_ENGINE_MULTIPLIER.get())
                    : OptionalDouble.empty();
        }

        /** 只含有可用燃料的引擎；燃料表尚未同步时为空。 */
        private static Map<CdgDieselEngineKind, List<DieselEngineFuelEntry>> fuels() {
            Map<CdgDieselEngineKind, List<DieselEngineFuelEntry>> fuels = new EnumMap<>(CdgDieselEngineKind.class);
            var connection = Minecraft.getInstance().getConnection();
            if (connection == null) {
                return fuels;
            }
            var registry = connection.registryAccess().lookup(CDGRegistries.FUEL_TYPE).orElse(null);
            if (registry == null) {
                return fuels;
            }
            var types = registry.listElements().toList();
            for (CdgDieselEngineKind kind : CdgDieselEngineKind.values()) {
                var entries = CdgDieselEngineJeiFormatting.usableFuels(types.stream()
                        .map(type -> entry(kind, type)).toList());
                if (!entries.isEmpty()) {
                    fuels.put(kind, entries);
                }
            }
            return fuels;
        }

        private static DieselEngineFuelEntry entry(CdgDieselEngineKind kind, Holder.Reference<FuelType> type) {
            FuelType fuel = type.value();
            var properties = switch (kind) {
                case NORMAL -> fuel.normal();
                case MODULAR -> fuel.modular();
                case HUGE -> fuel.huge();
            };
            return new DieselEngineFuelEntry(type.key().location(),
                    fuel.fluid().stream().map(Holder::value).toList(),
                    properties.speed(), properties.strength(), properties.burn());
        }
    }
}
