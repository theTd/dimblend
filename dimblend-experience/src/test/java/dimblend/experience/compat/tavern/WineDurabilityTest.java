package dimblend.experience.compat.tavern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * Pure (registry-free) contract for the shipped drink-durability id list and the four-use maths.
 *
 * <p>Deliberately avoids {@code ItemStack}/{@code Item}: this module's {@code src/test} runs on
 * plain JUnit with no bootstrap, so any {@code Items.*} touch would blow up with a registry error.
 * The list itself is the interesting artefact — it is generated from the pack on disk and every
 * number below is a fingerprint of the 2026-12-05 scan (see {@code shaker_durability_ids.json} for
 * the "how", this test for the "what").</p>
 */
class WineDurabilityTest {

    /** total bottles tracked across all six sources. */
    private static final int EXPECTED_TRACKED = 111;

    /** per-namespace counts; the sum is {@link #EXPECTED_TRACKED}. */
    private static final Map<String, Integer> EXPECTED_BY_NAMESPACE = new LinkedHashMap<>();

    static {
        EXPECTED_BY_NAMESPACE.put("kaleidoscope_tavern", 23);
        EXPECTED_BY_NAMESPACE.put("kaleidoscope_world_liquor", 19);
        EXPECTED_BY_NAMESPACE.put("kaleidoscope_dim_wine", 53);
        EXPECTED_BY_NAMESPACE.put("kaleidoscope_twilight", 14);
        EXPECTED_BY_NAMESPACE.put("kaleidoscope_sculk", 1);
        EXPECTED_BY_NAMESPACE.put("smc", 1);
    }

    @Test
    void shippedListLoadsAndMatchesTheScanFingerprint() {
        Set<ResourceLocation> ids = WineDurability.trackedIds();
        assertFalse(ids.isEmpty(),
                "shipped " + WineDurability.ID_LIST_RESOURCE + " must be on the test classpath; "
                        + "check that processResources feeds src/testRuntime");
        assertEquals(EXPECTED_TRACKED, ids.size(), "tracked bottle count drifted from the scan");

        Map<String, Integer> byNamespace = new LinkedHashMap<>();
        for (ResourceLocation id : ids) {
            byNamespace.merge(id.getNamespace(), 1, Integer::sum);
        }
        assertEquals(EXPECTED_BY_NAMESPACE, byNamespace, "per-source distribution drifted");
    }

    @Test
    void hardExclusionsAreNotTracked() {
        Set<ResourceLocation> ids = WineDurability.trackedIds();
        for (String excluded : List.of(
                "kaleidoscope_tavern:vinegar",
                "kaleidoscope_tavern:watermelon_juice",
                "kaleidoscope_tavern:molotov",
                "kaleidoscope_dim_wine:healing_elixir",
                "minecraft:potion")) {
            assertFalse(ids.contains(ResourceLocation.parse(excluded)), excluded + " must stay a normal item");
            assertFalse(WineDurability.isTrackedId(ResourceLocation.parse(excluded)), excluded);
        }
    }

    @Test
    void sculkBrewIsTrackedThroughTheAddedTagEntry() {
        // the only id that enters through our own data/kaleidoscope_tavern/tags/item/cocktail_ingredient.json
        assertTrue(WineDurability.isTrackedId(ResourceLocation.parse("kaleidoscope_sculk:sculk_brew")));
        // smc:ice_tea is the real registration of the world-liquor "ice_tea" bottle
        assertTrue(WineDurability.isTrackedId(ResourceLocation.parse("smc:ice_tea")));
        assertFalse(WineDurability.isTrackedId(ResourceLocation.parse("kaleidoscope_world_liquor:ice_tea")),
                "world_liquor/ice_tea is not a real id; SMCItems registers it under smc:");
    }

    @Test
    void worldLiquorSoftDrinksAreTrackedByTheBottledFamily() {
        // cola / tonic_water are plain BottledDrinkItem entries (no block form), served by
        // BottledDrinkItemDurabilityMixin; both must be in the list or they would keep stacking.
        assertTrue(WineDurability.isTrackedId(ResourceLocation.parse("kaleidoscope_world_liquor:cola")));
        assertTrue(WineDurability.isTrackedId(ResourceLocation.parse("kaleidoscope_world_liquor:tonic_water")));
    }

    @Test
    void fourUsesAreSpentFromZero() {
        assertEquals(4, WineDurability.MAX_USES);

        assertEquals(1, WineDurability.damageAfterUse(0));
        assertEquals(2, WineDurability.damageAfterUse(1));
        assertEquals(3, WineDurability.damageAfterUse(2));
        assertEquals(4, WineDurability.damageAfterUse(3), "the fourth use is the consumed one");
        assertEquals(4, WineDurability.damageAfterUse(4), "damage clamps at MAX_DAMAGE");

        assertFalse(WineDurability.spendsLastUse(0));
        assertFalse(WineDurability.spendsLastUse(1));
        assertFalse(WineDurability.spendsLastUse(2));
        assertTrue(WineDurability.spendsLastUse(3), "damage 3 is the last use");
        assertTrue(WineDurability.spendsLastUse(4), "a legacy over-damaged bottle still spends its last use");
    }

    @Test
    void usesLeftCountsDownToEmpty() {
        assertEquals(4, WineDurability.usesLeft(0));
        assertEquals(3, WineDurability.usesLeft(1));
        assertEquals(2, WineDurability.usesLeft(2));
        assertEquals(1, WineDurability.usesLeft(3));
        assertEquals(0, WineDurability.usesLeft(4));
        assertEquals(4, WineDurability.usesLeft(-2), "negative damage is treated as fresh");
        assertEquals(0, WineDurability.usesLeft(99), "over-damage never goes negative");
    }

    @Test
    void legacyDamageIsClampedNotDropped() {
        assertEquals(0, WineDurability.clampDamage(-5));
        assertEquals(2, WineDurability.clampDamage(2));
        assertEquals(3, WineDurability.clampDamage(3));
        assertEquals(3, WineDurability.clampDamage(4), "a legacy damage 4 still yields a usable bottle");
        assertEquals(3, WineDurability.clampDamage(99));
    }

    @Test
    void parserAcceptsBothShapesAndSkipsJunk() throws IOException {
        Set<ResourceLocation> bareArray = WineDurability.parse(new StringReader(
                "[\"kaleidoscope_tavern:rum\", \"smc:ice_tea\"]"));
        assertEquals(2, bareArray.size());

        Set<ResourceLocation> wrapped = WineDurability.parse(new StringReader(
                "{\"comment\":[\"x\"],\"generated\":\"2026-12-05\",\"ids\":[\"kaleidoscope_tavern:rum\"]}"));
        assertEquals(Set.of(ResourceLocation.parse("kaleidoscope_tavern:rum")), wrapped);

        Set<ResourceLocation> withJunk = WineDurability.parse(new StringReader(
                "{\"ids\":[\"kaleidoscope_tavern:rum\", \"not a id\", 42, \"\"]}"));
        assertEquals(Set.of(ResourceLocation.parse("kaleidoscope_tavern:rum")), withJunk,
                "malformed entries are skipped, never promoted to a broken id");

        Set<ResourceLocation> deduplicated = WineDurability.parse(new StringReader(
                "[\"kaleidoscope_tavern:rum\",\"kaleidoscope_tavern:rum\"]"));
        assertEquals(1, deduplicated.size(), "duplicates collapse into one entry");
    }

    @Test
    void parserRejectsAnObjectWithoutIds() {
        try {
            WineDurability.parse(new StringReader("{\"comment\":\"nothing here\"}"));
            throw new AssertionError("expected an IllegalStateException for a missing ids array");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("ids"), expected.getMessage());
        }
    }

    @Test
    void auditReportsBothDirections() {
        Set<ResourceLocation> resolved = Set.of(
                ResourceLocation.parse("kaleidoscope_tavern:rum"),
                ResourceLocation.parse("kaleidoscope_tavern:not_a_wine"));
        WineDurability.Audit audit = WineDurability.auditAgainstResolved(resolved, id -> true);
        assertFalse(audit.inSync());
        assertEquals(WineDurability.trackedIds().size() - 1, audit.trackedButNotTagged().size(),
                "everything except rum is missing from the fake snapshot");
        assertEquals(Set.of(ResourceLocation.parse("kaleidoscope_tavern:not_a_wine")),
                audit.taggedButNotTracked(), "a new datapack bottle needs a list recompute");

        WineDurability.Audit inSync = WineDurability.auditAgainstResolved(WineDurability.trackedIds(), id -> true);
        assertTrue(inSync.inSync());
        assertTrue(inSync.trackedButNotTagged().isEmpty());
        assertTrue(inSync.taggedButNotTracked().isEmpty());
    }

    @Test
    void auditSkipsIdsThisPackDidNotRegister() {
        Set<ResourceLocation> tag = new LinkedHashSet<>(WineDurability.trackedIds());
        ResourceLocation absent = WineDurability.trackedIds().iterator().next();
        // The resolved tag of a pack without the optional mod lacks the id as well.
        tag.remove(absent);
        WineDurability.Audit audit = WineDurability.auditAgainstResolved(tag, id -> !id.equals(absent));
        assertTrue(audit.inSync(),
                "an optional-mod id that this pack does not register (dim_wine's Bumblezone series) is not drift");
    }

    @Test
    void auditIgnoresExemptTagMembers() {
        Set<ResourceLocation> tag = new LinkedHashSet<>(WineDurability.trackedIds());
        tag.add(ResourceLocation.parse("minecraft:potion"));
        tag.add(ResourceLocation.parse("kaleidoscope_dim_wine:healing_elixir"));
        tag.add(ResourceLocation.parse("kaleidoscope_dim_wine:crimson_grape"));
        assertTrue(WineDurability.auditAgainstResolved(tag, id -> true).inSync(),
                "potion / healing elixir / crimson grape are excluded on purpose, not missing from the list");
    }

    /** Guards the raw resource text against accidental JSON damage before the loader ever sees it. */
    @Test
    void resourceFileIsWellFormedJsonWithAHeader() throws IOException {
        Path moduleRoot = Path.of("").toAbsolutePath();
        Path resource = moduleRoot.resolve("src/main/resources/" + WineDurability.ID_LIST_RESOURCE);
        if (!Files.isRegularFile(resource)) {
            resource = moduleRoot.resolve("dimblend-experience/src/main/resources/" + WineDurability.ID_LIST_RESOURCE);
        }
        assertTrue(Files.isRegularFile(resource), "missing " + resource);
        try (Reader reader = Files.newBufferedReader(resource, StandardCharsets.UTF_8)) {
            assertEquals(EXPECTED_TRACKED, WineDurability.parse(reader).size());
        }
    }
}
