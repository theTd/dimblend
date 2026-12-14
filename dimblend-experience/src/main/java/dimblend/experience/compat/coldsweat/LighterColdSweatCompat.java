package dimblend.experience.compat.coldsweat;

import java.util.List;
import java.util.Map;

import com.google.common.collect.Multimap;
import com.mojang.datafixers.util.Either;
import com.momosoftworks.coldsweat.api.event.core.registry.BlockTempRegisterEvent;
import com.momosoftworks.coldsweat.api.event.vanilla.ServerConfigsLoadedEvent;
import com.momosoftworks.coldsweat.api.util.Temperature;
import com.momosoftworks.coldsweat.config.ConfigSettings;
import com.momosoftworks.coldsweat.data.codec.configuration.ItemTempData;
import com.momosoftworks.coldsweat.data.codec.requirement.ItemComponentsRequirement;
import com.momosoftworks.coldsweat.data.codec.requirement.ItemRequirement;
import com.momosoftworks.coldsweat.data.codec.util.AttributeModifierMap;
import com.momosoftworks.coldsweat.data.codec.util.IntegerBounds;
import com.momosoftworks.coldsweat.data.codec.util.NegatableList;
import com.momosoftworks.coldsweat.data.codec.util.ValueGetter;

import dimblend.experience.DimBlend;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 点燃的打火机 = 1 个篝火的体温热源（批次 1214 · M5）。
 *
 * <h2>口径</h2>
 * {@code createdieselgenerators:lighter} 处于 {@code open_ignited} 时，作为
 * {@code ITEM_TEMPERATURES} 条目给持有者叠加 <b>25°F（= 25/45 MC）</b>的 {@code WORLD} 温度：
 * 与 {@code coldsweat/world.toml:244} 的篝火条目
 * {@code ["#minecraft:campfires", 25, 7, "f", 50, "lit=true", " ", 400]} 同基准
 * （温度 25°F 相对换算、体温上限同一份、温度天花板 400°F 绝对换算）。
 * 生效槽位 {@code hand}（{@code SlotType.HAND} 同时覆盖主手与副手），背包/快捷栏内不生效。
 * {@code max_effect} 与温度同值，因此主副手各握一支也只叠加一份篝火：
 * {@code InventoryItemsTempModifier#addItemTemp} 先按 {@code ItemTempData} 实例累计
 * （{@code temperature * stack.getCount()}），再 {@code min(maxEffect, 累计)} 截断；
 * 紧随其后的 {@code minTemp/maxTemp} 截断在 {@code maxEffect} 已等于 25/45 时永远不生效，
 * 只作为「不越过篝火天花板」的兜底（2.4.2 {@code javap -c} 核实两处 clamp 的顺序）。
 *
 * <h2>为什么用组件谓词，而不是 {@code Predicate<ItemStack>}</h2>
 * {@code ITEM_TEMPERATURES} 是 {@code DynamicHolder} 里的 ONE_WAY 同步项：服务端
 * {@code SyncConfigSettingsMessage} → {@code ConfigSettings.encode} → 客户端
 * {@code ConfigSettings.decode} → {@code ItemTempData.CODEC}。而
 * {@code ItemRequirement.CODEC}（2.4.2 {@code javap -p -c}）只编码
 * {@code items/count/durability/enchantments/potion/components}，
 * <b>没有 {@code predicate} 字段</b>——写 lambda 会在同步后静默丢失，客户端退化成
 * 「任何打火机（含未点燃、已关盖）都发热」。这里改用 SNBT 形式的 {@code components} 谓词，
 * 与玩家在 {@code coldsweat/item.toml} 手写
 * {@code ['<item>', 0.025, 'hand', 'world', '{...}', 999, true]} 的写法完全同源，可被 codec 原样带走。
 *
 * <p>组件 id 与取值来自 CDG 1.3.15：{@code CDGDataComponents.LIGHTER_STATE} 注册名为
 * {@code createdieselgenerators:lighter_state}，{@code LighterState.CODEC} 是
 * {@code StringRepresentable.fromValues(...)}，序列化名由 {@code Lang.asId(name())} 产
 * 生，故 {@code OPEN_IGNITED → "open_ignited"}（{@code javap -c} 核实
 * {@code getSerializedName()} 走 {@code Lang.asId}）。</p>
 *
 * <h2>为什么必须在服务端启动后再补一次</h2>
 * Cold Sweat 在 {@code ServerConfigsLoadedEvent}（由 {@code MixinPreServerLoad} 注入
 * {@code ServerLifecycleHooks.handleServerAboutToStart} 头部广播）里跑
 * {@code ConfigLoadingHandler.loadConfigs}：先 {@code ConfigSettings.clear()} →
 * 每个 holder {@code reset()} → {@code value = valueCreator.get()}（{@code javap -c} 核实，
 * 对 {@code ITEM_TEMPERATURES} 就是换成一个全新的空 {@code RegistryMultiMap}），
 * 再 {@code ConfigSettings.load(registryAccess, false)} 只重灌 TOML/JSON。
 * 也就是说<b>任何早于服务端启动的注入都会被清掉</b>（这也是 common setup 那次注入存在的意义：
 * 只兜住「启动前就有人查表」的窗口）。因此这里在
 * {@code ServerConfigsLoadedEvent} 上以 {@code LOWEST} 优先级再补一次——它晚于 Cold Sweat 自己的
 * {@code HIGHEST} 处理器（{@code ConfigLoadingHandler#loadConfigsEvent}），也早于同一 tick 尾部
 * {@code TaskScheduler} 派发的配置同步包（{@code scheduleServer(..., 1)}），
 * 客户端因此能拿到同一条条目。
 *
 * <h2>为什么还要挂 {@code BlockTempRegisterEvent}（P1-3）</h2>
 * {@code /coldsweat reload} 走的是另一条入口：{@code ColdSweatCommand#executeReloadConfigs} 直接调
 * {@code ConfigLoadingHandler.loadConfigs(RegistryAccess)}，<b>根本不发</b>
 * {@code ServerConfigsLoadedEvent}。2.4.2 的 {@code loadConfigs} 字节码顺序是
 * {@code ConfigSettings.clear()}（offset 0）→ {@code logAndAddRegistries}(58) →
 * {@code ConfigSettings.load}(73) → {@code TempModifierInit.buildBlockRegistries}(89) →
 * {@code TaskScheduler.scheduleServer(syncConfigs, 1)}(99)；而 {@code buildBlockRegistries} 会在
 * {@code NeoForge.EVENT_BUS} 上投递 {@link BlockTempRegisterEvent}（{@code javap -c} 核实：
 * {@code NeoForge.EVENT_BUS.post(new BlockTempRegisterEvent())}）。挂在这个事件上的 {@code LOWEST}
 * 处理器正好落在 89 之后、99 之前：{@code clear() + load()} 已经跑完，同步包还没发，于是
 * {@code /coldsweat reload} 既能把打火机补回去，也能让它随这一次同步到达所有客户端。
 * 四条注入路径（common setup / 服务端启动 / {@code /coldsweat reload} / {@code ModConfigEvent}）
 * 互为兜底，任何一条单独失效都不会让条目丢失。
 *
 * <p>加性注入：{@code containsKey(lighter)} 为真就整条跳过——既不覆盖玩家在
 * {@code coldsweat/item.toml} 或数据包里给打火机写的条目，也不写任何文件；
 * 同时这个判断让上面四条路径天然幂等。</p>
 *
 * <p>全程 {@code cold_sweat + createdieselgenerators} 双门禁；Cold Sweat 缺席时该类只会在
 * {@code DimBlend} 的 cold_sweat 守卫内被调用，不会加载。</p>
 */
public final class LighterColdSweatCompat {

    /** 打火机物品 id（CDG 1.3.15 {@code CDGItems.LIGHTER}）。 */
    public static final String LIGHTER_ID = "createdieselgenerators:lighter";

    /** 打火机状态数据组件 id（{@code CDGDataComponents.LIGHTER_STATE}）。 */
    public static final String LIGHTER_STATE_COMPONENT = "createdieselgenerators:lighter_state";

    /** {@code LighterState.OPEN_IGNITED} 的序列化名。 */
    public static final String OPEN_IGNITED_VALUE = "open_ignited";

    /** 组件谓词 SNBT：可被 {@code ItemComponentsRequirement#parse} 解析，也可原样写进 item.toml。 */
    public static final String LIGHTER_LIT_COMPONENTS =
            "{'" + LIGHTER_STATE_COMPONENT + "':'" + OPEN_IGNITED_VALUE + "'}";

    /** 篝火条目的体温（world.toml:244 第二个元素，单位 °F，相对换算）。 */
    public static final double CAMPFIRE_TEMPERATURE_F = 25.0;

    /** 篝火条目的温度天花板（同一行末位元素，单位 °F，绝对换算）。 */
    public static final double CAMPFIRE_MAX_TEMP_F = 400.0;

    /** 一支点燃打火机的体温增量（MC 单位）：25/45。 */
    public static final double CAMPFIRE_HEAT_MC =
            ColdSweatHeatSources.fahrenheitToMc(CAMPFIRE_TEMPERATURE_F, false);

    /** 同一 {@code ItemTempData} 实例的体温累计上限：一整份篝火。 */
    public static final double MAX_EFFECT_MC = CAMPFIRE_HEAT_MC;

    /**
     * 体温上限（MC 单位）：与篝火同为 400°F 绝对，(400−32)/45。
     *
     * <p>{@code InventoryItemsTempModifier#addItemTemp}（2.4.2 {@code javap -c} 核实 offset 40-100）
     * 的顺序是：先按 {@code ItemTempData} 实例累计（{@code temperature * stack.getCount()}）→
     * {@code min(maxEffect, 累计)} → 最后 {@code CSMath.clamp(累计, minTemp, maxTemp)}。
     * 我们的 {@code maxEffect} 恒等于一份篝火的 {@code 25/45} MC，所以第二道 clamp 在这里永远不收紧
     * 数值（主副手各一支也只叠出一份篝火）；它保留的意义只是"不越过篝火天花板"的兜底：
     * {@code maxTemp = (400-32)/45} 与 {@code world.toml} 篝火行的 400°F 绝对换算对齐，
     * {@code minTemp} 保持 −∞ 与原版 {@code ItemTempData#fromToml} 的缺省一致。
     */
    public static final double MAX_TEMP_MC =
            ColdSweatHeatSources.fahrenheitToMc(CAMPFIRE_MAX_TEMP_F, true);

    /** 体温下限：不设（与 {@code ItemTempData#fromToml} 的缺省一致）。 */
    public static final double MIN_TEMP_MC = Double.NEGATIVE_INFINITY;

    /** 生效槽位（{@code ItemTempData.SlotType.HAND}，主手 + 副手）。 */
    public static final String SLOT_NAME = "hand";

    /** 作用温度层（篝火对方块热源同样落在 {@code WORLD}）。 */
    public static final String TRAIT_NAME = "world";

    private static final String COLD_SWEAT = "cold_sweat";
    private static final String LIGHTER_MOD = "createdieselgenerators";

    /** 延迟解析，避免仅读取常量时触发整套 Minecraft 类初始化（也便于无服单测）。 */
    private static ResourceLocation lighterResource() {
        return ResourceLocation.parse(LIGHTER_ID);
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
        // 服务端启动时 Cold Sweat 会 clear() 全部 holder，这里必须排在他 HIGHEST 的处理器之后。
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ServerConfigsLoadedEvent.class,
                LighterColdSweatCompat::onServerConfigsLoaded);
        // /coldsweat reload 不发 ServerConfigsLoadedEvent，但 loadConfigs 在 clear()+load() 之后、
        // 配置同步包发出之前会 post 这个事件；挂在它上面才盖得住重载那条路径。
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, BlockTempRegisterEvent.class,
                LighterColdSweatCompat::onBlockTempRegister);
        modBus.addListener(LighterColdSweatCompat::onCommonSetup);
        ModList.get().getModContainerById(COLD_SWEAT).ifPresent(container -> {
            IEventBus csBus = container.getEventBus();
            if (csBus != null) {
                csBus.addListener(EventPriority.LOWEST, ModConfigEvent.Loading.class,
                        LighterColdSweatCompat::onColdSweatConfig);
                csBus.addListener(EventPriority.LOWEST, ModConfigEvent.Reloading.class,
                        LighterColdSweatCompat::onColdSweatConfig);
            }
        });
        inject();
    }

    private static boolean available() {
        return ModList.get().isLoaded(COLD_SWEAT) && ModList.get().isLoaded(LIGHTER_MOD);
    }

    private static void onServerConfigsLoaded(ServerConfigsLoadedEvent event) {
        inject();
    }

    /** {@code /coldsweat reload} 路径：{@code loadConfigs} 在清表+重灌之后、同步之前 post。 */
    private static void onBlockTempRegister(BlockTempRegisterEvent event) {
        inject();
    }

    private static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(LighterColdSweatCompat::inject);
    }

    private static void onColdSweatConfig(ModConfigEvent event) {
        if (COLD_SWEAT.equals(event.getConfig().getModId())) {
            inject();
        }
    }

    /** 幂等把点燃的打火机塞进 {@code ITEM_TEMPERATURES}；holder 未就绪时静默跳过。 */
    public static boolean inject() {
        if (!available()) {
            return false;
        }
        try {
            return injectIntoTemperatures();
        } catch (RuntimeException coldSweatNotReady) {
            // 配置 spec / holder 还没填过（或正处于重载中间态）：静默跳过，
            // FMLCommonSetupEvent / ServerConfigsLoadedEvent / BlockTempRegisterEvent 会再来一次。
            // 这里绝不能把启动带崩。
            return false;
        }
    }

    private static boolean injectIntoTemperatures() {
        ResourceLocation lighterId = lighterResource();
        if (!BuiltInRegistries.ITEM.containsKey(lighterId)) {
            return false;
        }
        Item lighter = BuiltInRegistries.ITEM.get(lighterId);
        if (lighter == null) {
            return false;
        }
        Multimap<Item, ItemTempData> itemTemps = ConfigSettings.ITEM_TEMPERATURES.get();
        if (itemTemps == null) {
            return false;
        }
        // 加性注入：玩家在 item.toml / 数据包里给打火机配过的条目一律优先，绝不覆盖；
        // 同一条判断也让四条注入路径（common setup / 服务端启动 / /coldsweat reload / ModConfig）幂等。
        if (itemTemps.containsKey(lighter)) {
            return false;
        }
        if (!itemTemps.put(lighter, createLighterTemperatures(lighter))) {
            return false;
        }
        DimBlend.LOGGER.info("[coldsweat] 点燃的打火机已登记为体温热源：{} {} MC（= 1 个篝火，槽位 {} / 层 {}）",
                LIGHTER_ID, CAMPFIRE_HEAT_MC, SLOT_NAME, TRAIT_NAME);
        return true;
    }

    /**
     * 构造这一条 {@code ItemTempData}。
     *
     * <p>不用 {@code ItemTempData.fromToml}：2.4.2 的 {@code fromToml}（{@code javap -c} 核实）
     * 只认 {@code [item, temp, slots, trait, components, maxEffect, hideIfUnmet]} 七个下标，
     * {@code maxTemp} 被<b>硬编码</b>成 {@code ValueGetter.constant(+∞)}、{@code minTemp} 成
     * {@code −∞}，表达不了「400°F 天花板」。故这里直接走 11 参构造器（12 参那个只是多一个
     * {@code required_mods}，我们的模组在场性由 {@link #available()} 保证）。</p>
     */
    static ItemTempData createLighterTemperatures(Item lighter) {
        ItemRequirement litLighter = new ItemRequirement(
                new NegatableList<>(Either.<TagKey<Item>, Item>right(lighter)),
                ItemComponentsRequirement.parse(LIGHTER_LIT_COMPONENTS));
        return new ItemTempData(
                new NegatableList<>(litLighter),
                List.of(Either.<IntegerBounds, ItemTempData.SlotType>right(ItemTempData.SlotType.HAND)),
                ValueGetter.constant(CAMPFIRE_HEAT_MC),
                Temperature.Trait.WORLD,
                ValueGetter.constant(MAX_EFFECT_MC),
                ValueGetter.constant(MAX_TEMP_MC),
                ValueGetter.constant(MIN_TEMP_MC),
                new NegatableList<>(),
                new AttributeModifierMap(),
                Map.of(),
                ValueGetter.constant(Boolean.TRUE));
    }

    private LighterColdSweatCompat() {
    }
}
