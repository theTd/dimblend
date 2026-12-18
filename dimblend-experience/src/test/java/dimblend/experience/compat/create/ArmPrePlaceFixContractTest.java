package dimblend.experience.compat.create;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.audit.MixinSourceContractSupport;
import dimblend.experience.compat.bowls.BowlTestBootstrap;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Batch 1219 mechanical-arm "pre-place target" fix contract:
 * <ul>
 *   <li>Layer A — {@code ServerUseItemOnResyncMixin} narrowed to light-sensitive crops only
 *       ({@code SableCropPlacementRules.isLightSensitive}), so plain {@code BlockItem}s such as Create's
 *       arm item never get a spurious slot resync on Sable sub-levels;</li>
 *   <li>Layer B — {@code ArmInteractionPointHandlerMixin} makes Create's
 *       {@code heldItemMainhand != currentItem} reference compare treat a rebuilt-but-identical arm
 *       stack as the same held item ({@link ArmPrePlaceTargetRules#isSameHeldArmStackCopy});</li>
 *   <li>both new mixins are registered in the {@code client} list and gated in {@code DimBlendMixinPlugin},
 *       and declare only private static members (AGENTS.md mixin discipline).</li>
 * </ul>
 */
class ArmPrePlaceFixContractTest {

    private static final String MIXIN_ROOT = "src/main/java/dimblend/experience/mixin/";
    private static final String LAYER_A_SOURCE = MIXIN_ROOT + "ServerUseItemOnResyncMixin.java";
    private static final String LAYER_B_SOURCE =
            MIXIN_ROOT + "client/compat/create/ArmInteractionPointHandlerMixin.java";
    private static final String KILL_FEED_SUPPRESS_SOURCE =
            MIXIN_ROOT + "compat/tacz/TaczKillFeedLocalSuppressMixin.java";

    @BeforeAll
    static void bootstrap() {
        BowlTestBootstrap.initialize();
    }

    // ---- ArmPrePlaceTargetRules (pure) ----

    @Test
    void sameHeldArmStackCopyMatchesRebuiltStacksOfTheSameItemAndComponents() {
        ItemStack held = new ItemStack(Items.IRON_INGOT, 1);
        ItemStack rebuilt = held.copy();

        assertFalse(ArmPrePlaceTargetRules.isSameHeldArmStackCopy(null, null));
        assertFalse(ArmPrePlaceTargetRules.isSameHeldArmStackCopy(held, null));
        assertFalse(ArmPrePlaceTargetRules.isSameHeldArmStackCopy(null, rebuilt));
        assertFalse(ArmPrePlaceTargetRules.isSameHeldArmStackCopy(ItemStack.EMPTY, rebuilt));
        assertFalse(ArmPrePlaceTargetRules.isSameHeldArmStackCopy(held, ItemStack.EMPTY));
        assertFalse(ArmPrePlaceTargetRules.isSameHeldArmStackCopy(ItemStack.EMPTY, ItemStack.EMPTY));

        // Same object: upstream `!=` is already false, the mixin must not touch it.
        assertFalse(ArmPrePlaceTargetRules.isSameHeldArmStackCopy(held, held));

        // The bug: a server slot resync gives the client a brand-new ItemStack of the same item.
        assertTrue(ArmPrePlaceTargetRules.isSameHeldArmStackCopy(held, rebuilt));
        // Count is not part of isSameItemSameComponents: count shifts must not clear the selection either.
        assertTrue(ArmPrePlaceTargetRules.isSameHeldArmStackCopy(held, held.copyWithCount(2)));
    }

    @Test
    void sameHeldArmStackCopyRejectsDifferentItemsAndDifferentComponents() {
        ItemStack held = new ItemStack(Items.IRON_INGOT, 1);
        assertFalse(ArmPrePlaceTargetRules.isSameHeldArmStackCopy(held, new ItemStack(Items.GOLD_INGOT, 1)));

        ItemStack renamed = held.copy();
        renamed.set(DataComponents.CUSTOM_NAME, Component.literal("Arm"));
        assertFalse(ArmPrePlaceTargetRules.isSameHeldArmStackCopy(held, renamed),
                "different components are a different stack and must still clear the selection");
    }

    // ---- Layer A ----

    @Test
    void layerANarrowsServerUseItemOnResyncToLightSensitiveCropsOnly() throws IOException {
        String source = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(LAYER_A_SOURCE));
        String squashed = squash(source);

        assertTrue(squashed.contains("stack.getItem() instanceof BlockItem blockItem"),
                "the HEAD capture still has to pattern-bind the held BlockItem");
        assertTrue(squashed.contains("SableCropPlacementRules.isLightSensitive(blockItem.getBlock())"),
                "Layer A: only light-sensitive crop blocks may arm the RETURN resync");
        assertTrue(source.contains("\"dimblendWasLightSensitiveCrop\""),
                "the @Share slot must be renamed consistently");
        assertEquals(2, countOccurrences(source, "\"dimblendWasLightSensitiveCrop\""),
                "both the HEAD capture and the RETURN handler must use the same @Share name");
        assertFalse(source.contains("dimblendWasBlockItem"),
                "the wide-open BlockItem gate (which also caught Create's arm item) must be gone");
        assertTrue(squashed.contains("require = 1") && squashed.contains("allow = 1"),
                "HEAD injector match count stays pinned");
        assertTrue(squashed.contains("@Share(\"dimblendWasLightSensitiveCrop\") LocalBooleanRef"),
                "both injectors take the shared boolean by MixinExtras @Share");
    }

    // ---- Layer B ----

    @Test
    void layerBMixinTargetsCreateTickAtHeadAndAdoptsTheCopiedStack() throws IOException {
        String source = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(LAYER_B_SOURCE));
        String squashed = squash(source);

        assertTrue(squashed.contains("@Mixin(value = ArmInteractionPointHandler.class, remap = false)"),
                "Layer B mixin must target Create's ArmInteractionPointHandler with remap = false");
        assertTrue(squashed.contains("@Shadow private static ItemStack currentItem;"),
                "the mixin adopts the copied stack by shadowing Create's static currentItem field");
        assertTrue(squashed.contains("@Inject(method = \"tick()V\", at = @At(\"HEAD\"), require = 1, allow = 1, remap = false)"),
                "inject at the HEAD of ArmInteractionPointHandler#tick() with a pinned match count: " + squashed);
        assertTrue(squashed.contains("private static void dimblend$adoptCopiedHeldArm(CallbackInfo ci)"),
                "static target method -> private static handler with a trailing CallbackInfo");
        assertTrue(source.contains("ArmPrePlaceTargetRules.isSameHeldArmStackCopy(held, currentItem)"),
                "decision must go through the unit-tested pure rule");
        assertTrue(squashed.contains("currentItem = held;"),
                "assigning currentItem = held makes Create's `heldItemMainhand != currentItem` false, "
                        + "so currentSelection is kept instead of cleared");
        assertTrue(source.contains("player.getMainHandItem()"),
                "reads the same held stack Create's tick() reads");
        assertEquals(List.of(), MixinSourceContractSupport.findInjectCallbackProblems(source));
    }

    // ---- Kill-feed suppression mixin (Part 1) ----

    @Test
    void killFeedSuppressMixinCancelsUpstreamOnKillAtHeadOnlyWhenGlobalIsOn() throws IOException {
        String source = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(KILL_FEED_SUPPRESS_SOURCE));
        String squashed = squash(source);

        assertTrue(squashed.contains("@Mixin(targets = \"com.samir.taczkillfeed.TaczKillFeed\", remap = false)"),
                "string target: tacz_kill_feed is not a compile-time dependency");
        assertTrue(squashed.contains(
                        "@Inject(method = \"onKill(Lcom/tacz/guns/api/event/common/EntityKillByGunEvent;)V\", "
                                + "at = @At(\"HEAD\"), cancellable = true, require = 1, allow = 1, remap = false)"),
                "must inject at HEAD of TaczKillFeed#onKill (exact descriptor, pinned, cancellable): " + squashed);
        assertTrue(squashed.contains("private static void dimblend$suppressLocalWhenGlobal(CallbackInfo ci)"));
        assertTrue(source.contains("TuningSettings.isKillFeedGlobalEnabled()"),
                "gate on the synced switch so a dedicated-server client knows the server's live value");
        assertTrue(source.contains("ci.cancel()"),
                "cancel the upstream local kill-feed line when the global broadcast is on");
        assertFalse(source.contains("ServerMessageGunKill"),
                "never touch TaCZ's own kill packet (hit marker / kill counter must keep working)");
        assertEquals(List.of(), MixinSourceContractSupport.findInjectCallbackProblems(source));
    }

    // ---- Registration + gating + mixin hygiene ----

    @Test
    void newMixinClientEntriesAreRegisteredInClientListOnly() throws IOException {
        String json = read("src/main/resources/dimblend_experience.mixins.json");
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();

        List<String> common = strings(root.getAsJsonArray("mixins"));
        List<String> client = strings(root.getAsJsonArray("client"));

        assertTrue(client.contains("compat.tacz.TaczKillFeedLocalSuppressMixin"));
        assertFalse(common.contains("compat.tacz.TaczKillFeedLocalSuppressMixin"),
                "suppression mixin is client-only (it cancels a client-side event subscriber)");
        assertTrue(client.contains("client.compat.create.ArmInteractionPointHandlerMixin"));
        assertFalse(common.contains("client.compat.create.ArmInteractionPointHandlerMixin"),
                "ArmInteractionPointHandler is a @EventBusSubscriber(Dist.CLIENT) class");
    }

    @Test
    void newMixinsAreGatedInTheMixinPlugin() throws IOException {
        String plugin = read("src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java");
        String squashed = squash(plugin);

        assertTrue(plugin.contains("TaczKillFeedLocalSuppressMixin"));
        assertTrue(squashed.contains("isLoaded(\"tacz_kill_feed\")"));
        assertTrue(squashed.contains("classPresent(\"com.samir.taczkillfeed.TaczKillFeed\")"));
        assertTrue(squashed.contains("classPresent(\"com.samir.taczkillfeed.FeedState\")"));

        assertTrue(plugin.contains("ArmInteractionPointHandlerMixin"));
        assertTrue(squashed.contains("isLoaded(\"create\")"));
        assertTrue(squashed.contains(
                "classPresent(\"com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPointHandler\")"),
                "Create gate must check the target class is present before applying the mixin");
    }

    @Test
    void newMixinsDeclareNoNonPrivateStaticMembers() throws IOException {
        for (String path : List.of(LAYER_B_SOURCE, KILL_FEED_SUPPRESS_SOURCE)) {
            String source = MixinSourceContractSupport.stripComments(
                    MixinSourceContractSupport.readSource(path));
            for (String line : source.split("\\R")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("import") || trimmed.startsWith("@")) {
                    continue;
                }
                if (trimmed.contains(" static ") || trimmed.startsWith("static ")) {
                    assertTrue(trimmed.contains("private static"),
                            path + ": non-private static mixin member leaks into the target: " + trimmed);
                }
            }
        }
    }

    @Test
    void entryPointsRegisterTheBatch1219Hooks() throws IOException {
        String dimBlend = read("src/main/java/dimblend/experience/DimBlend.java");
        assertTrue(dimBlend.contains("dimblend.experience.compat.tacz.killfeed.TaczKillFeedGlobal.register()"));
        assertTrue(dimBlend.contains("dimblend.experience.compat.tacz.TaczGunshotMobAttract.register()"));
        // Both registrations must sit inside the single ModList tacz gate, never at class-load time.
        int gate = dimBlend.indexOf("ModList.get().isLoaded(\"tacz\")");
        assertTrue(gate >= 0);
        assertTrue(dimBlend.indexOf("TaczKillFeedGlobal.register()") > gate);
        assertTrue(dimBlend.indexOf("TaczGunshotMobAttract.register()") > gate);

        String client = read("src/main/java/dimblend/experience/client/DimBlendClient.java");
        assertTrue(client.contains("KillFeedNetwork.BROADCAST_RECEIVER.install"));
        assertTrue(client.contains("TaczKillFeedClient::receive"));
    }

    // ---- helpers ----

    /** Collapses whitespace (including line breaks inside multi-line annotations) to canonical single spaces. */
    private static String squash(String text) {
        return text.replaceAll("\\s+", " ").replace("( ", "(").replace(" )", ")");
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int idx = text.indexOf(needle, from);
            if (idx < 0) {
                return count;
            }
            count++;
            from = idx + needle.length();
        }
    }

    private static List<String> strings(com.google.gson.JsonArray array) {
        assertNotNull(array, "missing mixin list in dimblend_experience.mixins.json");
        return java.util.stream.StreamSupport.stream(array.spliterator(), false)
                .map(e -> e.getAsString())
                .toList();
    }

    private static String read(String relativePath) throws IOException {
        Path moduleRoot = Path.of("").toAbsolutePath();
        List<Path> candidates = List.of(
                moduleRoot.resolve(relativePath),
                moduleRoot.resolve("dimblend-experience").resolve(relativePath));
        for (Path candidate : candidates) {
            if (Files.exists(candidate)) {
                return Files.readString(candidate, StandardCharsets.UTF_8);
            }
        }
        throw new IllegalStateException("Could not locate " + relativePath + " from " + moduleRoot);
    }
}