package dimblend.experience.compat.jei;

import com.momosoftworks.coldsweat.api.insulation.AdaptiveInsulation;
import com.momosoftworks.coldsweat.api.insulation.Insulation;
import com.momosoftworks.coldsweat.api.insulation.StaticInsulation;
import com.momosoftworks.coldsweat.api.insulation.slot.ScalingFormula;
import com.momosoftworks.coldsweat.common.capability.handler.ItemInsulationManager;
import com.momosoftworks.coldsweat.config.ConfigSettings;
import com.momosoftworks.coldsweat.data.codec.configuration.InsulatorData;
import dimblend.experience.DimBlend;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Cold Sweat 裁缝台隔热材料 JEI 插件（Batch 0101b）：
 * 将 {@code ConfigSettings.INSULATION_ITEMS} 以柴油机风格展示为每类材料的隔热能力卡片，
 * 并注册 {@code cold_sweat:sewing_table} 为催化剂（按 U 直接查看全部材料列表）。
 */
@JeiPlugin
public final class ColdSweatSewingJeiPlugin implements IModPlugin {

    private static final ResourceLocation PLUGIN_ID =
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "cold_sweat_sewing");
    private static final ResourceLocation SEWING_TABLE_ID =
            ResourceLocation.fromNamespaceAndPath("cold_sweat", "sewing_table");

    private static final RecipeTypeHolder TYPE = new RecipeTypeHolder();

    private final Consumer<ClientTickEvent.Post> lateRegistration = event -> registerSyncedEntries();
    private boolean registeredEntries;
    @Nullable
    private IJeiRuntime waitingRuntime;

    /** JEI 19.x 通过无参反射实例化 {@code @JeiPlugin}，构造函数必须为 {@code public}。 */
    public ColdSweatSewingJeiPlugin() {
    }

    @Override
    public ResourceLocation getPluginUid() {
        return PLUGIN_ID;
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
        registration.addRecipeCategories(new ColdSweatSewingJeiCategory(
                TYPE.get(),
                registration.getJeiHelpers().getGuiHelper(),
                catalyst,
                ColdSweatBridge::staticArmorSlots));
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
        registeredEntries = false;
        if (!available()) {
            return;
        }
        List<SewingInsulationEntry> entries = ColdSweatBridge.collectEntries();
        if (!entries.isEmpty()) {
            registration.addRecipes(TYPE.get(), entries);
            registeredEntries = true;
        }
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        if (!registeredEntries && available()) {
            waitingRuntime = runtime;
            NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, lateRegistration);
            registerSyncedEntries();
        }
    }

    @Override
    public void onRuntimeUnavailable() {
        if (waitingRuntime != null) {
            stopWaiting();
        }
    }

    private void registerSyncedEntries() {
        if (waitingRuntime == null) {
            return;
        }
        List<SewingInsulationEntry> entries = ColdSweatBridge.collectEntries();
        if (!entries.isEmpty()) {
            waitingRuntime.getRecipeManager().addRecipes(TYPE.get(), entries);
            registeredEntries = true;
            stopWaiting();
        }
    }

    private void stopWaiting() {
        waitingRuntime = null;
        NeoForge.EVENT_BUS.unregister(lateRegistration);
    }

    private static boolean available() {
        return ModList.get().isLoaded("cold_sweat");
    }

    private static ItemStack catalyst() {
        return BuiltInRegistries.ITEM.getOptional(SEWING_TABLE_ID)
                .map(ItemStack::new)
                .orElse(ItemStack.EMPTY);
    }

    /** 全部 Cold Sweat 类型集中在嵌套类；Cold Sweat 缺席时本类不会加载。 */
    private static final class ColdSweatBridge {

        private static List<SewingInsulationEntry> collectEntries() {
            var map = ConfigSettings.INSULATION_ITEMS.get();
            if (map == null || map.isEmpty()) {
                return List.of();
            }
            List<ColdSweatSewingJeiFormatting.MaterialSpec> rawSpecs = new ArrayList<>();
            for (var mapEntry : map.asMap().entrySet()) {
                Item item = mapEntry.getKey();
                Collection<InsulatorData> insulators = mapEntry.getValue();
                if (item == null || insulators == null || insulators.isEmpty()) {
                    continue;
                }
                ResourceLocation itemKey = BuiltInRegistries.ITEM.getKey(item);
                if (itemKey == null) {
                    continue;
                }
                ItemStack sample = new ItemStack(item);
                double cold = 0.0D;
                double heat = 0.0D;
                double adaptiveValue = 0.0D;
                double adaptSpeed = 0.0D;
                String hintKey = null;
                String hintLiteral = null;
                for (InsulatorData data : insulators) {
                    if (data == null) {
                        continue;
                    }
                    for (Insulation insul : data.insulation()) {
                        if (insul instanceof StaticInsulation stat) {
                            cold += stat.getCold();
                            heat += stat.getHeat();
                        } else if (insul instanceof AdaptiveInsulation adaptive) {
                            adaptiveValue += adaptive.getInsulation();
                            if (adaptSpeed == 0.0D || adaptive.getSpeed() > adaptSpeed) {
                                adaptSpeed = adaptive.getSpeed();
                            }
                        }
                    }
                    if (hintKey == null && hintLiteral == null && data.hint().isPresent()) {
                        InsulatorData.HintText hint = data.hint().get();
                        hintKey = hint.key().orElse(null);
                        hintLiteral = hint.text().orElse(null);
                    }
                }
                int slotCost = Math.max(1, ItemInsulationManager.getSlotsFilled(sample, insulators));
                // NegatableList#toString 稳定反映 TOML/数据包来源（如 #minecraft:wool），
                // 可将同一标签展开的多色变体自动聚合成单张卡片而不误合并不同来源材料。
                String groupKey = insulators.stream()
                        .filter(d -> d != null && d.item() != null)
                        .map(d -> d.item().toString())
                        .sorted()
                        .collect(Collectors.joining("|"));
                rawSpecs.add(new ColdSweatSewingJeiFormatting.MaterialSpec(
                        itemKey.toString(),
                        groupKey,
                        cold,
                        heat,
                        adaptiveValue,
                        adaptSpeed,
                        slotCost,
                        hintKey,
                        hintLiteral));
            }
            List<ColdSweatSewingJeiFormatting.GroupedMaterial> grouped =
                    ColdSweatSewingJeiFormatting.groupAndSort(rawSpecs);
            List<SewingInsulationEntry> entries = new ArrayList<>(grouped.size());
            for (ColdSweatSewingJeiFormatting.GroupedMaterial spec : grouped) {
                List<ItemStack> stacks = new ArrayList<>(spec.itemIds().size());
                for (String idStr : spec.itemIds()) {
                    ResourceLocation rl = ResourceLocation.tryParse(idStr);
                    if (rl != null) {
                        BuiltInRegistries.ITEM.getOptional(rl).ifPresent(item -> stacks.add(new ItemStack(item)));
                    }
                }
                if (stacks.isEmpty()) {
                    continue;
                }
                ResourceLocation entryId = ResourceLocation.fromNamespaceAndPath(
                        DimBlend.MODID, "cold_sweat_sewing/" + spec.primaryItemId().replace(':', '_'));
                entries.add(new SewingInsulationEntry(entryId, List.copyOf(stacks), spec));
            }
            return List.copyOf(entries);
        }

        private static Optional<int[]> staticArmorSlots() {
            ScalingFormula formula = ConfigSettings.INSULATION_SLOTS.get();
            if (formula instanceof ScalingFormula.Static staticFormula) {
                int head = staticFormula.getSlots(EquipmentSlot.HEAD, ItemStack.EMPTY);
                int chest = staticFormula.getSlots(EquipmentSlot.CHEST, ItemStack.EMPTY);
                int legs = staticFormula.getSlots(EquipmentSlot.LEGS, ItemStack.EMPTY);
                int feet = staticFormula.getSlots(EquipmentSlot.FEET, ItemStack.EMPTY);
                if (head + chest + legs + feet > 0) {
                    return Optional.of(new int[] { head, chest, legs, feet });
                }
            }
            return Optional.empty();
        }
    }

    /** 延迟持有 RecipeType，避免 Cold Sweat 缺席时提前初始化。 */
    private static final class RecipeTypeHolder {
        private static final RecipeType<SewingInsulationEntry> INSTANCE =
                RecipeType.create(DimBlend.MODID, "cold_sweat_sewing", SewingInsulationEntry.class);

        private RecipeType<SewingInsulationEntry> get() {
            return INSTANCE;
        }
    }
}
