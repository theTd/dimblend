package dimblend.experience.gametest;

import com.jesz.createdieselgenerators.CDGDataComponents;
import com.jesz.createdieselgenerators.CDGItems;
import com.jesz.createdieselgenerators.content.tools.lighter.LighterState;
import com.momosoftworks.coldsweat.api.registry.BlockTempRegistry;
import com.momosoftworks.coldsweat.api.temperature.block_temp.BlockTemp;
import com.momosoftworks.coldsweat.api.util.Temperature;
import com.momosoftworks.coldsweat.config.ConfigSettings;
import com.momosoftworks.coldsweat.data.codec.configuration.ItemTempData;
import dimblend.experience.DimBlend;
import dimblend.experience.compat.coldsweat.LighterColdSweatCompat;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@PrefixGameTestTemplate(false)
public final class Batch1207ColdSweatGameTests {
    @GameTest(template = "empty", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "batch_1207")
    public static void fragileIceHasColdSweatCoolingAndFuels(GameTestHelper helper) {
        ResourceLocation iceId = ResourceLocation.parse("dimblend_blocks:fragile_ice");
        var ice = BuiltInRegistries.BLOCK.getOptional(iceId).orElseThrow();
        var state = ice.defaultBlockState();
        var stack = new ItemStack(ice);

        helper.assertTrue(ConfigSettings.USE_CUSTOM_ICE_DROPS.get(), "fixture must load Custom Ice Drops = true");
        BlockTemp temp = BlockTempRegistry.getBlockTempsFor(state).iterator().next();
        double cooling = temp.getTemperature(helper.getLevel(), null, state, helper.absolutePos(BlockPos.ZERO), 0);
        helper.assertTrue(Math.abs(cooling - (-10.0 / 45.0)) < 1e-9 && temp.range() == 4,
                "fragile ice must register a -10 F, range-4 BlockTemp ahead of the ice tag default");
        helper.assertTrue(ConfigSettings.ICEBOX_FUEL.get().get(stack.getItem()).stream()
                        .anyMatch(fuel -> fuel.test(stack) && fuel.fuel(stack) == 250),
                "fragile ice must register 250 ticks of Icebox fuel");
        helper.assertTrue(ConfigSettings.HEARTH_FUEL.get().get(stack.getItem()).stream()
                        .anyMatch(fuel -> fuel.test(stack) && fuel.fuel(stack) == -250),
                "fragile ice must register -250 ticks of Hearth fuel");
        DimBlend.LOGGER.info("Cold Sweat GameTest: Custom Ice Drops = true, fragile ice BlockTemp = -10 F "
                + "(range 4), Icebox fuel = 250, Hearth fuel = -250");
        helper.succeed();
    }

    /**
     * M5：点燃的打火机 = 1 个篝火的体温热源。
     *
     * <p>这条用例同时验证三件事，缺一都不算通过：
     * ① 注入活到了 GameTest 时刻（服务端启动时 Cold Sweat 会 {@code ConfigSettings.clear()}
     * 把 {@code ITEM_TEMPERATURES} 换成全新空表，只靠 common setup 注入的条目会被清掉）；
     * ② 谓词认组件状态——点燃匹配、未点燃的 {@code open} 与盖着的 {@code closed} 都不匹配，
     * 所以不会出现「把没点的打火机揣兜里也发热」；
     * ③ 这一条能过 {@code ItemTempData.CODEC}（服务端 → 客户端同步走的就是它），
     * 否则专服客户端会按"没有谓词"退化。</p>
     */
    @GameTest(template = "empty", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "batch_1207")
    public static void litLighterProvidesOneCampfireOfItemHeat(GameTestHelper helper) {
        if (!ModList.get().isLoaded("createdieselgenerators")) {
            DimBlend.LOGGER.warn("Cold Sweat GameTest: createdieselgenerators absent, "
                    + "skipping the lit-lighter item-temperature fixture");
            helper.succeed();
            return;
        }
        Item lighter = BuiltInRegistries.ITEM.get(ResourceLocation.parse(LighterColdSweatCompat.LIGHTER_ID));
        helper.assertTrue(lighter != null, "the CDG lighter item must be registered");

        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        ItemStack lit = lighter(LighterState.OPEN_IGNITED);
        ItemStack unlit = lighter(LighterState.OPEN);
        ItemStack closed = lighter(LighterState.CLOSED);

        // 不能直接比 Collection#size：RegistryMultiMap#get 会把 null 键的通用条目并进来，
        // 所以这里按「篝火等价」过滤后再数。
        List<ItemTempData> matches = campfireEquivalentLighterEntries(lighter, player, lit);
        helper.assertTrue(matches.size() == 1,
                "exactly one live campfire-equivalent entry must exist for the lighter "
                        + "(0 = injection lost at server start, >1 = duplicated), got " + matches.size());
        ItemTempData entry = matches.getFirst();

        helper.assertTrue(entry.trait() == Temperature.Trait.WORLD, "lighter heat lands on the world trait");
        helper.assertTrue(entry.slots().size() == 1
                        && entry.slots().getFirst().right().orElse(null) == ItemTempData.SlotType.HAND,
                "the entry must listen to the hand slots only (main hand + off hand, never the backpack)");
        helper.assertTrue(entry.test(player, lit, ItemTempData.SlotType.HAND),
                "a lit lighter must match the component predicate");
        helper.assertTrue(!entry.test(player, unlit, ItemTempData.SlotType.HAND),
                "an unlit open lighter must not heat");
        helper.assertTrue(!entry.test(player, closed, ItemTempData.SlotType.HAND),
                "a closed lighter must not heat");
        helper.assertTrue(!entry.test(player, new ItemStack(Items.FLINT_AND_STEEL), ItemTempData.SlotType.HAND),
                "other items never match");
        helper.assertTrue(Math.abs(entry.getTemperature(player, lit) - 25.0 / 45.0) < 1e-9,
                "one lit lighter adds exactly 25 F = 25/45 MC, one campfire");
        helper.assertTrue(Math.abs(entry.maxEffect(lit, player) - 25.0 / 45.0) < 1e-9,
                "the per-entry effect cap is one campfire, so both hands still add up to one");
        helper.assertTrue(Math.abs(entry.maxTemp(lit, player) - (400.0 - 32.0) / 45.0) < 1e-9,
                "the temperature ceiling mirrors the campfire's 400 F absolute limit");
        helper.assertTrue(entry.hideIfUnmet(lit, player),
                "the unmet variant stays out of the tooltip, so unlit lighters show no heat line");

        // 同步路径：Cold Sweat 用 NbtOps + RegistryOps 编码 ITEM_TEMPERATURES 发给客户端。
        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, helper.getLevel().registryAccess());
        var encoded = ItemTempData.CODEC.encodeStart(ops, entry).getOrThrow();
        ItemTempData synced = ItemTempData.CODEC.parse(ops, encoded).getOrThrow();
        // 不能用 equals：2.4.2 的 ItemTempData#equals 对 temperature 是引用比较（javap -c 核实），
        // 逐字段断言才有意义。
        helper.assertTrue(synced.item().requirements().size() == 1
                        && synced.item().requirements().getFirst().components()
                        .equals(entry.item().requirements().getFirst().components()),
                "the component predicate must survive the codec (a lambda would be dropped here)");
        helper.assertTrue(Math.abs(synced.getTemperature(player, lit) - 25.0 / 45.0) < 1e-9
                        && Math.abs(synced.maxEffect(lit, player) - 25.0 / 45.0) < 1e-9
                        && Math.abs(synced.maxTemp(lit, player) - (400.0 - 32.0) / 45.0) < 1e-9
                        && synced.trait() == Temperature.Trait.WORLD
                        && synced.slots().equals(entry.slots()),
                "a synced copy keeps temperature, caps, trait and slots");
        helper.assertTrue(synced.test(player, lit, ItemTempData.SlotType.HAND)
                        && !synced.test(player, unlit, ItemTempData.SlotType.HAND),
                "the synced copy still heats only a lit lighter");

        helper.assertTrue(!LighterColdSweatCompat.inject(),
                "a repeat injection must be a no-op (containsKey guard also protects a user TOML entry)");
        helper.assertTrue(campfireEquivalentLighterEntries(lighter, player, lit).size() == 1,
                "a repeat injection must not duplicate the entry");
        DimBlend.LOGGER.info("Cold Sweat GameTest: lit lighter item heat = 25/45 MC (one campfire), "
                + "max effect = 25/45 MC, ceiling = 400 F absolute, hand slots, codec round-trip OK");
        helper.succeed();
    }

    /**
     * 打火机名下所有「篝火等价」条目：WORLD 层、匹配点燃栈、体温正好 25/45 MC。
     *
     * <p>不直接数 {@code ConfigSettings.ITEM_TEMPERATURES.get().get(lighter).size()}：那个
     * {@code RegistryMultiMap#get} 会把 {@code null} 键的通用条目一并返回，数量不代表本条注入。</p>
     */
    private static List<ItemTempData> campfireEquivalentLighterEntries(
            Item lighter, Player player, ItemStack lit) {
        return ConfigSettings.ITEM_TEMPERATURES.get().get(lighter).stream()
                .filter(candidate -> candidate.trait() == Temperature.Trait.WORLD)
                .filter(candidate -> candidate.test(player, lit, ItemTempData.SlotType.HAND))
                .filter(candidate -> Math.abs(candidate.getTemperature(player, lit) - 25.0 / 45.0) < 1e-9)
                .toList();
    }

    /** 点燃/未点燃/盖着的打火机；额外挂一个 CUSTOM_NAME 证明组件谓词是子集匹配，不被其它组件打断。 */
    private static ItemStack lighter(LighterState state) {
        ItemStack stack = new ItemStack(CDGItems.LIGHTER.get());
        stack.set(CDGDataComponents.LIGHTER_STATE, state);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("cold-sweat-fixture"));
        return stack;
    }

    private Batch1207ColdSweatGameTests() {
    }
}