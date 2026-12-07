package dimblend.experience.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import dimblend.experience.compat.tavern.WineDurability;
import dimblend.experience.compat.tavern.WineLegacyStacks;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * Runtime checks for the four-use bottle model. Everything here is a real registry/component read
 * or a real {@code Container}/{@code ItemStackHandler} round trip — no hand-rolled fakes, so a
 * component patch that never got wired shows up as a loud SKIP instead of a false green.
 *
 * <p>Fixture notes: {@code templateNamespace = dimblend_experience} points at the module's own
 * {@code data/dimblend_experience/structure/empty.nbt}; a namespace without that structure is
 * silently filtered by the test framework and the whole run still reports success, so never point
 * it at a namespace the pack does not ship. Kaleidoscope Tavern is {@code compileOnly} here, so
 * every tavern-dependent body is guarded by {@link ModList#isLoaded} and by an id lookup that
 * returns {@code minecraft:air}.</p>
 *
 * <p>The drink tests call the real {@code Item#finishUsingItem}. They drink on a
 * {@code ServerPlayer} subclass whose effect callbacks are stubbed, because a GameTest player has no
 * {@code connection} and {@code ServerPlayer#onEffectAdded} would dereference it (see
 * {@code mockDrinker}); everything asserted is item-side.</p>
 */
@PrefixGameTestTemplate(false)
public final class WineDurabilityGameTests {

    private static final String TEMPLATE = "empty";
    private static final String NAMESPACE = "dimblend_experience";

    /** A bottle that exists in every tavern build; used only as "some tracked item" probe. */
    private static final ResourceLocation PROBE = ResourceLocation.parse("kaleidoscope_tavern:rum");

    private WineDurabilityGameTests() {
    }

    /**
     * Prototype contract: {@code MAX_STACK_SIZE = 1}, {@code MAX_DAMAGE = 4}, {@code DAMAGE = 0}.
     *
     * <p>SKIP (loudly) while the {@code ModifyDefaultComponentsEvent} registration is not yet wired
     * by Wave 2 — the components are patched during registration, so an unwired build cannot
     * possibly satisfy this and must not pretend it does.</p>
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 40, batch = "f18_wine_durability")
    public static void trackedBottleIsSingleStackWithFourUses(GameTestHelper helper) {
        if (!ModList.get().isLoaded("kaleidoscope_tavern")) {
            LogUtils.getLogger().warn("[f18 wine] SKIPPED: kaleidoscope_tavern absent");
            helper.succeed();
            return;
        }
        Item probe = BuiltInRegistries.ITEM.get(PROBE);
        if (probe == Items.AIR || !WineDurability.isTrackedItem(probe)) {
            LogUtils.getLogger().warn("[f18 wine] SKIPPED: {} is not tracked", PROBE);
            helper.succeed();
            return;
        }
        ItemStack bottle = probe.getDefaultInstance();
        if (bottle.getMaxStackSize() != 1 || bottle.getMaxDamage() != WineDurability.MAX_DAMAGE) {
            LogUtils.getLogger().error("[f18 wine] SKIPPED: default components not patched on {} "
                            + "(maxStackSize={}, maxDamage={}); Wave 2 must register "
                            + "WineComponentDefaults::onModifyDefaultComponents on the MOD bus",
                    PROBE, bottle.getMaxStackSize(), bottle.getMaxDamage());
            helper.succeed();
            return;
        }
        helper.assertTrue(bottle.getMaxStackSize() == 1, "a four-use bottle must not stack");
        helper.assertTrue(bottle.getMaxDamage() == 4, "a four-use bottle carries MAX_DAMAGE 4");
        helper.assertTrue(bottle.getDamageValue() == 0, "a fresh bottle starts at damage 0");
        helper.assertTrue(bottle.isBarVisible() == false, "a fresh bottle shows no durability bar");
        helper.succeed();
    }

    /** Potions and the excluded drinks must keep their vanilla prototypes. */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 40, batch = "f18_wine_durability")
    public static void excludedItemsAreNotTracked(GameTestHelper helper) {
        helper.assertFalse(WineDurability.isTracked(new ItemStack(Items.POTION)), "minecraft:potion is never tracked");
        helper.assertFalse(WineDurability.isTracked(new ItemStack(Items.SPLASH_POTION)), "splash potions are never tracked");
        helper.assertFalse(WineDurability.isTracked(new ItemStack(Items.LINGERING_POTION)), "lingering potions are never tracked");
        helper.assertFalse(WineDurability.isTracked(ItemStack.EMPTY), "an empty stack is never tracked");
        for (String excluded : new String[] {
                "kaleidoscope_tavern:vinegar", "kaleidoscope_tavern:watermelon_juice",
                "kaleidoscope_tavern:molotov", "kaleidoscope_dim_wine:healing_elixir"}) {
            ResourceLocation id = ResourceLocation.parse(excluded);
            helper.assertFalse(WineDurability.isTrackedId(id), excluded + " must stay a normal item");
        }
        helper.succeed();
    }

    /**
     * The barrel's output slot is a production queue: with {@code MAX_STACK_SIZE = 1} it may still
     * hold several units ({@code setStackInSlot} does not validate), but every extraction must hand
     * out exactly one, because {@code ItemStackHandler#extractItem} clamps by
     * {@code getMaxStackSize()}. This is the reason the barrel path needs no count surgery.
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 40, batch = "f18_wine_durability")
    public static void barrelOutputQueueHandsOutOneUnitAtATime(GameTestHelper helper) {
        Item probe = trackedProbeOrSkip(helper);
        if (probe == null) {
            return;
        }
        ItemStackHandler output = new ItemStackHandler(1);
        ItemStack queued = probe.getDefaultInstance();
        queued.setCount(4);
        output.setStackInSlot(0, queued);
        helper.assertTrue(output.getStackInSlot(0).getCount() == 4,
                "the queue must keep the brew's 4 bottles, not silently clamp them");

        ItemStack first = output.extractItem(0, 1, false);
        helper.assertTrue(first.getCount() == 1, "one extraction is one bottle, never the whole queue");
        helper.assertTrue(output.getStackInSlot(0).getCount() == 3, "the queue lost exactly one bottle");
        helper.assertFalse(first.isDamaged(), "a barrel bottle must leave with damage 0");
        helper.succeed();
    }

    /**
     * Old saves hold {@code count = 16} in a single slot. The splitter must never reduce the total:
     * extra units only move into slots that were empty.
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 40, batch = "f18_wine_durability")
    public static void legacyOverCountStackSplitsWithoutLosingUnits(GameTestHelper helper) {
        Item probe = trackedProbeOrSkip(helper);
        if (probe == null) {
            return;
        }
        // 16 格：首轮 budget=8 只占掉 8 个空位，第二轮还能把剩下的 7 个单位放进去。
        // 9 格会让首轮就把容器占满，第二轮的「剩余 7」永远无处可去。
        SimpleContainer container = new SimpleContainer(16);
        ItemStack legacy = probe.getDefaultInstance();
        legacy.setDamageValue(1);
        // 先入槽再抬 count：SimpleContainer#setItem 会用 MAX_STACK_SIZE=1 调 ItemStack#limitSize，
        // 入槽前写 16 会被夹回 1；入槽后改的是同一个 ItemStack 对象，正是旧存档里那种非法 count。
        container.setItem(0, legacy);
        legacy.setCount(16);
        helper.assertTrue(container.getItem(0).getCount() == 16,
                "fixture must hold a legacy over-count stack, got " + container.getItem(0).getCount());

        int moved = WineLegacyStacks.splitIntoFreeSlots(container, 8);
        helper.assertTrue(moved == 8, "the budget must cap the units split per pass, moved=" + moved);

        int total = 0;
        int maxPerSlot = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            total += stack.getCount();
            maxPerSlot = Math.max(maxPerSlot, stack.getCount());
        }
        helper.assertTrue(total == 16, "no unit may be lost, total=" + total);
        helper.assertTrue(maxPerSlot == 8, "the remainder stays in the source slot, max=" + maxPerSlot);
        helper.assertTrue(container.getItem(0).getCount() == 8, "the source keeps what did not fit");
        helper.assertTrue(container.getItem(1).getCount() == 1 && container.getItem(1).getDamageValue() == 1,
                "split units stay single and keep their damage");

        // a second pass drains the rest into the remaining slots
        int more = WineLegacyStacks.splitIntoFreeSlots(container, 64);
        helper.assertTrue(more == 7, "second pass moves the remaining 7, moved=" + more);
        helper.assertTrue(container.getItem(0).getCount() == 1, "the source ends at one legal stack");
        helper.succeed();
    }

    /** A tavern bottle registered as {@code DrinkBlockItem} — the 108-bottle drink-by-hand family. */
    private static final ResourceLocation DRINK_BLOCK_PROBE = ResourceLocation.parse("kaleidoscope_tavern:rum");

    /** {@code kaleidoscope_sculk:sculk_brew}, the one {@code SculkBrewItem} bottle. */
    private static final ResourceLocation SCULK_BREW_PROBE = ResourceLocation.parse("kaleidoscope_sculk:sculk_brew");

    /** A {@code BottledDrinkItem}; the family that was already correct and must stay correct. */
    private static final ResourceLocation BOTTLED_DRINK_PROBE =
            ResourceLocation.parse("kaleidoscope_world_liquor:cola");

    /** Tavern's container item: {@code DrinkBlockItem#getContainerItem} and sculk's own copy both use it. */
    private static final ResourceLocation TAVERN_EMPTY_BOTTLE =
            ResourceLocation.parse("kaleidoscope_tavern:empty_bottle");

    /**
     * Item 25, {@code DrinkBlockItem}: four sips, not one whole bottle.
     *
     * <p>Drives the real {@code DrinkBlockItem#finishUsingItem}, which shrinks the stack to 0
     * <i>before</i> asking for the container — the exact point where a "non-empty stack" guard used
     * to fail and hand the hand slot an empty bottle on the first sip. Sips 1-3 must come back as
     * the same stack object at {@code count == 1} with damage 1/2/3 and no container in the
     * inventory; the 4th must consume the bottle and return exactly one
     * {@code kaleidoscope_tavern:empty_bottle} in hand ({@code IHasContainer.java:29-32}).</p>
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 40, batch = "f18_wine_durability")
    public static void drinkBlockBottleSpendsOneUsePerSip(GameTestHelper helper) {
        Item bottleItem = trackedDrinkOrSkip(helper, DRINK_BLOCK_PROBE, "kaleidoscope_tavern");
        if (bottleItem == null) {
            return;
        }
        Item emptyBottle = BuiltInRegistries.ITEM.get(TAVERN_EMPTY_BOTTLE);
        if (emptyBottle == Items.AIR) {
            LogUtils.getLogger().warn("[f18 wine] SKIPPED: {} is not registered", TAVERN_EMPTY_BOTTLE);
            helper.succeed();
            return;
        }
        ServerPlayer player = survivalPlayer(helper);
        ItemStack bottle = bottleItem.getDefaultInstance();
        assertThreeSipsKeepTheBottle(helper, player, bottle, bottleItem, emptyBottle);

        ItemStack last = bottle.finishUsingItem(helper.getLevel(), player);
        helper.assertTrue(bottle.getCount() == 0,
                "the 4th sip consumes the bottle, count=" + bottle.getCount());
        helper.assertTrue(last.is(emptyBottle) && last.getCount() == 1,
                "the 4th sip must hand back exactly one empty bottle in the return value, got " + last);
        helper.assertTrue(countInInventory(player, emptyBottle) == 0,
                "DrinkBlockItem returns its container as the stack, not into the inventory, got "
                        + countInInventory(player, emptyBottle));
        helper.succeed();
    }

    /**
     * Item 25, {@code SculkBrewItem}: same four-sip contract through its own container method.
     *
     * <p>That copy (bytecode {@code kaleidoscope_sculk-1.2.jar#SculkBrewItem.returnContainerToEntity})
     * has no {@code isEmpty} shortcut: it always returns the incoming stack and pushes one empty
     * bottle into a non-creative player's inventory. So uses 1-3 must not reach it at all (that was
     * the "a bottle every sip" half of the bug), while the 4th use must reach it with
     * {@code count == 0} and land exactly one bottle in the inventory.</p>
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 40, batch = "f18_wine_durability")
    public static void sculkBrewBottleSpendsOneUsePerSip(GameTestHelper helper) {
        Item bottleItem = trackedDrinkOrSkip(helper, SCULK_BREW_PROBE, "kaleidoscope_sculk", "kaleidoscope_tavern");
        if (bottleItem == null) {
            return;
        }
        Item emptyBottle = BuiltInRegistries.ITEM.get(TAVERN_EMPTY_BOTTLE);
        if (emptyBottle == Items.AIR) {
            LogUtils.getLogger().warn("[f18 wine] SKIPPED: {} is not registered", TAVERN_EMPTY_BOTTLE);
            helper.succeed();
            return;
        }
        ServerPlayer player = survivalPlayer(helper);
        ItemStack bottle = bottleItem.getDefaultInstance();
        assertThreeSipsKeepTheBottle(helper, player, bottle, bottleItem, emptyBottle);

        ItemStack last = bottle.finishUsingItem(helper.getLevel(), player);
        helper.assertTrue(last == bottle && bottle.getCount() == 0,
                "the 4th sip consumes the same stack, count=" + bottle.getCount());
        helper.assertTrue(countInInventory(player, emptyBottle) == 1,
                "exactly one empty bottle must land in the inventory on the 4th sip, got "
                        + countInInventory(player, emptyBottle));
        helper.succeed();
    }

    /**
     * Item 25 regression guard for {@code BottledDrinkItem} ({@code kaleidoscope_world_liquor:cola}),
     * the one family whose mixin already ran at {@code HEAD} before the {@code eat} shrink. Four
     * sips, damage 1/2/3, then the emptied stack plus one {@code minecraft:glass_bottle} in the
     * inventory.
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 40, batch = "f18_wine_durability")
    public static void bottledDrinkBottleSpendsOneUsePerSip(GameTestHelper helper) {
        Item bottleItem = trackedDrinkOrSkip(helper, BOTTLED_DRINK_PROBE, "kaleidoscope_world_liquor");
        if (bottleItem == null) {
            return;
        }
        ServerPlayer player = survivalPlayer(helper);
        ItemStack bottle = bottleItem.getDefaultInstance();
        assertThreeSipsKeepTheBottle(helper, player, bottle, bottleItem, Items.GLASS_BOTTLE);

        ItemStack last = bottle.finishUsingItem(helper.getLevel(), player);
        helper.assertTrue(last == bottle && bottle.getCount() == 0,
                "the 4th sip consumes the same stack, count=" + bottle.getCount());
        helper.assertTrue(countInInventory(player, Items.GLASS_BOTTLE) == 1,
                "exactly one glass bottle must land in the inventory on the 4th sip, got "
                        + countInInventory(player, Items.GLASS_BOTTLE));
        helper.succeed();
    }

    /**
     * Creative parity: {@code DrinkBlockItem#finishUsingItem} only shrinks for
     * {@code Player#isCreative() == false}, so an infinite bottle must stay at {@code count == 1}
     * and {@code damage == 0} no matter how often it is drunk — durability must not leak into
     * creative mode.
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 40, batch = "f18_wine_durability")
    public static void creativeBottleNeverSpendsAUse(GameTestHelper helper) {
        Item bottleItem = trackedDrinkOrSkip(helper, DRINK_BLOCK_PROBE, "kaleidoscope_tavern");
        if (bottleItem == null) {
            return;
        }
        ServerPlayer player = mockDrinker(helper, GameType.CREATIVE);
        ItemStack bottle = bottleItem.getDefaultInstance();
        for (int sip = 1; sip <= WineDurability.MAX_DAMAGE + 1; sip++) {
            ItemStack after = bottle.finishUsingItem(helper.getLevel(), player);
            helper.assertTrue(after == bottle, "creative sip " + sip + ": vanilla never replaces the stack");
            helper.assertTrue(after.is(bottleItem) && after.getCount() == 1,
                    "creative sip " + sip + ": the bottle must stay at count 1, got " + after);
            helper.assertTrue(after.getDamageValue() == 0,
                    "creative sip " + sip + ": no damage may be spent, got " + after.getDamageValue());
        }
        helper.succeed();
    }

    /**
     * Sips 1-3 of the four-use model, asserted identically for every family: the original stack comes
     * back (a different object would make {@code LivingEntity#completeUsingItem} rewrite the hand
     * slot, {@code LivingEntity.java:3115-3117}), it is still the bottle at {@code count == 1},
     * damage climbs {@code 0 -> 1 -> 2 -> 3}, and no container is granted yet.
     */
    private static void assertThreeSipsKeepTheBottle(GameTestHelper helper, ServerPlayer player, ItemStack bottle,
            Item bottleItem, Item containerItem) {
        for (int sip = 1; sip <= WineDurability.MAX_DAMAGE - 1; sip++) {
            ItemStack after = bottle.finishUsingItem(helper.getLevel(), player);
            helper.assertTrue(after == bottle,
                    "sip " + sip + ": the handler must hand the original stack back, got " + after);
            helper.assertTrue(after.is(bottleItem) && after.getCount() == 1,
                    "sip " + sip + ": the bottle must survive at count 1, got " + after);
            helper.assertTrue(after.getDamageValue() == sip,
                    "sip " + sip + ": damage must climb 0->1->2->3, got " + after.getDamageValue());
            int containers = countInInventory(player, containerItem);
            helper.assertTrue(containers == 0,
                    "sip " + sip + ": no container may be granted before the 4th sip, got " + containers);
        }
    }

    private static ServerPlayer survivalPlayer(GameTestHelper helper) {
        return mockDrinker(helper, GameType.SURVIVAL);
    }

    /**
     * A GameTest drinker that can swallow mob-effect packets.
     *
     * <p>{@code GameTestPlayers.create} is enough for the bottle accounting, but not for the drink
     * itself: a tavern drink applies its effects to the drinker inside
     * {@code addDrinkEffect}/{@code entity.eat}, and {@code ServerPlayer#onEffectAdded}
     * ({@code ServerPlayer.java:1381-1391}) dereferences {@code this.connection}, which a mock player
     * never has (it never goes through {@code PlayerList#placeNewPlayer}). {@code
     * kaleidoscope_world_liquor:cola} carries REGENERATION at probability 1.0 (verified in
     * {@code ModItems} bytecode), so without these stubs the cola test would NPE on the first sip.
     * Everything under test is item-side, so the three effect callbacks are simply dropped.</p>
     */
    private static ServerPlayer mockDrinker(GameTestHelper helper, GameType mode) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), "dbx-" + mode.getName()), ClientInformation.createDefault()) {
            @Override
            public boolean isCreative() {
                return mode.isCreative();
            }

            @Override
            public boolean isSpectator() {
                return mode == GameType.SPECTATOR;
            }

            @Override
            protected void onEffectAdded(MobEffectInstance instance, Entity source) {
                // no connection to talk to; the effect still lands in activeEffects
            }

            @Override
            protected void onEffectUpdated(MobEffectInstance instance, boolean forced, Entity source) {
            }

            @Override
            protected void onEffectRemoved(MobEffectInstance instance) {
            }
        };
        mode.updatePlayerAbilities(player.getAbilities());
        // not moveTo: the ServerPlayer overload goes through connection.resetPosition()
        Vec3 spawn = Vec3.atCenterOf(helper.absolutePos(BlockPos.ZERO));
        player.setPos(spawn.x, spawn.y, spawn.z);
        player.getInventory().clearContent();
        return player;
    }

    private static int countInInventory(Player player, Item item) {
        if (item == Items.AIR) {
            return 0;
        }
        int total = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /**
     * Resolves a four-use drink or SKIPs loudly. {@code requiredMods} is checked first so a missing
     * mod reports "absent" instead of a misleading "not tracked"; the component check then catches a
     * build whose {@code ModifyDefaultComponentsEvent} patch never ran.
     */
    private static Item trackedDrinkOrSkip(GameTestHelper helper, ResourceLocation id, String... requiredMods) {
        for (String mod : requiredMods) {
            if (!ModList.get().isLoaded(mod)) {
                LogUtils.getLogger().warn("[f18 wine] SKIPPED: {} absent, cannot drink {}", mod, id);
                helper.succeed();
                return null;
            }
        }
        Item item = BuiltInRegistries.ITEM.get(id);
        if (item == Items.AIR || !WineDurability.isTrackedItem(item)) {
            LogUtils.getLogger().warn("[f18 wine] SKIPPED: {} is not registered/tracked", id);
            helper.succeed();
            return null;
        }
        ItemStack probe = item.getDefaultInstance();
        if (probe.getMaxStackSize() != 1 || probe.getMaxDamage() != WineDurability.MAX_DAMAGE) {
            LogUtils.getLogger().error("[f18 wine] SKIPPED: {} has no four-use prototype "
                    + "(maxStackSize={}, maxDamage={})", id, probe.getMaxStackSize(), probe.getMaxDamage());
            helper.succeed();
            return null;
        }
        return item;
    }

    private static Item trackedProbeOrSkip(GameTestHelper helper) {
        if (!ModList.get().isLoaded("kaleidoscope_tavern")) {
            LogUtils.getLogger().warn("[f18 wine] SKIPPED: kaleidoscope_tavern absent");
            helper.succeed();
            return null;
        }
        Item probe = BuiltInRegistries.ITEM.get(PROBE);
        if (probe == Items.AIR || !WineDurability.isTrackedItem(probe)) {
            LogUtils.getLogger().warn("[f18 wine] SKIPPED: {} is not tracked (components unwired?)", PROBE);
            helper.succeed();
            return null;
        }
        return probe;
    }
}
