package dimblend.experience.compat.cookery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pure rules + Mixin contracts for the non-stove single-ingredient restriction on the cookery
 * pot / stockpot (second ingredient type is refused with the actionbar text「热量不够」).
 */
class CookwareSingleIngredientTest {

    private static final String BEEF = "minecraft:beef";
    private static final String CARROT = "minecraft:carrot";
    private static final String PORK = "minecraft:porkchop";

    @Test
    void stoveHeatAllowsMultipleIngredients() {
        assertEquals(CookwareSingleIngredientRules.Decision.ALLOW,
                CookwareSingleIngredientRules.decide(true, false, List.of(BEEF, CARROT), PORK));
        assertFalse(CookwareSingleIngredientRules.shouldBlock(true, false, List.of(BEEF, CARROT), PORK));
    }

    @Test
    void twilightFieryPotIsExemptAndAllowsMultipleIngredients() {
        assertEquals(CookwareSingleIngredientRules.Decision.ALLOW,
                CookwareSingleIngredientRules.decide(false, true, List.of(BEEF, CARROT), PORK));
        assertFalse(CookwareSingleIngredientRules.shouldBlock(false, true, List.of(BEEF, CARROT), PORK));
    }

    @Test
    void offStoveEmptyPotAllowsFirstIngredient() {
        assertEquals(CookwareSingleIngredientRules.Decision.ALLOW,
                CookwareSingleIngredientRules.decide(false, false, List.of("", "", "", ""), BEEF));
        assertEquals(CookwareSingleIngredientRules.Decision.ALLOW,
                CookwareSingleIngredientRules.decide(false, false, null, BEEF));
        assertFalse(CookwareSingleIngredientRules.shouldBlock(false, false, List.of(), BEEF));
    }

    @Test
    void offStoveSameItemUpToNineSlotsIsAllowed() {
        List<String> sameNine = Arrays.asList(BEEF, BEEF, BEEF, BEEF, "", BEEF, BEEF, "", BEEF);
        assertEquals(CookwareSingleIngredientRules.Decision.ALLOW,
                CookwareSingleIngredientRules.decide(false, false, sameNine, BEEF));
        // Components are ignored: same item id still matches.
        assertFalse(CookwareSingleIngredientRules.SINGLE_INGREDIENT_MATCH_COMPONENTS);
    }

    @Test
    void offStoveSecondIngredientTypeIsBlocked() {
        assertEquals(CookwareSingleIngredientRules.Decision.BLOCK_INSUFFICIENT_HEAT,
                CookwareSingleIngredientRules.decide(false, false, List.of(BEEF, "", ""), CARROT));
        assertTrue(CookwareSingleIngredientRules.shouldBlock(false, false, List.of(BEEF), CARROT));
        // Even with 8 beef slots filled, a carrot is the second type.
        assertTrue(CookwareSingleIngredientRules.shouldBlock(false, false,
                List.of(BEEF, BEEF, BEEF, BEEF, BEEF, BEEF, BEEF, BEEF, ""), CARROT));
        // Filling the remaining beef slots is still allowed (no count limit beyond the 9 slots).
        assertFalse(CookwareSingleIngredientRules.shouldBlock(false, false,
                List.of(BEEF, BEEF, BEEF, BEEF, BEEF, BEEF, BEEF, BEEF, ""), BEEF));
    }

    @Test
    void emptyCandidateOrEmptyHandIsAlwaysAllowed() {
        assertFalse(CookwareSingleIngredientRules.shouldBlock(false, false, List.of(BEEF), ""));
        assertFalse(CookwareSingleIngredientRules.shouldBlock(false, false, List.of(BEEF), null));
    }

    @Test
    void actionbarKeyIsTheInsufficientHeatTranslationKey() {
        assertEquals("tip.dimblend_experience.cookware.insufficient_heat",
                CookwareSingleIngredientRules.INSUFFICIENT_HEAT_KEY);
    }

    @Test
    void coldPotGuardBlocksSecondIngredientTypeBeforeNeedLitStove() {
        assertEquals("kaleidoscope_cookery:ingredient_container",
                CookwareSingleIngredientRules.INGREDIENT_CONTAINER_TAG_ID);
        assertEquals("kaleidoscope_cookery:oil", CookwareSingleIngredientRules.OIL_TAG_ID);
        assertEquals("kaleidoscope_cookery:kitchen_shovel", CookwareSingleIngredientRules.KITCHEN_SHOVEL_TAG_ID);

        assertTrue(CookwareSingleIngredientRules.shouldBlockColdPotIngredient(
                false, false, List.of(BEEF), CARROT, false, false, false),
                "cold pot + second ingredient must be blocked before hasHeatSource/need_lit_stove");
        assertTrue(CookwareSingleIngredientRules.shouldBlockColdPotIngredient(
                false, false, List.of("", BEEF, "", ""), CARROT, false, false, false));

        // Same ingredient / empty pot / heated / fiery / excluded cookery paths stay on vanilla path.
        assertFalse(CookwareSingleIngredientRules.shouldBlockColdPotIngredient(
                false, false, List.of(BEEF), BEEF, false, false, false));
        assertFalse(CookwareSingleIngredientRules.shouldBlockColdPotIngredient(
                false, false, List.of("", "", "", ""), CARROT, false, false, false));
        assertFalse(CookwareSingleIngredientRules.shouldBlockColdPotIngredient(
                false, false, null, CARROT, false, false, false));
        assertFalse(CookwareSingleIngredientRules.shouldBlockColdPotIngredient(
                false, false, List.of(BEEF), "", false, false, false));
        assertFalse(CookwareSingleIngredientRules.shouldBlockColdPotIngredient(
                true, false, List.of(BEEF), CARROT, false, false, false));
        assertFalse(CookwareSingleIngredientRules.shouldBlockColdPotIngredient(
                false, true, List.of(BEEF), CARROT, false, false, false));
        assertFalse(CookwareSingleIngredientRules.shouldBlockColdPotIngredient(
                false, false, List.of(BEEF), CARROT, true, false, false),
                "ingredient_container (empty bowl/bottle) handled by vanilla takeOutProduct");
        assertFalse(CookwareSingleIngredientRules.shouldBlockColdPotIngredient(
                false, false, List.of(BEEF), CARROT, false, true, false),
                "oil handled by HAS_OIL/onPlaceOil");
        assertFalse(CookwareSingleIngredientRules.shouldBlockColdPotIngredient(
                false, false, List.of(BEEF), CARROT, false, false, true),
                "kitchen shovel handled by vanilla shovel branch");

        assertTrue(CookwareSingleIngredientRules.isExcludedFromColdPotGuard(true, false, false));
        assertTrue(CookwareSingleIngredientRules.isExcludedFromColdPotGuard(false, true, false));
        assertTrue(CookwareSingleIngredientRules.isExcludedFromColdPotGuard(false, false, true));
        assertFalse(CookwareSingleIngredientRules.isExcludedFromColdPotGuard(false, false, false));
    }

    @Test
    void coldPotEarlyGuardMixinRunsBeforeHasHeatSourceAndStaysPackagePrivate() throws IOException {
        String potMixin = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/mixin/compat/cookery/PotBlockSingleIngredientMixin.java");
        for (String marker : List.of(
                "target = \"Lcom/github/ysbbbbbb/kaleidoscopecookery/api/blockentity/IPot;hasHeatSource(Lnet/minecraft/world/level/Level;)Z\"",
                "dimblend$blockColdPotSecondIngredientBeforeNeedLitStove",
                "CookwareSingleIngredientGate.blocksColdPotCandidate(",
                "cir.setReturnValue(ItemInteractionResult.CONSUME);",
                "if (!level.isClientSide)",
                "CookwareSingleIngredientGate.notifyInsufficientHeat(player);")) {
            assertTrue(potMixin.contains(marker), "PotBlockSingleIngredientMixin missing " + marker);
        }
        int firstInject = potMixin.indexOf("hasHeatSource(Lnet/minecraft/world/level/Level;)Z");
        int secondInject = potMixin.indexOf("addIngredient(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z");
        assertTrue(firstInject > 0 && secondInject > firstInject,
                "cold-pot guard inject order: hasHeatSource call site first, addIngredient call site second");
        int cancellableCount = potMixin.split("cancellable = true, require = 1, allow = 1", -1).length - 1;
        assertEquals(2, cancellableCount, "both call-site injections must be strict require=1 allow=1");
        assertFalse(potMixin.contains("public void dimblend$"),
                "mixin handlers must not be public static (Mixin pollution rule)");

        String gate = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/CookwareSingleIngredientGate.java");
        for (String marker : List.of(
                "public static boolean blocksColdPotCandidate(",
                "INGREDIENT_CONTAINER_TAG",
                "OIL_TAG",
                "KITCHEN_SHOVEL_TAG",
                "CookwareSingleIngredientRules.shouldBlockColdPotIngredient(",
                "candidate.is(INGREDIENT_CONTAINER_TAG)",
                "candidate.is(OIL_TAG)",
                "candidate.is(KITCHEN_SHOVEL_TAG)")) {
            assertTrue(gate.contains(marker), "CookwareSingleIngredientGate missing " + marker);
        }
    }

    // ---------------------------------------------------------------- Mixin / glue contracts

    @Test
    void blockEntityMixinsExposeInputsThroughDuckInterfaceAndBlockAtAddIngredientHead() throws IOException {
        record Spec(String file, String target, String inputsShadow) {
        }
        List<Spec> specs = List.of(
                new Spec("PotBlockEntitySingleIngredientMixin.java",
                        "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.PotBlockEntity",
                        "public abstract List<ItemStack> getInputs();"),
                new Spec("StockpotBlockEntitySingleIngredientMixin.java",
                        "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity",
                        "public abstract NonNullList<ItemStack> getInputs();"));
        for (Spec spec : specs) {
            String path = "src/main/java/dimblend/experience/mixin/compat/cookery/" + spec.file();
            String source = MixinSourceContractSupport.readSource(path);
            assertTrue(source.contains("@Pseudo"), path);
            assertTrue(source.contains("@Mixin(targets = \"" + spec.target() + "\", remap = false)"), path);
            assertTrue(source.contains("implements CookwareSingleIngredientAccess"), path);
            assertTrue(source.contains("@Shadow(remap = false)"), path);
            assertTrue(source.contains(spec.inputsShadow()), path + " shadows getInputs");
            assertTrue(source.contains("public abstract int getStatus();"), path + " shadows getStatus");
            assertTrue(source.contains("public List<ItemStack> dimblend$getInputsForRule()"), path);
            assertTrue(source.contains("return this.getInputs();"), path);
            assertTrue(source.contains("public int dimblend$getStatusForRule()"), path);
            assertTrue(source.contains("return this.getStatus();"), path);
            assertTrue(source.contains(
                            "method = \"addIngredient(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z\""),
                    path);
            assertTrue(source.contains("at = @At(\"HEAD\"), cancellable = true, require = 1, allow = 1"), path);
            assertTrue(source.contains("CookwareSingleIngredientGate.blocks("), path);
            assertTrue(source.contains("cir.setReturnValue(false);"), path);
            assertTrue(source.contains("if (!level.isClientSide && user instanceof Player player)"), path);
            assertTrue(source.contains("CookwareSingleIngredientGate.notifyInsufficientHeat(player);"), path);
            assertFalse(source.contains("public void dimblend$blockSecondIngredientOffStove"), path);
        }
    }

    @Test
    void blockMixinsInterceptAddIngredientCallSiteWithConsumeAndActionbar() throws IOException {
        record Spec(String file, String target, String apiType) {
        }
        List<Spec> specs = List.of(
                new Spec("PotBlockSingleIngredientMixin.java",
                        "com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.PotBlock",
                        "IPot"),
                new Spec("StockpotBlockSingleIngredientMixin.java",
                        "com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.StockpotBlock",
                        "IStockpot"));
        for (Spec spec : specs) {
            String path = "src/main/java/dimblend/experience/mixin/compat/cookery/" + spec.file();
            String source = MixinSourceContractSupport.readSource(path);
            assertTrue(source.contains("@Pseudo"), path);
            assertTrue(source.contains("@Mixin(targets = \"" + spec.target() + "\", remap = false)"), path);
            assertTrue(source.contains(
                            "method = \"useItemOn(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/ItemInteractionResult;\""),
                    path);
            assertTrue(source.contains(
                            "target = \"Lcom/github/ysbbbbbb/kaleidoscopecookery/api/blockentity/" + spec.apiType()
                                    + ";addIngredient(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z\""),
                    path + " exact addIngredient call-site target");
            assertTrue(source.contains("cancellable = true, require = 1, allow = 1"), path);
            assertTrue(source.contains("instanceof CookwareSingleIngredientAccess access"), path);
            assertTrue(source.contains("access.dimblend$getInputsForRule()"), path);
            assertTrue(source.contains("cir.setReturnValue(ItemInteractionResult.CONSUME);"), path);
            assertTrue(source.contains("if (!level.isClientSide)"), path + " message guarded to server");
            assertTrue(source.contains("CookwareSingleIngredientGate.notifyInsufficientHeat(player);"), path);
            assertFalse(source.contains("public void dimblend$blockSecondIngredientOffStove"), path);
        }
    }

    @Test
    void singleIngredientMixinsAreRegisteredAndGatedByClassPresence() throws IOException {
        String mixinsJson = MixinSourceContractSupport.readSource("src/main/resources/dimblend_experience.mixins.json");
        String plugin = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java");
        for (String simple : List.of(
                "PotBlockEntitySingleIngredientMixin",
                "StockpotBlockEntitySingleIngredientMixin",
                "PotBlockSingleIngredientMixin",
                "StockpotBlockSingleIngredientMixin")) {
            assertTrue(mixinsJson.contains("\"compat.cookery." + simple + "\""), "mixins.json missing " + simple);
            assertTrue(plugin.contains(".compat.cookery." + simple), "plugin missing gate " + simple);
        }
        assertTrue(plugin.contains("classPresent(\"com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.PotBlockEntity\")"));
        assertTrue(plugin.contains("classPresent(\"com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity\")"));
        assertTrue(plugin.contains("classPresent(\"com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.PotBlock\")"));
        assertTrue(plugin.contains("classPresent(\"com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.StockpotBlock\")"));
    }

    @Test
    void gateUsesStoveHeatOnlyAndSendsActionbarMessage() throws IOException {
        String gate = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/CookwareSingleIngredientGate.java");
        assertTrue(gate.contains("CookwareHeatRules.isLitStove(level.getBlockState(pos.below()))"));
        assertTrue(gate.contains("CookwareHeatRules.isFieryPotBlock(selfState)"));
        assertTrue(gate.contains("player.displayClientMessage("));
        assertTrue(gate.contains("Component.translatable(CookwareSingleIngredientRules.INSUFFICIENT_HEAT_KEY), true"));
        assertTrue(gate.contains("existingIds.add(input == null || input.isEmpty() ? \"\" : itemId(input))"));
        for (String marker : List.of(
                "INGREDIENT_BLOCKLIST_TAG",
                "isPotEventStageCandidate(ItemStack held)",
                "shouldRejectPotRightClick(",
                "held.getItem() instanceof BlockItem",
                "held.has(DataComponents.FOOD)",
                "held.is(Items.CAKE) || held.is(Tags.Items.SEEDS)",
                "CookwareSingleIngredientRules.OIL_POT_ITEM_ID.equals(",
                "CookwareSingleIngredientRules.STOCKPOT_LID_ITEM_ID.equals(",
                "CookwareSingleIngredientRules.shouldRejectPotRightClick(")) {
            assertTrue(gate.contains(marker), "CookwareSingleIngredientGate missing " + marker);
        }
    }

    // ---------------------------------------------------------------- event-stage pot guard matrix

    private static boolean rejectPotRightClick(
            String blockId,
            boolean fieryExempt,
            boolean heatedByStove,
            int status,
            List<String> existing,
            String candidate,
            boolean container,
            boolean oil,
            boolean shovel,
            boolean lid,
            boolean blocklist,
            boolean blockItem,
            boolean food,
            boolean cakeOrSeed) {
        return CookwareSingleIngredientRules.shouldRejectPotRightClick(
                blockId, fieryExempt, heatedByStove, status, existing, candidate,
                candidate == null || candidate.isEmpty(),
                container, oil, shovel, lid, blocklist, blockItem, food, cakeOrSeed);
    }

    @Test
    void eventStageGuardRejectsSecondIngredientMatrixForMainAndOffHandNormalAndSneak() {
        String pot = CookwareSingleIngredientRules.POT_BLOCK_ID;
        String stockpot = CookwareSingleIngredientRules.STOCKPOT_BLOCK_ID;
        assertEquals("kaleidoscope_cookery:pot", pot);
        assertEquals("kaleidoscope_cookery:stockpot", stockpot);
        assertEquals("kaleidoscope_cookery:stockpot_lid", CookwareSingleIngredientRules.STOCKPOT_LID_ITEM_ID);
        assertEquals("kaleidoscope_cookery:oil_pot", CookwareSingleIngredientRules.OIL_POT_ITEM_ID);
        assertEquals("kaleidoscope_cookery:ingredient_blocklist",
                CookwareSingleIngredientRules.INGREDIENT_BLOCKLIST_TAG_ID);
        assertEquals(2, CookwareSingleIngredientRules.FINISHED_STATUS_THRESHOLD);

        // The rule has no hand/sneaking parameter on purpose: the event guard passes the event hand's
        // stack and applies identically to main/off hand and normal/sneaking (cookery's useItemOn
        // skips the off hand, NeoForge skips block use while sneaking).
        for (String blockId : List.of(pot, stockpot)) {
            for (boolean sneaking : new boolean[] {false, true}) {
                for (String hand : List.of("main", "off")) {
                    String label = blockId + " hand=" + hand + " sneak=" + sneaking;
                    assertTrue(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF), CARROT,
                            false, false, false, false, false, false, true, false),
                            "ordinary food must be rejected: " + label);
                    assertTrue(rejectPotRightClick(blockId, false, false, 0, List.of("", BEEF), CARROT,
                            false, false, false, false, false, false, true, false),
                            "first non-empty existing ingredient counts: " + label);
                    assertTrue(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF, CARROT), BEEF,
                            false, false, false, false, false, false, true, false),
                            "candidate differing from any existing ingredient is still second type: " + label);
                    // Cake: vanilla BlockItem without FoodProperties; food-like via cake flag.
                    assertTrue(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF), "minecraft:cake",
                            false, false, false, false, false, true, false, true),
                            "cake food BlockItem must be rejected: " + label);
                    // Edible-crop seed: BlockItem, no FoodProperties.
                    assertTrue(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF), "minecraft:wheat_seeds",
                            false, false, false, false, false, true, false, true),
                            "seed BlockItem must be rejected: " + label);
                    // Cookery meal BlockItem with FoodProperties (e.g. bowl food block item).
                    assertTrue(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF),
                            "kaleidoscope_cookery:rice_bowl",
                            false, false, false, false, false, true, true, false),
                            "food BlockItem must be rejected: " + label);
                    // Same ingredient is allowed (vanilla path keeps adding it).
                    assertFalse(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF), BEEF,
                            false, false, false, false, false, false, true, false),
                            "same ingredient must stay allowed: " + label);
                    // Plain non-food building block sneak placement must stay allowed.
                    assertFalse(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF), "minecraft:cobblestone",
                            false, false, false, false, false, true, false, false),
                            "cobblestone sneak placement must stay allowed: " + label);
                    assertFalse(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF), "minecraft:torch",
                            false, false, false, false, false, true, false, false),
                            "torch sneak placement must stay allowed: " + label);
                    // Empty-hand take / take containers stay allowed.
                    assertFalse(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF), "",
                            false, false, false, false, false, false, false, false),
                            "empty hand must stay allowed: " + label);
                    assertFalse(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF), "minecraft:bowl",
                            true, false, false, false, false, false, false, false),
                            "take container (bowl / INGREDIENT_CONTAINER) must stay allowed: " + label);
                    // Oil (item tag / oil pot), kitchen shovel, stockpot lid, soup base bucket stay allowed.
                    assertFalse(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF), "kaleidoscope_cookery:oil",
                            false, true, false, false, false, false, false, false),
                            "oil must stay allowed: " + label);
                    assertFalse(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF), "kaleidoscope_cookery:oil_pot",
                            false, true, false, false, false, true, false, false),
                            "oil pot must stay allowed: " + label);
                    assertFalse(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF),
                            "kaleidoscope_cookery:kitchen_shovel",
                            false, false, true, false, false, false, false, false),
                            "kitchen shovel must stay allowed: " + label);
                    assertFalse(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF),
                            "kaleidoscope_cookery:stockpot_lid",
                            false, false, false, true, false, false, false, false),
                            "stockpot lid must stay allowed: " + label);
                    assertFalse(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF), "minecraft:water_bucket",
                            true, false, false, false, true, false, false, false),
                            "soup base bucket (blocklist + container) must stay allowed: " + label);
                    assertFalse(rejectPotRightClick(blockId, false, false, 0, List.of(BEEF), "minecraft:iron_pickaxe",
                            false, false, false, false, true, false, false, false),
                            "ingredient_blocklist item must stay allowed: " + label);
                }
            }
        }

        // Empty pot / first ingredient is not intercepted.
        assertFalse(rejectPotRightClick(pot, false, false, 0, List.of("", "", "", ""), CARROT,
                false, false, false, false, false, false, true, false));
        assertFalse(rejectPotRightClick(pot, false, false, 0, null, CARROT,
                false, false, false, false, false, false, true, false));
        // Stove heat and Twilight fiery pot exemption keep vanilla multi-ingredient behavior.
        assertFalse(rejectPotRightClick(pot, false, true, 0, List.of(BEEF), CARROT,
                false, false, false, false, false, false, true, false));
        assertFalse(rejectPotRightClick(pot, true, false, 0, List.of(BEEF), CARROT,
                false, false, false, false, false, false, true, false));
        // Finished / take-product stage (status >= 2) must never be intercepted.
        assertFalse(rejectPotRightClick(pot, false, false, 2, List.of(BEEF), CARROT,
                false, false, false, false, false, false, true, false));
        assertFalse(rejectPotRightClick(stockpot, false, false, 3, List.of(BEEF), CARROT,
                false, false, false, false, false, false, true, false));
        // Other blocks are never touched.
        assertFalse(rejectPotRightClick("minecraft:furnace", false, false, 0, List.of(BEEF), CARROT,
                false, false, false, false, false, false, true, false));
        assertFalse(rejectPotRightClick("kaleidoscope_twilight:fiery_pot", false, false, 0, List.of(BEEF), CARROT,
                false, false, false, false, false, false, true, false));
        assertFalse(rejectPotRightClick(null, false, false, 0, List.of(BEEF), CARROT,
                false, false, false, false, false, false, true, false));

        // Pure candidate classification sanity.
        assertFalse(CookwareSingleIngredientRules.isPotEventStageCandidate(
                true, false, false, false, false, false, false, true, true));
        assertFalse(CookwareSingleIngredientRules.isPotEventStageCandidate(
                false, true, false, false, false, false, false, true, true));
        assertFalse(CookwareSingleIngredientRules.isPotEventStageCandidate(
                false, false, true, false, false, false, false, true, true));
        assertFalse(CookwareSingleIngredientRules.isPotEventStageCandidate(
                false, false, false, true, false, false, false, true, true));
        assertFalse(CookwareSingleIngredientRules.isPotEventStageCandidate(
                false, false, false, false, true, false, false, true, true));
        assertFalse(CookwareSingleIngredientRules.isPotEventStageCandidate(
                false, false, false, false, false, true, false, true, true));
        assertFalse(CookwareSingleIngredientRules.isPotEventStageCandidate(
                false, false, false, false, false, false, true, false, false));
        assertFalse(CookwareSingleIngredientRules.isPotEventStageCandidate(
                false, false, false, false, false, false, false, false, false));
        assertTrue(CookwareSingleIngredientRules.isPotEventStageCandidate(
                false, false, false, false, false, false, false, true, false));
        assertTrue(CookwareSingleIngredientRules.isPotEventStageCandidate(
                false, false, false, false, false, false, true, false, true));
        assertTrue(CookwareSingleIngredientRules.isPotEventStageCandidate(
                false, false, false, false, false, false, true, true, false));
        assertEquals(BEEF, CookwareSingleIngredientRules.firstExistingIngredientId(List.of("", "", BEEF, CARROT)));
        assertEquals("", CookwareSingleIngredientRules.firstExistingIngredientId(List.of("", "")));
        assertEquals("", CookwareSingleIngredientRules.firstExistingIngredientId(null));
    }

    @Test
    void rightClickBlockGuardRejectsPotSecondIngredientForBothHandsAndHandsBeforeSneakForce() throws IOException {
        String guard = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/CookwareInteractionGuard.java");
        for (String marker : List.of(
                "CookwareSingleIngredientRules.isPotOrStockpotBlockId(blockId)",
                "level.getBlockEntity(pos) instanceof CookwareSingleIngredientAccess access",
                "CookwareSingleIngredientGate.shouldRejectPotRightClick(",
                "access.dimblend$getStatusForRule()",
                "access.dimblend$getInputsForRule()",
                "if (!level.isClientSide) {",
                "CookwareSingleIngredientGate.notifyInsufficientHeat(player);",
                "event.setCanceled(true);",
                "event.setCancellationResult(InteractionResult.CONSUME);")) {
            assertTrue(guard.contains(marker), "CookwareInteractionGuard missing " + marker);
        }
        int reject = guard.indexOf("CookwareSingleIngredientGate.shouldRejectPotRightClick(");
        int forceSneak = guard.indexOf("SteamerInteractionRules.shouldForcePotBlockUseForSneakingFood(");
        assertTrue(reject > 0 && forceSneak > reject,
                "pot event-stage rejection must run before the sneaking food force-use fallback");
        String rejectBlock = guard.substring(
                guard.lastIndexOf("if (CookwareSingleIngredientRules.isPotOrStockpotBlockId(blockId)", reject),
                forceSneak);
        assertFalse(rejectBlock.contains("isSecondaryUseActive"),
                "rejection must apply to both normal and sneaking clicks (no sneaking exemption)");
        assertFalse(rejectBlock.contains("InteractionHand."),
                "rejection uses event.getItemStack() (already the event hand) for main and off hand");
    }
}