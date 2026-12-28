package dimblend.experience.compat.simulated;

import static dimblend.experience.compat.simulated.DiagramForceDisplayRules.BALLOON_LIFT;
import static dimblend.experience.compat.simulated.DiagramForceDisplayRules.LEVITATION;
import static dimblend.experience.compat.simulated.DiagramForceDisplayRules.MAGNETIC_FORCE;
import static dimblend.experience.compat.simulated.DiagramForceDisplayRules.mergeForceData;
import static dimblend.experience.compat.simulated.DiagramForceDisplayRules.normalizeEnabledGroups;
import static dimblend.experience.compat.simulated.DiagramForceDisplayRules.visibleGroups;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.google.gson.JsonParser;
import dev.ryanhcode.sable.api.physics.force.QueuedForceGroup.PointForce;
import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

/** Groups are keyed by their id here; the real registry only supplies the id lookup. */
class DiagramForceDisplayRulesTest {

    private static final ResourceLocation LIFT = ResourceLocation.fromNamespaceAndPath("sable", "lift");
    private static final ResourceLocation PROPULSION = ResourceLocation.fromNamespaceAndPath("sable", "propulsion");

    private final PointForce float1 = force(1, 2, 3);
    private final PointForce float2 = force(0, 5, 0);
    private final PointForce balloon = force(-1, 7, 0.5);
    private final PointForce other = force(9, 0, 0);

    private static PointForce force(double x, double y, double z) {
        return new PointForce(new Vector3d(), new Vector3d(x, y, z));
    }

    private static Map<ResourceLocation, List<PointForce>> merge(Map<ResourceLocation, List<PointForce>> forces) {
        return mergeForceData(forces, Function.identity(), () -> LEVITATION);
    }

    private static Vector3d sum(List<PointForce> forces) {
        var total = new Vector3d();
        forces.forEach(f -> total.add(f.force()));
        return total;
    }

    @Test
    void onlyBalloonLiftAndMagnetismAreHidden() {
        assertEquals(Set.of(BALLOON_LIFT, MAGNETIC_FORCE), DiagramForceDisplayRules.HIDDEN_GROUPS);
        assertEquals("sable:levitation", LEVITATION.toString());
        assertEquals("sable:balloon_lift", BALLOON_LIFT.toString());
        assertEquals("sable:magnetic_force", MAGNETIC_FORCE.toString());
    }

    @Test
    void buoyancyIsLevitationThenBalloonWhateverTheMapOrder() {
        for (boolean balloonFirst : new boolean[] {false, true}) {
            var input = new LinkedHashMap<ResourceLocation, List<PointForce>>();
            if (balloonFirst) {
                input.put(BALLOON_LIFT, List.of(balloon));
            }
            input.put(LEVITATION, List.of(float1, float2));
            input.put(MAGNETIC_FORCE, List.of(other));
            input.put(LIFT, List.of(other));
            input.putIfAbsent(BALLOON_LIFT, List.of(balloon));

            var merged = merge(input);
            assertEquals(Set.of(LEVITATION, LIFT), merged.keySet());
            assertEquals(List.of(float1, float2, balloon), merged.get(LEVITATION));
            assertEquals(new Vector3d(0, 14, 3.5), sum(merged.get(LEVITATION)));
            assertEquals(List.of(other), merged.get(LIFT));
        }
    }

    @Test
    void inputMapAndListsAreNotMutated() {
        var levitation = new ArrayList<>(List.of(float1));
        var balloons = new ArrayList<>(List.of(balloon));
        var input = new LinkedHashMap<ResourceLocation, List<PointForce>>();
        input.put(LEVITATION, levitation);
        input.put(BALLOON_LIFT, balloons);
        input.put(MAGNETIC_FORCE, new ArrayList<>(List.of(other)));
        merge(input);
        assertEquals(Set.of(LEVITATION, BALLOON_LIFT, MAGNETIC_FORCE), input.keySet());
        assertEquals(List.of(float1), levitation);
        assertEquals(List.of(balloon), balloons);
        // Merging again (e.g. a packet seen twice) changes nothing.
        assertEquals(merge(input), merge(merge(input)));
        merge(Map.copyOf(input));
    }

    @Test
    void balloonAloneShowsAsBuoyancyAndEmptyGroupsVanish() {
        assertEquals(Map.of(LEVITATION, List.of(balloon)), merge(Map.of(BALLOON_LIFT, List.of(balloon))));
        assertEquals(Map.of(), merge(Map.of(LEVITATION, List.of(), BALLOON_LIFT, List.of(), LIFT, List.of())));
        assertEquals(Map.of(), mergeForceData(Map.of(MAGNETIC_FORCE, List.of(other)), Function.identity(),
                () -> fail("levitation must not be looked up without buoyancy data")));
    }

    @Test
    void oldConfigsAreMigrated() {
        assertEquals(List.of(LEVITATION), normalizeEnabledGroups(List.of(BALLOON_LIFT)));
        assertEquals(List.of(LEVITATION), normalizeEnabledGroups(List.of(LEVITATION)));
        assertEquals(List.of(LEVITATION), normalizeEnabledGroups(List.of(LEVITATION, BALLOON_LIFT)));
        assertEquals(List.of(LEVITATION), normalizeEnabledGroups(List.of(BALLOON_LIFT, LEVITATION)));
        assertEquals(List.of(), normalizeEnabledGroups(List.of(MAGNETIC_FORCE)));
        assertEquals(List.of(PROPULSION, LEVITATION, LIFT),
                normalizeEnabledGroups(List.of(PROPULSION, MAGNETIC_FORCE, BALLOON_LIFT, LIFT)));
        // The toggles add to and remove from this list.
        normalizeEnabledGroups(List.of()).add(LIFT);
    }

    @Test
    void toggleRowsSkipHiddenGroupsInRegistryOrder() {
        var rows = new ArrayList<ResourceLocation>();
        visibleGroups(List.of(LEVITATION, BALLOON_LIFT, PROPULSION, LIFT, MAGNETIC_FORCE).iterator(),
                Function.identity()).forEachRemaining(rows::add);
        assertEquals(List.of(LEVITATION, PROPULSION, LIFT), rows);
    }

    /** Headless JUnit never applies mixins, so pin the client-only registration and the shared gate. */
    @Test
    void mixinsAreClientOnlyAndGatedTogether() throws IOException {
        var config = JsonParser.parseString(MixinSourceContractSupport.readSource(
                "src/main/resources/dimblend_experience.mixins.json")).getAsJsonObject();
        String common = config.getAsJsonArray("mixins").toString();
        String client = config.getAsJsonArray("client").toString();
        for (String name : List.of("DiagramScreenForceMixin", "DiagramConfigAccessor", "DiagramDataPacketAccessor")) {
            assertTrue(client.contains("\"compat.simulated." + name + "\""), name);
            assertFalse(common.contains(name), name);
        }
        String plugin = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java");
        int gate = plugin.indexOf("contains(\".compat.simulated.Diagram\")");
        assertTrue(gate > 0 && gate < plugin.indexOf("contains(\".compat.simulated.\")"),
                "the exact gate must precede the catch-all");
    }
}
