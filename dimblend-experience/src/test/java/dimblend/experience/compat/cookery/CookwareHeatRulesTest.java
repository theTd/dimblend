package dimblend.experience.compat.cookery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pure-rule matrix for {@link CookwareHeatRules}: strict heat-source whitelists for pot,
 * stockpot, teapot and steamer (plain campfire only, plus Create / Create Addition burning blaze
 * burners as lit stoves), plus static Mixin registration/signature contracts for the four
 * {@code hasHeatSource(Level)} HEAD injectors.
 */
class CookwareHeatRulesTest {

    private static final String STOVE = "kaleidoscope_cookery:stove";
    private static final List<String> STOVES = List.of(
            "kaleidoscope_cookery:stove",
            "kaleidoscope_nether:nether_stove",
            "kaleidoscope_sculk:deepslate_stove",
            "kaleidoscope_twilight:twilight_stove",
            "kaleidoscope_end:end_stove");
    private static final String CAMPFIRE = "minecraft:campfire";
    private static final String SOUL_CAMPFIRE = "minecraft:soul_campfire";
    private static final String STEAMER_CAMPFIRE = "dimblend_experience:steamer_campfire";
    private static final String BLAZE_BURNER = "create:blaze_burner";
    private static final String LIQUID_BLAZE_BURNER = "createaddition:liquid_blaze_burner";
    private static final String LIT_BLAZE_BURNER = "create:lit_blaze_burner";
    private static final List<String> BLAZE_BURNERS = List.of(BLAZE_BURNER, LIQUID_BLAZE_BURNER);
    private static final List<String> BLAZE_BURNING_HEAT_LEVELS = List.of("fading", "kindled", "seething");
    private static final List<String> BLAZE_NON_BURNING_HEAT_LEVELS = List.of("none", "smouldering");
    private static final String FIERY_POT = "kaleidoscope_twilight:fiery_pot";
    private static final String FIERY_STOCKPOT = "kaleidoscope_twilight:fiery_stockpot";

    private static final List<String> NON_HEAT_BLOCKS = List.of(
            "minecraft:lava",
            "minecraft:fire",
            "minecraft:soul_fire",
            "minecraft:magma_block",
            "minecraft:furnace",
            "minecraft:blast_furnace",
            "minecraft:smoker",
            "minecraft:campfire_log",
            "kaleidoscope_grilling:grill",
            LIT_BLAZE_BURNER,
            "createlowheated:basic_burner",
            "kaleidoscope_chinesefood:torreya_campfire",
            "kaleidoscope_nether:obsidian_soul_campfire",
            "dimblend_experience:hot_kettle");

    @Test
    void constantsMatchBriefAndStoveIdsAreReused() {
        assertEquals(Set.of(CAMPFIRE), CookwareHeatRules.CAMPFIRE_IDS,
                "decision #3: only plain minecraft:campfire is whitelisted");
        assertEquals(CAMPFIRE, CookwareHeatRules.CAMPFIRE_ID);
        assertEquals(SOUL_CAMPFIRE, CookwareHeatRules.SOUL_CAMPFIRE_ID);
        assertEquals(StoveSmolderProperty.STOVE_IDS, CookwareHeatRules.STOVE_IDS);
        assertTrue(CookwareHeatRules.TWILIGHT_FIERY_POT_EXEMPT);
        assertEquals(Set.of(FIERY_POT, FIERY_STOCKPOT), CookwareHeatRules.FIERY_POT_IDS);
        assertEquals("dimblend_experience:steamer_campfire", CookwareHeatRules.STEAMER_CAMPFIRE_ID_STRING);
        assertEquals(5, CookwareHeatRules.STOVE_IDS.size());

        assertEquals(Set.of(BLAZE_BURNER, LIQUID_BLAZE_BURNER), CookwareHeatRules.BLAZE_BURNER_IDS);
        assertEquals("blaze", CookwareHeatRules.BLAZE_PROPERTY);
        assertEquals(Set.of("fading", "kindled", "seething"), CookwareHeatRules.BLAZE_LIT_HEAT_VALUES);
    }

    @Test
    void plainCampfiresOnlyAcceptPlainVanillaCampfire() {
        assertTrue(CookwareHeatRules.isPlainCampfire(CAMPFIRE));
        assertTrue(CookwareHeatRules.isPlainCampfireHeat(CAMPFIRE, true));
        assertFalse(CookwareHeatRules.isPlainCampfireHeat(CAMPFIRE, false));
        assertFalse(CookwareHeatRules.isPlainCampfire(SOUL_CAMPFIRE),
                "decision #3: soul campfire is no longer a plain heat campfire");
        assertFalse(CookwareHeatRules.isPlainCampfireHeat(SOUL_CAMPFIRE, true));
        assertFalse(CookwareHeatRules.isPlainCampfire("kaleidoscope_chinesefood:torreya_campfire"));
        assertFalse(CookwareHeatRules.isPlainCampfire("kaleidoscope_nether:obsidian_soul_campfire"));
        assertFalse(CookwareHeatRules.isPlainCampfire(STEAMER_CAMPFIRE));
        assertFalse(CookwareHeatRules.isPlainCampfire((String) null));
    }

    @Test
    void stoveHeatRequiresLitAndNotSmoldering() {
        for (String stove : STOVES) {
            assertTrue(CookwareHeatRules.isStoveHeat(stove, true, false), stove + " lit");
            assertFalse(CookwareHeatRules.isStoveHeat(stove, false, true), stove + " smoldering");
            assertFalse(CookwareHeatRules.isStoveHeat(stove, false, false), stove + " extinguished");
            assertFalse(CookwareHeatRules.isStoveHeat(stove, true, true), stove + " lit+smoldering");
        }
        assertFalse(CookwareHeatRules.isStoveHeat(CAMPFIRE, true, false));
        assertFalse(CookwareHeatRules.isStoveHeat(STEAMER_CAMPFIRE, true, false));
    }

    @Test
    void blazeBurnersAreLitStovesOnlyWhileBlazeIsFadingKindledOrSeething() {
        for (String burner : BLAZE_BURNERS) {
            assertTrue(CookwareHeatRules.isBlazeBurner(burner), burner);
            for (String level : BLAZE_BURNING_HEAT_LEVELS) {
                assertTrue(CookwareHeatRules.isBlazeBurnerLit(burner, level), burner + " " + level);
                assertTrue(CookwareHeatRules.isLitStove(burner, false, false, level), burner + " " + level);
                assertTrue(CookwareHeatRules.isHeatSourceForPot(burner, false, false, level), burner + " " + level);
                assertTrue(CookwareHeatRules.isHeatSourceForStockpot(burner, false, false, level), burner + " " + level);
                assertTrue(CookwareHeatRules.isHeatSourceForTeapot(burner, false, false, level), burner + " " + level);
                assertTrue(CookwareHeatRules.isStoveHeatForSingleIngredient(burner, false, false, level),
                        burner + " " + level + " → treated as a lit stove, multi-ingredient allowed");
                // Steamer still refuses every blaze burner — only a lit steamer campfire with water works.
                assertFalse(CookwareHeatRules.isHeatSourceForSteamer(burner, true, false, 1500), burner + " " + level);
            }
            for (String level : BLAZE_NON_BURNING_HEAT_LEVELS) {
                assertFalse(CookwareHeatRules.isBlazeBurnerLit(burner, level), burner + " " + level);
                assertFalse(CookwareHeatRules.isLitStove(burner, false, false, level), burner + " " + level);
                assertFalse(CookwareHeatRules.isHeatSourceForPot(burner, false, false, level), burner + " " + level);
                assertFalse(CookwareHeatRules.isHeatSourceForStockpot(burner, false, false, level), burner + " " + level);
                assertFalse(CookwareHeatRules.isHeatSourceForTeapot(burner, true, false, level), burner + " " + level);
                assertFalse(CookwareHeatRules.isStoveHeatForSingleIngredient(burner, true, false, level),
                        burner + " " + level);
            }
            assertFalse(CookwareHeatRules.isHeatSourceForPot(burner, true, false),
                    burner + " without a blaze value must not count as heat");
            assertFalse(CookwareHeatRules.isHeatSourceForTeapot(burner, true, false), burner);
            assertFalse(CookwareHeatRules.isHeatSourceForPot(burner, false, false, null), burner + " null");
            assertFalse(CookwareHeatRules.isBlazeBurnerLit(burner, ""), burner + " empty");
            assertFalse(CookwareHeatRules.isBlazeBurnerLit(burner, null), burner + " null");
            assertFalse(CookwareHeatRules.isBlazeBurnerLit(burner, "KINDLED"), burner + " enum constant name");
        }
        assertFalse(CookwareHeatRules.isBlazeBurner(LIT_BLAZE_BURNER), "flame without a blaze is not a stove");
        assertFalse(CookwareHeatRules.isBlazeBurnerLit(LIT_BLAZE_BURNER, "seething"));
        assertFalse(CookwareHeatRules.isHeatSourceForPot(LIT_BLAZE_BURNER, true, false, "kindled"));
        assertFalse(CookwareHeatRules.isHeatSourceForTeapot(LIT_BLAZE_BURNER, true, false, "kindled"));
        assertFalse(CookwareHeatRules.isBlazeBurner(STOVE));
        assertFalse(CookwareHeatRules.isBlazeBurner(CAMPFIRE));
        assertFalse(CookwareHeatRules.isBlazeBurner((String) null));
        assertFalse(CookwareHeatRules.isBlazeBurnerLit(STOVE, "kindled"));
        assertFalse(CookwareHeatRules.isBlazeBurnerLit(STEAMER_CAMPFIRE, "seething"));
    }

    @Test
    void blazeBurnerRulesReadBlazePropertyByNameWithoutCreateDependency() throws IOException {
        String source = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/CookwareHeatRules.java");
        assertTrue(source.contains("public static final String BLAZE_PROPERTY = \"blaze\""));
        assertTrue(source.contains("BLAZE_PROPERTY.equals(property.getName())"));
        assertTrue(source.contains("value instanceof StringRepresentable representable"));
        assertTrue(source.contains("representable.getSerializedName()"));
        assertTrue(source.contains("state.getProperties()"));
        assertFalse(source.contains("import com.simibubi"), "no compile-time Create dependency");
        assertFalse(source.contains("import com.mrh0"), "no compile-time Create Addition dependency");
        assertFalse(source.contains("import com."), "no third-party imports at all in pure rules");
        assertTrue(source.contains("public static boolean isLitStove(BlockState state)"));
        assertTrue(source.contains("blazeValue(state)"));
        assertTrue(source.contains("isHeatSourceForPot(BlockState below)"));
        assertTrue(source.contains("isHeatSourceForTeapot(BlockState below)"));
    }

    @Test
    void potAndStockpotShareTheExactSameWhitelist() {
        for (String stove : STOVES) {
            assertTrue(CookwareHeatRules.isHeatSourceForPot(stove, true, false), stove);
            assertTrue(CookwareHeatRules.isHeatSourceForStockpot(stove, true, false), stove);
            assertFalse(CookwareHeatRules.isHeatSourceForPot(stove, false, true), stove + " smoldering");
            assertFalse(CookwareHeatRules.isHeatSourceForStockpot(stove, false, true), stove + " smoldering");
        }
        assertTrue(CookwareHeatRules.isHeatSourceForPot(CAMPFIRE, true, false));
        assertTrue(CookwareHeatRules.isHeatSourceForStockpot(CAMPFIRE, true, false));
        assertFalse(CookwareHeatRules.isHeatSourceForPot(CAMPFIRE, false, false), "campfire unlit");
        assertFalse(CookwareHeatRules.isHeatSourceForStockpot(CAMPFIRE, false, false), "campfire unlit");
        assertFalse(CookwareHeatRules.isHeatSourceForPot(SOUL_CAMPFIRE, true, false),
                "decision #3: soul campfire is not a pot heat source");
        assertFalse(CookwareHeatRules.isHeatSourceForStockpot(SOUL_CAMPFIRE, true, false),
                "decision #3: soul campfire is not a stockpot heat source");
        assertTrue(CookwareHeatRules.isHeatSourceForPot(STEAMER_CAMPFIRE, true, false));
        assertTrue(CookwareHeatRules.isHeatSourceForStockpot(STEAMER_CAMPFIRE, true, false));
        assertFalse(CookwareHeatRules.isHeatSourceForPot(STEAMER_CAMPFIRE, false, true));
        assertFalse(CookwareHeatRules.isHeatSourceForStockpot(STEAMER_CAMPFIRE, false, true));
        assertFalse(CookwareHeatRules.isHeatSourceForPot(STEAMER_CAMPFIRE, true, true));
        assertFalse(CookwareHeatRules.isHeatSourceForStockpot(STEAMER_CAMPFIRE, true, true));
        for (String other : NON_HEAT_BLOCKS) {
            assertFalse(CookwareHeatRules.isHeatSourceForPot(other, true, false), other);
            assertFalse(CookwareHeatRules.isHeatSourceForStockpot(other, true, false), other);
        }
        for (String burner : BLAZE_BURNERS) {
            for (String level : BLAZE_BURNING_HEAT_LEVELS) {
                assertEquals(
                        CookwareHeatRules.isHeatSourceForPot(burner, true, false, level),
                        CookwareHeatRules.isHeatSourceForStockpot(burner, true, false, level));
                assertTrue(CookwareHeatRules.isHeatSourceForPot(burner, true, false, level));
            }
        }
        for (String stove : STOVES) {
            assertEquals(
                    CookwareHeatRules.isHeatSourceForPot(stove, true, false),
                    CookwareHeatRules.isHeatSourceForStockpot(stove, true, false));
        }
    }

    @Test
    void teapotOnlyAcceptsLitNonSmolderingStovesAndBurningBlazeBurners() {
        for (String stove : STOVES) {
            assertTrue(CookwareHeatRules.isHeatSourceForTeapot(stove, true, false), stove);
            assertFalse(CookwareHeatRules.isHeatSourceForTeapot(stove, false, true), stove + " smoldering");
            assertFalse(CookwareHeatRules.isHeatSourceForTeapot(stove, false, false), stove + " off");
        }
        for (String burner : BLAZE_BURNERS) {
            for (String level : BLAZE_BURNING_HEAT_LEVELS) {
                assertTrue(CookwareHeatRules.isHeatSourceForTeapot(burner, true, false, level), burner + " " + level);
            }
        }
        assertFalse(CookwareHeatRules.isHeatSourceForTeapot(CAMPFIRE, true, false), CAMPFIRE);
        assertFalse(CookwareHeatRules.isHeatSourceForTeapot(SOUL_CAMPFIRE, true, false), SOUL_CAMPFIRE);
        assertFalse(CookwareHeatRules.isHeatSourceForTeapot(STEAMER_CAMPFIRE, true, false));
        for (String other : NON_HEAT_BLOCKS) {
            assertFalse(CookwareHeatRules.isHeatSourceForTeapot(other, true, false), other);
        }
    }

    @Test
    void steamerOnlyAcceptsLitNonSmolderingSteamerCampfireWithWater() {
        assertTrue(CookwareHeatRules.isHeatSourceForSteamer(STEAMER_CAMPFIRE, true, false, 1));
        assertTrue(CookwareHeatRules.isHeatSourceForSteamer(STEAMER_CAMPFIRE, true, false, 1500));
        assertFalse(CookwareHeatRules.isHeatSourceForSteamer(STEAMER_CAMPFIRE, true, false, 0),
                "no water → no steam heat");
        assertFalse(CookwareHeatRules.isHeatSourceForSteamer(STEAMER_CAMPFIRE, false, true, 1500));
        assertFalse(CookwareHeatRules.isHeatSourceForSteamer(STEAMER_CAMPFIRE, false, false, 1500));
        assertFalse(CookwareHeatRules.isHeatSourceForSteamer(STEAMER_CAMPFIRE, true, true, 1500));
        for (String stove : STOVES) {
            assertFalse(CookwareHeatRules.isHeatSourceForSteamer(stove, true, false, 1500), stove);
        }
        for (String burner : BLAZE_BURNERS) {
            assertFalse(CookwareHeatRules.isHeatSourceForSteamer(burner, true, false, 1500), burner);
        }
        assertFalse(CookwareHeatRules.isHeatSourceForSteamer(CAMPFIRE, true, false, 1500), CAMPFIRE);
        assertFalse(CookwareHeatRules.isHeatSourceForSteamer(SOUL_CAMPFIRE, true, false, 1500), SOUL_CAMPFIRE);
        for (String other : NON_HEAT_BLOCKS) {
            assertFalse(CookwareHeatRules.isHeatSourceForSteamer(other, true, false, 1500), other);
        }
    }

    @Test
    void singleIngredientStoveHeatIncludesBurningBlazeBurnersOnly() {
        for (String stove : STOVES) {
            assertTrue(CookwareHeatRules.isStoveHeatForSingleIngredient(stove, true, false), stove);
            assertFalse(CookwareHeatRules.isStoveHeatForSingleIngredient(stove, false, true), stove);
            assertFalse(CookwareHeatRules.isStoveHeatForSingleIngredient(stove, false, false), stove);
        }
        for (String burner : BLAZE_BURNERS) {
            for (String level : BLAZE_BURNING_HEAT_LEVELS) {
                assertTrue(CookwareHeatRules.isStoveHeatForSingleIngredient(burner, true, false, level),
                        burner + " " + level);
                assertTrue(CookwareHeatRules.isLitStove(burner, true, false, level), burner + " " + level);
            }
            for (String level : BLAZE_NON_BURNING_HEAT_LEVELS) {
                assertFalse(CookwareHeatRules.isStoveHeatForSingleIngredient(burner, true, false, level),
                        burner + " " + level);
                assertFalse(CookwareHeatRules.isLitStove(burner, true, false, level), burner + " " + level);
            }
        }
        assertFalse(CookwareHeatRules.isStoveHeatForSingleIngredient(LIT_BLAZE_BURNER, true, false, "seething"));
        assertFalse(CookwareHeatRules.isStoveHeatForSingleIngredient(STEAMER_CAMPFIRE, true, false));
        assertFalse(CookwareHeatRules.isStoveHeatForSingleIngredient(CAMPFIRE, true, false));
        assertFalse(CookwareHeatRules.isStoveHeatForSingleIngredient(SOUL_CAMPFIRE, true, false));
    }

    @Test
    void twilightFieryPotsAreExempt() {
        assertTrue(CookwareHeatRules.isFieryPot(FIERY_POT));
        assertTrue(CookwareHeatRules.isFieryPot(FIERY_STOCKPOT));
        assertFalse(CookwareHeatRules.isFieryPot("kaleidoscope_cookery:stockpot"));
        assertFalse(CookwareHeatRules.isFieryPot("kaleidoscope_cookery:pot"));
        assertFalse(CookwareHeatRules.isFieryPot(STEAMER_CAMPFIRE));
        assertFalse(CookwareHeatRules.isFieryPot((String) null));
    }

    // ---------------------------------------------------------------- Mixin contracts

    private record HeatMixinSpec(String fileName, String targetClass, String expectedCall) {
    }

    private static final List<HeatMixinSpec> HEAT_MIXINS = List.of(
            new HeatMixinSpec(
                    "PotBlockEntityHeatMixin.java",
                    "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.PotBlockEntity",
                    "CookwareHeatRules.hasHeatForPot(level, this.getBlockPos())"),
            new HeatMixinSpec(
                    "StockpotBlockEntityHeatMixin.java",
                    "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity",
                    "CookwareHeatRules.hasHeatForStockpot(level, this.getBlockPos())"),
            new HeatMixinSpec(
                    "TeapotBlockEntityHeatMixin.java",
                    "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity",
                    "CookwareHeatRules.hasHeatForTeapot(level, this.getBlockPos())"),
            new HeatMixinSpec(
                    "SteamerBlockEntityHeatMixin.java",
                    "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.SteamerBlockEntity",
                    "CookwareHeatRules.hasHeatForSteamer(level, this.getBlockPos())"));

    @Test
    void fourHeatMixinsDeclarePseudoRemapFalseHeadInjectAndPluginGate() throws IOException {
        String mixinsJson = MixinSourceContractSupport.readSource("src/main/resources/dimblend_experience.mixins.json");
        String plugin = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java");
        for (HeatMixinSpec spec : HEAT_MIXINS) {
            String path = "src/main/java/dimblend/experience/mixin/compat/cookery/" + spec.fileName();
            String source = MixinSourceContractSupport.readSource(path);
            assertTrue(source.contains("@Pseudo"), path + " must be @Pseudo");
            assertTrue(source.contains("@Mixin(targets = \"" + spec.targetClass() + "\", remap = false)"),
                    path + " @Mixin targets/remap");
            assertTrue(source.contains(
                            "@Inject(method = \"hasHeatSource(Lnet/minecraft/world/level/Level;)Z\","),
                    path + " injects hasHeatSource(Level)");
            assertTrue(source.contains("at = @At(\"HEAD\"), cancellable = true, require = 1, allow = 1"),
                    path + " HEAD + cancellable + require/allow 1");
            assertTrue(source.contains(spec.expectedCall()), path + " calls the strict rule");
            assertTrue(source.contains("cir.setReturnValue("), path + " sets the return value");
            assertFalse(source.contains("public void "), path + " handler must stay private");
            String simpleName = spec.fileName().replace(".java", "");
            assertTrue(mixinsJson.contains("\"compat.cookery." + simpleName + "\""),
                    "mixins.json missing " + simpleName);
            assertTrue(plugin.contains(".compat.cookery." + simpleName), "plugin gate missing " + simpleName);
            assertTrue(plugin.contains("classPresent(\"" + spec.targetClass() + "\")"),
                    "plugin gate missing classPresent for " + spec.targetClass());
        }
    }

    @Test
    void potAndStockpotHeatMixinsExemptTwilightFieryBlockBeforeStrictWhitelist() throws IOException {
        for (String file : List.of("PotBlockEntityHeatMixin.java", "StockpotBlockEntityHeatMixin.java")) {
            String source = MixinSourceContractSupport.readSource(
                    "src/main/java/dimblend/experience/mixin/compat/cookery/" + file);
            int fiery = source.indexOf("CookwareHeatRules.isFieryPotBlock(this.getBlockState())");
            int whitelist = source.indexOf("CookwareHeatRules.hasHeatFor");
            assertTrue(fiery > 0, file + " must check fiery exemption");
            assertTrue(whitelist > fiery, file + " fiery exemption must precede the strict whitelist");
            assertTrue(source.contains("cir.setReturnValue(true);"), file + " fiery pots return true");
        }
        for (String file : List.of("TeapotBlockEntityHeatMixin.java", "SteamerBlockEntityHeatMixin.java")) {
            String source = MixinSourceContractSupport.readSource(
                    "src/main/java/dimblend/experience/mixin/compat/cookery/" + file);
            assertFalse(source.contains("isFieryPotBlock"), file + " has no fiery exemption");
        }
    }
}