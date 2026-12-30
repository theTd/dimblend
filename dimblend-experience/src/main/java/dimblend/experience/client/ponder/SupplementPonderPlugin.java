package dimblend.experience.client.ponder;

import com.simibubi.create.infrastructure.ponder.AllCreatePonderTags;
import dimblend.experience.DimBlend;
import java.util.List;
import java.util.stream.Stream;
import net.createmod.ponder.foundation.PonderIndex;
import net.createmod.ponder.api.registration.MultiTagBuilder;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.registration.PonderTagRegistrationHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

/**
 * 本模组的思索场景（过滤器框架、自动车钩、列车探照灯、观察者烈焰人，以及对柴油引擎、便携式引擎、蒸汽引擎、
 * 电动马达、分液池、蒸汽笛既有思索的更新），以及
 * 显示连接器思索的"数据来源"条目：把保险库类方块补进 {@link AllCreatePonderTags#DISPLAY_SOURCES}，
 * 并把只在 Create + Simurail 时才有内容的条目改成按各自 mod 在场性判断。
 *
 * <p>本插件只在客户端、且 Create 在场时注册（见 {@code DimBlendClient}）。条目一律写成物品/方块
 * 注册名：Ponder 的 {@code PonderTagScreen} 用 {@code RegisteredObjectsHelper#getItemOrBlock} 解析，
 * 解析不到就静默过滤，所以缺席的 addon 既不会崩也不会留空图标。
 * 场景的结构文件含第三方方块，因此只在对应 mod 在场时注册。</p>
 */
public final class SupplementPonderPlugin implements PonderPlugin {
    /**
     * 观察者烈焰人没有物品形态，它的场景另挂在烈焰人燃烧室上（追加，不影响 Create 自带的那几幕）。
     * 改成 {@code false} 就只留在列车探照灯条目下。
     */
    static final boolean REGISTER_OBSERVER_BLAZE_ON_BURNER = true;
    /**
     * 上游小型柴油引擎的"红石可停机"与电动马达的"无需红石"两幕在本模组下已不成立：为 {@code true} 时移除并换成
     * 本模组的基础幕；为 {@code false} 时保留上游原样，也不注册替换幕。
     */
    static final boolean REPLACE_STALE_UPSTREAM_SCENES = true;
    /**
     * 分液池除农耕一幕外，再追加列车潮涌核心供水一幕（{@code item_drain_conduit}）。该玩法只在 Sable 载具上成立，
     * 因此只在 Sable 在场时注册；改成 {@code false} 就只留农耕一幕。
     */
    static final boolean INCLUDE_ITEM_DRAIN_CONDUIT = true;
    /**
     * 抽油机新变化思索（2 幕）默认挂接在全套抽油机部件（油泵 / 轴承 / 曲柄 / 驴头 / 抽油管道）上；
     * 改成 {@code false} 时仅挂接在油泵与抽油管道上。
     */
    static final boolean REGISTER_PUMPJACK_SCENES_ON_ALL_PARTS = true;

    private static final ResourceLocation FILTER_FRAME =
            ResourceLocation.fromNamespaceAndPath("yet_another_thirst", "filter_frame");
    private static final ResourceLocation COUPLER =
            ResourceLocation.fromNamespaceAndPath("simurail", "automatic_coupler");
    private static final ResourceLocation BLAZE_BURNER =
            ResourceLocation.fromNamespaceAndPath("create", "blaze_burner");
    private static final ResourceLocation DIESEL_ENGINE =
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "diesel_engine");
    private static final List<ResourceLocation> DIESEL_ENGINES = List.of(DIESEL_ENGINE,
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "large_diesel_engine"),
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "huge_diesel_engine"));
    private static final ResourceLocation PUMPJACK_HOLE =
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "pumpjack_hole");
    private static final List<ResourceLocation> PUMPJACK_EXTRA_PARTS = List.of(
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "pumpjack_bearing"),
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "pumpjack_crank"),
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "pumpjack_head"));
    private static final ResourceLocation OIL_PIPE =
            ResourceLocation.fromNamespaceAndPath("dimblend_blocks", "oil_pipe");
    private static final List<ResourceLocation> PORTABLE_ENGINES =
            Stream.of("black", "blue", "brown", "cyan", "gray", "green", "light_blue", "light_gray",
                            "lime", "magenta", "orange", "pink", "purple", "red", "white", "yellow")
                    .map(colour -> ResourceLocation.fromNamespaceAndPath("simulated", colour + "_portable_engine"))
                    .toList();
    private static final ResourceLocation STEAM_ENGINE =
            ResourceLocation.fromNamespaceAndPath("create", "steam_engine");
    private static final ResourceLocation ELECTRIC_MOTOR =
            ResourceLocation.fromNamespaceAndPath("createaddition", "electric_motor");
    private static final ResourceLocation ALTERNATOR =
            ResourceLocation.fromNamespaceAndPath("createaddition", "alternator");
    private static final ResourceLocation ITEM_DRAIN =
            ResourceLocation.fromNamespaceAndPath("create", "item_drain");
    private static final ResourceLocation STEAM_WHISTLE =
            ResourceLocation.fromNamespaceAndPath("create", "steam_whistle");
    private static final ResourceLocation CLUTCH =
            ResourceLocation.fromNamespaceAndPath("create", "clutch");
    private static final ResourceLocation SHAFT =
            ResourceLocation.fromNamespaceAndPath("create", "shaft");
    private static final ResourceLocation COGWHEEL =
            ResourceLocation.fromNamespaceAndPath("create", "cogwheel");
    private static final ResourceLocation LARGE_COGWHEEL =
            ResourceLocation.fromNamespaceAndPath("create", "large_cogwheel");
    private static final ResourceLocation THERMOLITH =
            ResourceLocation.fromNamespaceAndPath("cold_sweat", "thermolith");
    private static final ResourceLocation BOILER =
            ResourceLocation.fromNamespaceAndPath("cold_sweat", "boiler");
    private static final ResourceLocation ICEBOX =
            ResourceLocation.fromNamespaceAndPath("cold_sweat", "icebox");
    private static final ResourceLocation SMOKESTACK =
            ResourceLocation.fromNamespaceAndPath("cold_sweat", "smokestack");
    private static final ResourceLocation CORAL_GENERATOR =
            ResourceLocation.fromNamespaceAndPath("createpropulsion", "coral_generator");
    private static final ResourceLocation JUKEBOX =
            ResourceLocation.fromNamespaceAndPath("minecraft", "jukebox");
    private static final ResourceLocation CRYSTALBORN_CATALYST =
            ResourceLocation.fromNamespaceAndPath("eternal_starlight", "crystalborn_catalyst");
    private static final List<ResourceLocation> SCULK_TRANSMITTERS =
            Stream.concat(
                            Stream.of("sculk_transmitter"),
                            Stream.of("black", "blue", "brown", "cyan", "gray", "green", "light_blue", "light_gray",
                                            "lime", "magenta", "orange", "pink", "purple", "red", "white", "yellow")
                                    .map(colour -> colour + "_sculk_transmitter"))
                    .map(name -> ResourceLocation.fromNamespaceAndPath("deeperdarker", name))
                    .toList();
    private static final List<ResourceLocation> FRONTLIGHTS =
            Stream.of("andesite", "brass", "copper", "gold", "industrial", "iron", "netherite", "zinc")
                    .map(metal -> ResourceLocation.fromNamespaceAndPath("dndecor", metal + "_frontlight"))
                    .toList();

    @Override
    public String getModId() {
        return DimBlend.MODID;
    }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        if (ModList.get().isLoaded("yet_another_thirst")) {
            helper.addStoryBoard(FILTER_FRAME, "water/filter_frame", FilterFrameScenes::filterFrame);
        }
        if (ModList.get().isLoaded("simurail")) {
            helper.addStoryBoard(COUPLER, "train/coupler_connect", CouplerScenes::connect);
            helper.addStoryBoard(COUPLER, "train/coupler_release", CouplerScenes::release);
        }
        // 探照灯只在 Sable 载具上工作；观察者烈焰人方块也只在 Sable 在场时注册（见 DimBlend）
        if (ModList.get().isLoaded("dndecor") && ModList.get().isLoaded("sable")) {
            for (ResourceLocation frontlight : FRONTLIGHTS) {
                helper.addStoryBoard(frontlight, "train/searchlight", SearchlightScenes::searchlight);
                helper.addStoryBoard(frontlight, "train/observer_blaze", SearchlightScenes::observerBlaze);
            }
            if (REGISTER_OBSERVER_BLAZE_ON_BURNER) {
                helper.addStoryBoard(BLAZE_BURNER, "train/observer_blaze", SearchlightScenes::observerBlaze);
            }
        }
        if (ModList.get().isLoaded("createdieselgenerators")) {
            if (REPLACE_STALE_UPSTREAM_SCENES) {
                removeUpstreamScene(DIESEL_ENGINE, DIESEL_ENGINE);
                helper.addStoryBoard(DIESEL_ENGINE, "engine/diesel_engine_basics", DieselEngineScenes::basics);
            }
            for (ResourceLocation diesel : DIESEL_ENGINES) {
                helper.addStoryBoard(diesel, "engine/diesel_running", DieselEngineScenes::running);
                helper.addStoryBoard(diesel, "engine/diesel_overload", DieselEngineScenes::overload);
            }
            helper.addStoryBoard(PUMPJACK_HOLE, "oil/pumpjack_fracturing", PumpjackScenes::fracturing);
            helper.addStoryBoard(PUMPJACK_HOLE, "oil/pumpjack_anchoring", PumpjackScenes::anchoring);
            if (REGISTER_PUMPJACK_SCENES_ON_ALL_PARTS) {
                for (ResourceLocation pumpjackPart : PUMPJACK_EXTRA_PARTS) {
                    helper.addStoryBoard(pumpjackPart, "oil/pumpjack_fracturing", PumpjackScenes::fracturing);
                    helper.addStoryBoard(pumpjackPart, "oil/pumpjack_anchoring", PumpjackScenes::anchoring);
                }
            }
        }
        if (ModList.get().isLoaded("createdieselgenerators") && ModList.get().isLoaded("dimblend_blocks")) {
            helper.addStoryBoard(OIL_PIPE, "oil/pumpjack_fracturing", PumpjackScenes::fracturing);
            helper.addStoryBoard(OIL_PIPE, "oil/pumpjack_anchoring", PumpjackScenes::anchoring);
        }
        // 2026-12-28 起 simulated 自带的 portable_engine 旧幕由 PonderIndexPortableEngineCleanupMixin 在注册末尾摘掉，
        // 本幕成为 16 色便携式引擎的唯一思索；场景里还有物理转向架（不再需要 orderAfter 指向被删的上游幕）
        if (ModList.get().isLoaded("simulated") && ModList.get().isLoaded("simurail")) {
            for (ResourceLocation portable : PORTABLE_ENGINES) {
                helper.addStoryBoard(portable, "engine/portable_engine_limit", PortableEngineScenes::limit);
            }
        }
        if (ModList.get().isLoaded("createlowheated")) {
            helper.addStoryBoard(STEAM_ENGINE, "steam/steam_engine_basic_burner", SteamEngineScenes::basicBurner);
        }
        if (ModList.get().isLoaded("create")) {
            helper.addStoryBoard(STEAM_ENGINE, "steam/steam_engine_overload", SteamEngineScenes::overload);
            helper.addStoryBoard(ITEM_DRAIN, "water/item_drain_farming", ItemDrainScenes::farming);
            // 2026-12-28：离合器的转速匹配耦合（仅 create:clutch，反向离合器不做）
            helper.addStoryBoard(CLUTCH, "kinetics/clutch_coupling", ClutchScenes::coupling);
            // 2026-12-30：DimBlend 机械动力停机编辑规则 + 仪表盘单端半轴（追加在传动杆/齿轮/大齿轮末尾）
            helper.addStoryBoard(SHAFT, "kinetics/kinetic_safety_rules", KineticRulesScenes::safetyRules);
            helper.addStoryBoard(COGWHEEL, "kinetics/kinetic_safety_rules", KineticRulesScenes::safetyRules);
            helper.addStoryBoard(LARGE_COGWHEEL, "kinetics/kinetic_safety_rules", KineticRulesScenes::safetyRules);
        }
        if (ModList.get().isLoaded("create") && ModList.get().isLoaded("sable")) {
            if (INCLUDE_ITEM_DRAIN_CONDUIT) {
                helper.addStoryBoard(ITEM_DRAIN, "water/item_drain_conduit", ItemDrainScenes::conduit);
            }
        }
        if (ModList.get().isLoaded("createaddition")) {
            if (REPLACE_STALE_UPSTREAM_SCENES) {
                // 只移除基础幕；装了 ComputerCraft 时上游的 cc_electric_motor 保留
                removeUpstreamScene(ELECTRIC_MOTOR, ELECTRIC_MOTOR);
                helper.addStoryBoard(ELECTRIC_MOTOR, "motor/electric_motor_basics", ElectricMotorScenes::basics);
            }
            helper.addStoryBoard(ELECTRIC_MOTOR, "motor/electric_motor_overload", ElectricMotorScenes::overload);
            // 2026-12-28（Item 8）：交流发电机面朝下贴在物理转向架上的再生制动（附带黄铜套环）
            helper.addStoryBoard(ALTERNATOR, "motor/alternator_regen", AlternatorScenes::alternatorRegen);
        }
        // 场景里会把相邻引擎依次换成柴油引擎与电动马达
        if (ModList.get().isLoaded("createdieselgenerators") && ModList.get().isLoaded("createaddition")) {
            helper.addStoryBoard(STEAM_WHISTLE, "train/steam_whistle_train_horn", SteamWhistleScenes::trainHorn);
        }
        // 2026-12-28：燃料电池（createpropulsion:coral_generator）重做思索
        if (ModList.get().isLoaded("createpropulsion")) {
            helper.addStoryBoard(CORAL_GENERATOR, "engine/fuel_cell", FuelCellScenes::fuelCell);
        }
        // 批次 1229 N4：唱片机电台思索
        if (ModList.get().isLoaded("dimblend_radio")) {
            helper.addStoryBoard(JUKEBOX, "radio/jukebox_radio", JukeboxRadioScenes::radio);
        }
        // 批次 1229 N4：晶生催化器思索
        if (ModList.get().isLoaded("eternal_starlight")) {
            helper.addStoryBoard(CRYSTALBORN_CATALYST, "starlight/crystalborn_catalyst", CrystalbornCatalystScenes::catalyst);
        }
        // 批次 1229 N11：幽匿传讯器思索（全部 17 种颜色）
        if (ModList.get().isLoaded("deeperdarker") && ModList.get().isLoaded("sable") && ModList.get().isLoaded("simurail")) {
            for (ResourceLocation transmitter : SCULK_TRANSMITTERS) {
                helper.addStoryBoard(transmitter, "sculk/sculk_transmitter", SculkTransmitterScenes::transmitter);
            }
        }
        // 批次 1230b：温石模式与红石抑制思索
        if (ModList.get().isLoaded("cold_sweat")) {
            helper.addStoryBoard(THERMOLITH, "coldsweat/thermolith_modes", ThermolithScenes::modes);
        }
        // 批次 1230b：列车集中供暖/冷气（强加载 Sable 专属），锅炉 / 冷冻盒 / 烟囱均可查看
        if (ModList.get().isLoaded("cold_sweat") && ModList.get().isLoaded("create") && ModList.get().isLoaded("sable") && ModList.get().isLoaded("createfirefightingadd") && ModList.get().isLoaded("dimblend_blocks")) {
            helper.addStoryBoard(BOILER, "coldsweat/train_central_hvac", TrainHvacScenes::centralHvac);
            helper.addStoryBoard(ICEBOX, "coldsweat/train_central_hvac", TrainHvacScenes::centralHvac);
            helper.addStoryBoard(SMOKESTACK, "coldsweat/train_central_hvac", TrainHvacScenes::centralHvac);
        }
    }

    /**
     * 按"条目 + 结构路径"移除上游的一幕。上游两个插件按 modid 都排在本插件之前，此时已注册完毕。
     * 移除后必须立刻补上替换幕：条目下一幕不剩时，simulated 对思索注册表的 Mixin 会取空列表的首项而崩溃。
     */
    private static void removeUpstreamScene(ResourceLocation component, ResourceLocation schematic) {
        PonderIndex.getSceneAccess().getRegisteredEntries().removeIf(entry ->
                entry.getKey().equals(component) && entry.getValue().getSchematicLocation().equals(schematic));
    }

    @Override
    public void registerTags(PonderTagRegistrationHelper<ResourceLocation> helper) {
        MultiTagBuilder.Tag<ResourceLocation> sources = helper.addToTag(AllCreatePonderTags.DISPLAY_SOURCES);
        // 物品保险库：本模组给它补上了"读取存量-计位/计件"来源
        sources.add(ResourceLocation.fromNamespaceAndPath("create", "item_vault"));
        if (ModList.get().isLoaded("create_connected")) {
            // 纵向物品保险库
            sources.add(ResourceLocation.fromNamespaceAndPath("create_connected", "item_silo"));
        }
        if (ModList.get().isLoaded("dndecor")) {
            // 集装箱（未染色那一种；染色变种由同一条目代表）
            sources.add(ResourceLocation.fromNamespaceAndPath("dndecor", "container"));
        }
        if (ModList.get().isLoaded("simurail")) {
            sources.add(ResourceLocation.fromNamespaceAndPath("simurail", "physics_bogey"));
        }
    }
}
