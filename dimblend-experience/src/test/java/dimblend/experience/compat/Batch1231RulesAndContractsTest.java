package dimblend.experience.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.client.compat.create.AddonKineticStressTooltips;
import dimblend.experience.compat.coldsweat.ColdSweatItemCapabilities;
import dimblend.experience.compat.coldsweat.PumpDrivenHvacAccess;
import dimblend.experience.compat.coldsweat.TrainHvacRules;
import dimblend.experience.compat.create.AddonStressRegistration;
import dimblend.experience.compat.fluid.GutterStrictSkyRules;
import dimblend.experience.compat.tacz.NonGunCrawlRules;
import dimblend.experience.compat.tavern.WaterBottlePlacementRules;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 批次 1231 全量规则与资源契约单元自检：
 * 覆盖冷汗「寒冷→凉爽」、烟囱起始等级 V、日历完整汉化、仪表安山木板封堵、
 * TaCZ 非持枪趴下、动力泵/高压水泵齿轮 0.865× 微缩、禁摆水瓶保留药水、
 * 集水器严格无遮挡、Create 附属原生应力提示防重与过滤。
 */
class Batch1231RulesAndContractsTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void coldSweatFrigidnessRenamedToCoolInTopResourcePack() throws Exception {
        JsonObject zhCn = readJson("resourcepacks/batch1231_overrides/assets/cold_sweat/lang/zh_cn.json");
        JsonObject zhTw = readJson("resourcepacks/batch1231_overrides/assets/cold_sweat/lang/zh_tw.json");
        assertEquals("凉爽", zhCn.get("effect.cold_sweat.frigidness").getAsString());
        assertEquals("涼爽", zhTw.get("effect.cold_sweat.frigidness").getAsString());
    }

    @Test
    void sereneSeasonsCalendarLocalizationCompletesAllSubSeasonsAndDayCounters() throws Exception {
        String[] requiredKeys = {
                "itemGroup.tabSereneSeasons",
                "gamerule.doSeasonCycle",
                "desc.sereneseasons.day_counter",
                "desc.sereneseasons.tropical_day_counter",
                "desc.sereneseasons.early_spring",
                "desc.sereneseasons.mid_spring",
                "desc.sereneseasons.late_spring",
                "desc.sereneseasons.early_summer",
                "desc.sereneseasons.mid_summer",
                "desc.sereneseasons.late_summer",
                "desc.sereneseasons.early_autumn",
                "desc.sereneseasons.mid_autumn",
                "desc.sereneseasons.late_autumn",
                "desc.sereneseasons.early_winter",
                "desc.sereneseasons.mid_winter",
                "desc.sereneseasons.late_winter",
                "desc.sereneseasons.early_wet",
                "desc.sereneseasons.mid_wet",
                "desc.sereneseasons.late_wet",
                "desc.sereneseasons.early_dry",
                "desc.sereneseasons.mid_dry",
                "desc.sereneseasons.late_dry"
        };
        JsonObject zhCn = readJson("resourcepacks/batch1231_overrides/assets/sereneseasons/lang/zh_cn.json");
        JsonObject zhTw = readJson("resourcepacks/batch1231_overrides/assets/sereneseasons/lang/zh_tw.json");
        for (String key : requiredKeys) {
            assertTrue(zhCn.has(key) && !zhCn.get(key).getAsString().isBlank(), "missing zh_cn key: " + key);
            assertTrue(zhTw.has(key) && !zhTw.get(key).getAsString().isBlank(), "missing zh_tw key: " + key);
        }
        assertEquals("第 %s/%s 天", zhCn.get("desc.sereneseasons.day_counter").getAsString());
        assertEquals("初春", zhCn.get("desc.sereneseasons.early_spring").getAsString());
    }

    @Test
    void pressuredVentStartsAtLevelEightAndRampsToMaxLevel() {
        assertEquals(8, TrainHvacRules.MIN_VENT_EFFECT_LEVEL);
        assertEquals(7, TrainHvacRules.effectAmplifier(0, 1200, 8), "t=0 starts at Level VIII (amp 7)");
        assertEquals(7, TrainHvacRules.effectAmplifier(600, 1200, 8));
        assertEquals(7, TrainHvacRules.effectAmplifier(1200, 1200, 8), "full warmup holds Level VIII (amp 7)");
        assertEquals(7, TrainHvacRules.effectAmplifier(0, 1200, 10), "hearth grade starts at Level VIII (amp 7)");
        assertEquals(9, TrainHvacRules.effectAmplifier(1200, 1200, 10), "hearth grade ramps to Level X (amp 9)");
        assertEquals(4, TrainHvacRules.effectAmplifier(0, 1200, 5), "never exceeds maxLevel");
        assertEquals(2, TrainHvacRules.effectAmplifier(0, 1200, 3), "never exceeds maxLevel");
    }

    @Test
    void gaugeShaftCapModelUsesAndesiteCasingWoodAndCoversInnerEightByEightHole() throws Exception {
        JsonObject root = readJson("assets/dimblend_experience/models/block/gauge_shaft_cap.json");
        assertEquals("create:block/andesite_casing", root.getAsJsonObject("textures").get("0").getAsString());
        JsonArray elements = root.getAsJsonArray("elements");
        assertEquals(1, elements.size());
        JsonObject box = elements.get(0).getAsJsonObject();
        JsonArray from = box.getAsJsonArray("from");
        JsonArray to = box.getAsJsonArray("to");
        assertEquals(4.0, from.get(0).getAsDouble(), 1e-6);
        assertEquals(4.0, from.get(1).getAsDouble(), 1e-6);
        assertEquals(12.0, to.get(0).getAsDouble(), 1e-6);
        assertEquals(12.0, to.get(1).getAsDouble(), 1e-6);
        assertTrue(to.get(2).getAsDouble() > 15.05 && to.get(2).getAsDouble() < 15.10,
                "cap must sit cleanly proud of GaugeBody z=15.05 without z-fighting");
        JsonObject faces = box.getAsJsonObject("faces");
        assertEquals(1, faces.size(), "single south quad only");
        assertTrue(faces.has("south"));
    }

    @Test
    void pumpCogwheelOverridesStayStrictlyInsideBlockBoundsAtEveryAngle() throws Exception {
        // 1. create:mechanical_pump/cog.json (Z-axis rotation -> radial X,Y)
        assertCogElementsWithinRadius(
                "resourcepacks/batch1231_overrides/assets/create/models/block/mechanical_pump/cog.json",
                0, 8, 0, 1);
        // 2. create:mechanical_pump/item.json (elements 2..9 rotate around X -> radial Y,Z)
        assertCogElementsWithinRadius(
                "resourcepacks/batch1231_overrides/assets/create/models/block/mechanical_pump/item.json",
                2, 10, 1, 2);
        // 3. createfirefightingadd:high_pressure_pump_cog.json (Y-axis rotation -> radial X,Z)
        assertCogElementsWithinRadius(
                "resourcepacks/batch1231_overrides/assets/createfirefightingadd/models/block/high_pressure_pump_cog.json",
                0, 8, 0, 2);
        // 4. createfirefightingadd:item/high_pressure_pump.json (elements 4..11 rotate around Y -> radial X,Z)
        assertCogElementsWithinRadius(
                "resourcepacks/batch1231_overrides/assets/createfirefightingadd/models/item/high_pressure_pump.json",
                4, 12, 0, 2);
    }

    @Test
    void nonGunCrawlRulesAllowEmptyHandAndRespectHeavyGunPolicy() {
        boolean prev = NonGunCrawlRules.ALLOW_HEAVY_GUN_CRAWL;
        try {
            NonGunCrawlRules.ALLOW_HEAVY_GUN_CRAWL = false;
            assertTrue(NonGunCrawlRules.shouldOverrideCrawlGate(false, true));
            assertFalse(NonGunCrawlRules.shouldOverrideCrawlGate(true, true));
            assertFalse(NonGunCrawlRules.shouldOverrideCrawlGate(true, false));

            NonGunCrawlRules.ALLOW_HEAVY_GUN_CRAWL = true;
            assertTrue(NonGunCrawlRules.shouldOverrideCrawlGate(false, true));
            assertFalse(NonGunCrawlRules.shouldOverrideCrawlGate(true, true));
            assertTrue(NonGunCrawlRules.shouldOverrideCrawlGate(true, false));
        } finally {
            NonGunCrawlRules.ALLOW_HEAVY_GUN_CRAWL = prev;
        }

        // Entering crawl requires grounded + not underwater + no cooldown
        assertTrue(NonGunCrawlRules.canAcceptCrawlRequest(true, 0, false, false, true, false));
        assertFalse(NonGunCrawlRules.canAcceptCrawlRequest(true, 1, false, false, true, false));
        assertFalse(NonGunCrawlRules.canAcceptCrawlRequest(true, 0, false, false, false, false));
        assertFalse(NonGunCrawlRules.canAcceptCrawlRequest(true, 0, false, false, true, true));
        // B1 regression: standing up (HOLD_TO_CRAWL release) must succeed IMMEDIATELY even inside 10-tick entry cooldown
        assertTrue(NonGunCrawlRules.canAcceptCrawlRequest(false, 9, false, false, true, false));
        assertTrue(NonGunCrawlRules.canAcceptCrawlRequest(false, 10, false, false, false, true));
        assertFalse(NonGunCrawlRules.canAcceptCrawlRequest(false, 0, true, false, true, false));
        assertFalse(NonGunCrawlRules.canAcceptCrawlRequest(false, 0, false, true, true, false));

        assertFalse(NonGunCrawlRules.mustExitCrawl(false, false, false, false, true, false));
        assertTrue(NonGunCrawlRules.mustExitCrawl(false, false, true, false, true, false));
        assertTrue(NonGunCrawlRules.mustExitCrawl(false, false, false, false, true, true));
    }

    @Test
    void waterBottleBlockedWhilePotionsAndHoneyRemainPlaceable() {
        ItemStack waterBottle = PotionContents.createItemStack(Items.POTION, Potions.WATER);
        ItemStack emptyPotion = new ItemStack(Items.POTION);
        emptyPotion.remove(DataComponents.POTION_CONTENTS);
        ItemStack emptyContentsPotion = new ItemStack(Items.POTION);
        emptyContentsPotion.set(DataComponents.POTION_CONTENTS, PotionContents.EMPTY);
        ItemStack awkward = PotionContents.createItemStack(Items.POTION, Potions.AWKWARD);
        ItemStack healing = PotionContents.createItemStack(Items.POTION, Potions.HEALING);
        ItemStack honey = new ItemStack(Items.HONEY_BOTTLE);

        assertTrue(WaterBottlePlacementRules.isBlockedWaterBottle(waterBottle));
        assertTrue(WaterBottlePlacementRules.isBlockedWaterBottle(emptyPotion));
        assertTrue(WaterBottlePlacementRules.isBlockedWaterBottle(emptyContentsPotion));
        assertFalse(WaterBottlePlacementRules.isBlockedWaterBottle(awkward));
        assertFalse(WaterBottlePlacementRules.isBlockedWaterBottle(healing));
        assertFalse(WaterBottlePlacementRules.isBlockedWaterBottle(honey));
        assertFalse(WaterBottlePlacementRules.isBlockedWaterBottle(ItemStack.EMPTY));
        assertFalse(WaterBottlePlacementRules.isBlockedWaterBottle(null));
    }

    @Test
    void gutterStrictSkyRulesRejectGlassLeavesCarpetsStringsAndOnlyExemptVoidWhenRequested() {
        assertTrue(GutterStrictSkyRules.CHECK_SABLE_WORLD_ROOF);
        assertTrue(GutterStrictSkyRules.ALLOW_UNOBSTRUCTED_TWILIGHT_CLOUDS);

        assertTrue(GutterStrictSkyRules.isUnobstructedBlockState(Blocks.AIR.defaultBlockState(), false));
        assertTrue(GutterStrictSkyRules.isUnobstructedBlockState(Blocks.CAVE_AIR.defaultBlockState(), false));
        assertFalse(GutterStrictSkyRules.isUnobstructedBlockState(Blocks.GLASS.defaultBlockState(), false));
        assertFalse(GutterStrictSkyRules.isUnobstructedBlockState(Blocks.OAK_LEAVES.defaultBlockState(), false));
        assertFalse(GutterStrictSkyRules.isUnobstructedBlockState(Blocks.WHITE_CARPET.defaultBlockState(), false));
        assertFalse(GutterStrictSkyRules.isUnobstructedBlockState(Blocks.TRIPWIRE.defaultBlockState(), false));
        assertFalse(GutterStrictSkyRules.isUnobstructedBlockState(Blocks.RAIL.defaultBlockState(), false));
        assertFalse(GutterStrictSkyRules.isUnobstructedBlockState(Blocks.IRON_BARS.defaultBlockState(), false));
        assertFalse(GutterStrictSkyRules.isUnobstructedBlockState(Blocks.TORCH.defaultBlockState(), false));

        // Structure void blocked in local plot space, skipped only for Sable world-space SableVoidFit shell
        assertFalse(GutterStrictSkyRules.isUnobstructedBlockState(Blocks.STRUCTURE_VOID.defaultBlockState(), false));
        assertTrue(GutterStrictSkyRules.isUnobstructedBlockState(Blocks.STRUCTURE_VOID.defaultBlockState(), true));

        assertTrue(GutterStrictSkyRules.isPathClearToSky(new boolean[] { false, false, false }));
        assertFalse(GutterStrictSkyRules.isPathClearToSky(new boolean[] { false, true, false }));
    }

    @Test
    void addonKineticStressTooltipDeduplicatesAndStripsCapacityWhenConfigured() {
        assertFalse(AddonKineticStressTooltips.INCLUDE_STRESS_CAPACITY);
        assertEquals(8.0D, AddonStressRegistration.readAeroRegulatorImpact(), 1e-6);

        List<Component> plain = List.of(Component.literal("High Pressure Pump"));
        assertFalse(AddonKineticStressTooltips.alreadyHasCreateStressTooltip(plain));

        List<Component> withImpact = List.of(
                Component.literal("Mechanical Pump"),
                Component.translatable(AddonKineticStressTooltips.KEY_STRESS_IMPACT));
        assertTrue(AddonKineticStressTooltips.alreadyHasCreateStressTooltip(withImpact));

        List<Component> nestedCapacity = List.of(
                Component.literal("  ").append(Component.translatable(AddonKineticStressTooltips.KEY_CAPACITY_PROVIDED)));
        assertTrue(AddonKineticStressTooltips.alreadyHasCreateStressTooltip(nestedCapacity));

        // NB2 regression: wrapped inside TranslatableContents args
        List<Component> wrappedInArg = List.of(
                Component.translatable("wrapper.key",
                        Component.translatable(AddonKineticStressTooltips.KEY_STRESS_IMPACT)));
        assertTrue(AddonKineticStressTooltips.alreadyHasCreateStressTooltip(wrappedInArg));

        List<Component> combined = List.of(
                Component.translatable(AddonKineticStressTooltips.KEY_STRESS_IMPACT),
                Component.literal("||| 4x RPM"),
                Component.translatable(AddonKineticStressTooltips.KEY_CAPACITY_PROVIDED),
                Component.literal("||| 8x RPM"));
        List<Component> impactOnly = AddonKineticStressTooltips.stripCapacitySection(combined);
        assertEquals(2, impactOnly.size());
        assertTrue(AddonKineticStressTooltips.alreadyHasCreateStressTooltip(impactOnly));
    }

    @Test
    void coldSweatItemCapabilitySupportsCreateLogisticsAndRespectsPumpLockAndNullSide() {
        // 1. 正常模式锅炉/冷冻盒：侧面燃料槽 0（只进燃料不可抽）、上下物品槽 1..9（可进可抽）、null 面安全无 NPE
        StubBoilerContainer boiler = new StubBoilerContainer(10, false);
        var sideHandler = new ColdSweatItemCapabilities.ColdSweatSidedItemHandler(boiler, Direction.NORTH);
        assertEquals(1, sideHandler.getSlots());
        assertTrue(sideHandler.isItemValid(0, new ItemStack(Items.COAL)));
        assertFalse(sideHandler.isItemValid(0, new ItemStack(Items.DIRT)));
        assertTrue(sideHandler.insertItem(0, new ItemStack(Items.COAL, 4), false).isEmpty());
        assertEquals(4, boiler.getItem(0).getCount());
        assertFalse(sideHandler.insertItem(0, new ItemStack(Items.DIRT, 1), false).isEmpty());
        assertTrue(sideHandler.extractItem(0, 1, false).isEmpty(), "fuel slot cannot be auto-extracted");

        var topHandler = new ColdSweatItemCapabilities.ColdSweatSidedItemHandler(boiler, Direction.UP);
        assertEquals(9, topHandler.getSlots());
        assertTrue(topHandler.isItemValid(0, new ItemStack(Items.GLASS_BOTTLE)));
        assertFalse(topHandler.isItemValid(0, new ItemStack(Items.COAL)));
        assertTrue(topHandler.insertItem(0, new ItemStack(Items.GLASS_BOTTLE, 2), false).isEmpty());
        assertEquals(2, boiler.getItem(1).getCount());
        assertEquals(1, topHandler.extractItem(0, 1, false).getCount());

        var nullNormal = new ColdSweatItemCapabilities.ColdSweatSidedItemHandler(boiler, null);
        assertEquals(10, nullNormal.getSlots());
        assertTrue(nullNormal.extractItem(0, 1, false).isEmpty(), "null side still blocks fuel slot extraction");
        assertEquals(1, nullNormal.extractItem(1, 1, false).getCount());

        // 2. 泵驱模式锅炉/冷冻盒：侧面燃料槽仍可用；上下物品槽暴露 0 个槽位；null 面仅暴露燃料槽 0，彻底封锁 1..9
        StubBoilerContainer pumpBoiler = new StubBoilerContainer(10, true);
        pumpBoiler.setItem(1, new ItemStack(Items.GLASS_BOTTLE, 1));
        var pumpSide = new ColdSweatItemCapabilities.ColdSweatSidedItemHandler(pumpBoiler, Direction.EAST);
        assertEquals(1, pumpSide.getSlots());
        assertTrue(pumpSide.insertItem(0, new ItemStack(Items.COAL, 3), false).isEmpty());
        assertEquals(3, pumpBoiler.getItem(0).getCount());

        var pumpUp = new ColdSweatItemCapabilities.ColdSweatSidedItemHandler(pumpBoiler, Direction.UP);
        assertEquals(0, pumpUp.getSlots());
        assertFalse(pumpUp.insertItem(0, new ItemStack(Items.GLASS_BOTTLE, 1), false).isEmpty());
        assertTrue(pumpUp.extractItem(0, 1, false).isEmpty());

        var pumpNull = new ColdSweatItemCapabilities.ColdSweatSidedItemHandler(pumpBoiler, null);
        assertEquals(1, pumpNull.getSlots());
        assertTrue(pumpNull.getStackInSlot(1).isEmpty());
        assertFalse(pumpNull.isItemValid(1, new ItemStack(Items.GLASS_BOTTLE)));
        assertFalse(pumpNull.insertItem(1, new ItemStack(Items.GLASS_BOTTLE, 1), false).isEmpty());
        assertTrue(pumpNull.extractItem(1, 1, false).isEmpty(), "null side must not extract locked item slots");
        assertTrue(pumpNull.extractItem(0, 1, false).isEmpty(), "null side must not extract fuel slot");
        assertEquals(1, pumpBoiler.getItem(1).getCount(), "item slot stays untouched for manual player removal");

        // 3. 炉膛（1 槽）：全方向及 null 面均可插燃料并抽取
        StubBoilerContainer hearth = new StubBoilerContainer(1, false);
        var hearthHandler = new ColdSweatItemCapabilities.ColdSweatSidedItemHandler(hearth, Direction.SOUTH);
        assertEquals(1, hearthHandler.getSlots());
        assertTrue(hearthHandler.insertItem(0, new ItemStack(Items.COAL, 2), false).isEmpty());
        assertEquals(1, hearthHandler.extractItem(0, 1, false).getCount());
    }

    private static final class StubBoilerContainer implements WorldlyContainer, PumpDrivenHvacAccess {
        private final NonNullList<ItemStack> items;
        private boolean pumpAttached;

        StubBoilerContainer(int size, boolean pumpAttached) {
            this.items = NonNullList.withSize(size, ItemStack.EMPTY);
            this.pumpAttached = pumpAttached;
        }

        @Override
        public boolean dimblend$isPumpAttached() {
            return pumpAttached;
        }

        @Override
        public void dimblend$setPumpAttached(boolean attached) {
            this.pumpAttached = attached;
        }

        @Override
        public int dimblend$getServedVentCount() {
            return 0;
        }

        @Override
        public void dimblend$setServedVentCount(int vents) {
        }

        @Override
        public void dimblend$refreshPumpAttachment() {
        }

        @Override
        public int[] getSlotsForFace(Direction side) {
            if (items.size() == 1) {
                return new int[] { 0 };
            }
            if (side.getAxis() == Direction.Axis.Y) {
                return pumpAttached ? new int[0] : new int[] { 1, 2, 3, 4, 5, 6, 7, 8, 9 };
            }
            return new int[] { 0 };
        }

        @Override
        public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction dir) {
            if (slot == 0) {
                return stack.is(Items.COAL);
            }
            return !pumpAttached && stack.is(Items.GLASS_BOTTLE);
        }

        @Override
        public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction dir) {
            if (items.size() == 1) {
                return true;
            }
            return !pumpAttached && slot > 0;
        }

        @Override
        public int getContainerSize() {
            return items.size();
        }

        @Override
        public boolean isEmpty() {
            return items.stream().allMatch(ItemStack::isEmpty);
        }

        @Override
        public ItemStack getItem(int slot) {
            return items.get(slot);
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            ItemStack cur = items.get(slot);
            if (cur.isEmpty()) {
                return ItemStack.EMPTY;
            }
            ItemStack split = cur.split(amount);
            if (cur.isEmpty()) {
                items.set(slot, ItemStack.EMPTY);
            }
            return split;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            ItemStack prev = items.get(slot);
            items.set(slot, ItemStack.EMPTY);
            return prev;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            items.set(slot, stack);
        }

        @Override
        public void setChanged() {
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void clearContent() {
            items.clear();
        }
    }

    private void assertCogElementsWithinRadius(
            String resource, int startIdx, int endIdx, int axisA, int axisB) throws Exception {
        JsonObject root = readJson(resource);
        JsonArray elements = root.getAsJsonArray("elements");
        assertNotNull(elements, "Missing elements in " + resource);
        assertTrue(elements.size() >= endIdx, "Unexpected element count in " + resource);
        double maxRadius = 0.0D;
        for (int i = startIdx; i < endIdx; i++) {
            JsonObject box = elements.get(i).getAsJsonObject();
            JsonArray from = box.getAsJsonArray("from");
            JsonArray to = box.getAsJsonArray("to");
            double a0 = from.get(axisA).getAsDouble();
            double a1 = to.get(axisA).getAsDouble();
            double b0 = from.get(axisB).getAsDouble();
            double b1 = to.get(axisB).getAsDouble();
            for (double a : new double[] { a0, a1 }) {
                for (double b : new double[] { b0, b1 }) {
                    maxRadius = Math.max(maxRadius, Math.hypot(a - 8.0D, b - 8.0D));
                }
            }
        }
        assertTrue(maxRadius > 7.5D && maxRadius < 7.95D,
                resource + " max rotated corner radius must be in (7.5, 7.95), got " + maxRadius);
    }

    private JsonObject readJson(String resource) throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(in, "Missing resource: " + resource);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
