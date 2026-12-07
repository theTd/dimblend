package dimblend.experience.compat.coldsweat;

import java.util.List;

import com.google.common.collect.Multimap;
import com.momosoftworks.coldsweat.api.event.core.registry.BlockTempRegisterEvent;
import com.momosoftworks.coldsweat.config.ConfigSettings;
import com.momosoftworks.coldsweat.data.codec.configuration.FuelData;

import dimblend.experience.compat.coldsweat.ColdSweatHeatSources.HeatProfile;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 脆冰 {@code dimblend_blocks:fragile_ice} 的 Cold Sweat 2.4.2 数据（批次 1207 条目 7c）。
 *
 * <h2>温度</h2>
 * 与 {@code world.toml} 自然冰条目 {@code ["minecraft:ice", -10, 4, "f", 24, "", "", 33]}
 * 同口径：温度 -10°F（非绝对 → -10/45 MC）、range 4、effect ±24°F（±24/45）、
 * 生效温度下限 33°F（绝对 → 1/45）、无上限。2.4.2 的 8 参 {@code BlockTemp} 构造顺序是
 * {@code (minEffect, maxEffect, minTemperature, maxTemperature, range, fade, logarithmic, blocks...)}
 * （{@code javap -c} 按 putfield 顺序核实），不要照 2.4.3 源码的 maxEffect 前置版本。
 *
 * <p>用 {@code registerFirst}：脆冰在 {@code #minecraft:ice} 标签里，Cold Sweat 会先按标签
 * 注册一份 -6°F 的通用冰条目；{@code BlockTempModifier} 命中首个非零条目即停，
 * 只有插到下标 0 才能保证这里 -10°F 精确值赢。</p>
 *
 * <h2>燃料</h2>
 * 与 TOML 同入口 {@link FuelData#fromToml(List, FuelData.FuelType)} 幂等加性注入：
 * Icebox 250 tick、Hearth -250 tick。绝不覆盖玩家在 {@code coldsweat/item.toml} 里
 * 已配置的同物品条目，也不写文件。</p>
 *
 * <p>全程双门禁 {@code cold_sweat + dimblend_blocks}；Cold Sweat 缺席时该类只会在
 * {@code DimBlend} 的冷 Sweat 守卫内被调用，不会加载。</p>
 */
public final class FragileIceColdSweatCompat {

    public static final String FRAGILE_ICE_ID = "dimblend_blocks:fragile_ice";
    public static final int ICEBOX_FUEL_TICKS = 250;
    public static final int HEARTH_FUEL_TICKS = -250;

    public static final HeatProfile COOLING = new HeatProfile(
            ColdSweatHeatSources.fahrenheitToMc(-10.0, false),
            4.0,
            -ColdSweatHeatSources.fahrenheitToMc(24.0, false),
            ColdSweatHeatSources.fahrenheitToMc(24.0, false),
            ColdSweatHeatSources.fahrenheitToMc(33.0, true),
            Double.POSITIVE_INFINITY,
            true,
            false);

    private static final String COLD_SWEAT = "cold_sweat";
    private static final String BLOCKS_MOD = "dimblend_blocks";

    /** 延迟解析，避免仅读取 {@link #COOLING}/燃料常量时触发整套 Minecraft 类初始化（也便于无服单测）。 */
    private static ResourceLocation fragileIceResource() {
        return ResourceLocation.parse(FRAGILE_ICE_ID);
    }

    /**
     * 由 {@code DimBlend} 构造期调用（必须包在 {@code cold_sweat} 在场的守卫里）。
     *
     * @param modBus 本模组的 mod 事件总线，用来挂 {@code FMLCommonSetupEvent}
     */
    public static void register(IEventBus modBus) {
        if (!available()) {
            return;
        }
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, FragileIceColdSweatCompat::onBlockTempRegister);
        modBus.addListener(FragileIceColdSweatCompat::onCommonSetup);
        ModList.get().getModContainerById(COLD_SWEAT).ifPresent(container -> {
            IEventBus csBus = container.getEventBus();
            if (csBus != null) {
                csBus.addListener(EventPriority.LOWEST, ModConfigEvent.Loading.class,
                        FragileIceColdSweatCompat::onColdSweatConfig);
                csBus.addListener(EventPriority.LOWEST, ModConfigEvent.Reloading.class,
                        FragileIceColdSweatCompat::onColdSweatConfig);
            }
        });
        injectFuel();
    }

    private static boolean available() {
        return ModList.get().isLoaded(COLD_SWEAT) && ModList.get().isLoaded(BLOCKS_MOD);
    }

    private static void onBlockTempRegister(BlockTempRegisterEvent event) {
        ResourceLocation fragileIceId = fragileIceResource();
        if (!available() || !BuiltInRegistries.BLOCK.containsKey(fragileIceId)) {
            return;
        }
        Block fragileIce = BuiltInRegistries.BLOCK.get(fragileIceId);
        if (fragileIce == null) {
            return;
        }
        event.registerFirst(ColdSweatHeatBlockTemps.ambient(COOLING, fragileIce));
    }

    private static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(FragileIceColdSweatCompat::injectFuel);
    }

    private static void onColdSweatConfig(ModConfigEvent event) {
        if (COLD_SWEAT.equals(event.getConfig().getModId())) {
            injectFuel();
        }
    }

    /** 幂等把脆冰塞进 Icebox / Hearth 燃料表；holder 未就绪时静默跳过。 */
    public static boolean injectFuel() {
        if (!available()) {
            return false;
        }
        try {
            return injectFuelIntoHolders();
        } catch (RuntimeException coldSweatNotReady) {
            return false;
        }
    }

    private static boolean injectFuelIntoHolders() {
        ResourceLocation fragileIceId = fragileIceResource();
        if (!BuiltInRegistries.ITEM.containsKey(fragileIceId)) {
            return false;
        }
        Item fragileIce = BuiltInRegistries.ITEM.get(fragileIceId);
        if (fragileIce == null) {
            return false;
        }
        boolean changed = false;
        changed |= putIfAbsent(ConfigSettings.ICEBOX_FUEL.get(), fragileIce,
                FuelData.fromToml(List.of(FRAGILE_ICE_ID, ICEBOX_FUEL_TICKS), FuelData.FuelType.ICEBOX));
        changed |= putIfAbsent(ConfigSettings.HEARTH_FUEL.get(), fragileIce,
                FuelData.fromToml(List.of(FRAGILE_ICE_ID, HEARTH_FUEL_TICKS), FuelData.FuelType.HEARTH));
        return changed;
    }

    private static boolean putIfAbsent(Multimap<Item, FuelData> fuels, Item item, FuelData data) {
        if (fuels == null || item == null || data == null || fuels.containsKey(item)) {
            return false;
        }
        fuels.put(item, data);
        return true;
    }

    private FragileIceColdSweatCompat() {
    }
}
