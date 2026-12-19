package dimblend.experience.compat.createsabers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
import org.junit.jupiter.api.Test;

/**
 * Static contract for R3-B (Saber Table 256 RPM gate + 16384 SU stress registration).
 *
 * <p>Bytecode facts verified with {@code javap -p -c} against the modpack's
 * {@code create_sabers-1.21.1+2.0.1.jar}: the block entity is
 * {@code leroidesafk.createsabers.block.SaberTableBlockEntity}; its {@code tick()V} calls
 * {@code KineticBlockEntity.tick()} first (offset 0) and its only {@code getSpeed()} call is
 * {@code invokevirtual SaberTableBlockEntity.getSpeed()F} at offset 92; the class does not
 * override {@code addToTooltip} / {@code addToGoggleTooltip}. Headless JUnit never applies
 * mixins, so this test pins the source shape, registration and plugin gate.</p>
 */
class SaberTableMixinContractTest {

    private static final String MIXIN_SOURCE =
            "src/main/java/dimblend/experience/mixin/compat/createsabers/SaberTableBlockEntityMixin.java";
    private static final String MIXIN_ID = "compat.createsabers.SaberTableBlockEntityMixin";
    private static final String TARGET_CLASS = "leroidesafk.createsabers.block.SaberTableBlockEntity";

    @Test
    void mixinTargetsTheRealBlockEntityAndGatesOnlyTheGetSpeedCallInTick() throws IOException {
        String raw = MixinSourceContractSupport.readSource(MIXIN_SOURCE);
        String stripped = MixinSourceContractSupport.stripComments(raw);
        String flat = stripped.replaceAll("\\s+", " ");

        assertTrue(flat.contains("@Mixin(targets = \"" + TARGET_CLASS + "\", remap = false)"),
                "must target the real create_sabers 2.0.1 class name (block.SaberTableBlockEntity)");
        assertTrue(flat.contains("extends KineticBlockEntity"),
                "mixin must extend KineticBlockEntity so super.addToTooltip/addToGoggleTooltip keep Create's output");
        assertTrue(flat.contains("@WrapOperation( method = \"tick()V\", at = @At( value = \"INVOKE\", "
                        + "target = \"L" + TARGET_CLASS.replace('.', '/') + ";getSpeed()F\"), "
                        + "require = 1, allow = 1)"),
                "must wrap the single getSpeed() call inside tick() with require = 1, allow = 1");
        assertTrue(flat.contains("private float dimblend$gateCraftSpeed(@Coerce Object self, "
                        + "Operation<Float> original)"),
                "handler must be a private instance method (unknown mod type via @Coerce Object)");
        assertTrue(flat.contains("return SaberTableKineticRules.meetsMinimumSpeed(speed) ? speed : 0.0F;"),
                "below-threshold speed must be zeroed so craftProgress freezes");
        assertFalse(stripped.contains("@Inject"), "the gate must not early-return ahead of super.tick()");
        assertFalse(flat.contains("ci.cancel"), "tick() must never be cancelled");

        assertTrue(flat.contains("public boolean addToTooltip(List<Component> tooltip, boolean isPlayerSneaking)"));
        assertTrue(flat.contains("boolean added = super.addToTooltip(tooltip, isPlayerSneaking);"));
        assertTrue(flat.contains("public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking)"));
        assertTrue(flat.contains("boolean added = super.addToGoggleTooltip(tooltip, isPlayerSneaking);"));
        assertTrue(flat.contains("SaberTableKineticRules.shouldWarnLowSpeed(getSpeed())"));
        assertTrue(flat.contains("SaberTableKineticRules.MIN_SPEED_TOOLTIP_KEY"));
        assertTrue(flat.contains("SaberTableKineticRules.MIN_REQUIRED_RPM_DISPLAY"));
        assertTrue(flat.contains("ChatFormatting.RED") && flat.contains("ChatFormatting.GRAY"),
                "low-speed warning red / idle requirement grey");
    }

    @Test
    void mixinIsRegisteredOnCommonListAndGatedOnSabersAndCreate() throws IOException {
        String json = MixinSourceContractSupport.readSource("src/main/resources/dimblend_experience.mixins.json");
        int commonStart = json.indexOf("\"mixins\"");
        int clientStart = json.indexOf("\"client\"");
        int listed = json.indexOf("\"" + MIXIN_ID + "\"");
        assertTrue(commonStart > 0 && clientStart > commonStart);
        assertTrue(listed > commonStart && listed < clientStart,
                "mixin must be on the common list: tick() runs on the logical server and tooltips on the client");
        assertFalse(json.substring(clientStart).contains("\"" + MIXIN_ID + "\""));

        String plugin = MixinSourceContractSupport.stripComments(MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java"));
        int gate = plugin.indexOf("SaberTableBlockEntityMixin");
        assertTrue(gate > 0, "DimBlendMixinPlugin must gate SaberTableBlockEntityMixin");
        int gateEnd = plugin.indexOf('}', gate);
        assertTrue(gateEnd > gate, "gate block must terminate");
        String gateText = plugin.substring(gate, gateEnd).replaceAll("\\s+", " ");
        assertTrue(gateText.contains("isLoaded(\"create_sabers\")"), "gate must require create_sabers");
        assertTrue(gateText.contains("isLoaded(\"create\")"), "gate must require create (KineticBlockEntity superclass)");
        assertTrue(gateText.contains("classPresent(\"" + TARGET_CLASS + "\")"),
                "gate must require the target block entity class to be present");
    }

    @Test
    void stressImpactRegistrationUsesCreateApiAndSaberTableId() throws IOException {
        String raw = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/createsabers/SaberTableStressRegistration.java");
        String flat = MixinSourceContractSupport.stripComments(raw).replaceAll("\\s+", " ");
        assertTrue(flat.contains("BlockStressValues.IMPACTS.register(saberTable, "
                        + "() -> SaberTableKineticRules.BASE_STRESS_IMPACT_PER_RPM)"),
                "must register 64 SU/RPM into Create's BlockStressValues.IMPACTS");
        assertTrue(flat.contains("ResourceLocation.fromNamespaceAndPath(\"create_sabers\", \"saber_table\")"),
                "must resolve create_sabers:saber_table by id (zero compile-time dependency)");
        assertTrue(flat.contains("BuiltInRegistries.BLOCK.getOptional(SABER_TABLE_ID)"),
                "must look up the block from the frozen block registry");

        String dimBlend = MixinSourceContractSupport.stripComments(MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/DimBlend.java")).replaceAll("\\s+", " ");
        int hook = dimBlend.indexOf("SaberTableStressRegistration::register");
        assertTrue(hook > 0, "DimBlend must call SaberTableStressRegistration::register in common setup");
        String around = dimBlend.substring(Math.max(0, hook - 300), hook);
        assertTrue(around.contains("isLoaded(\"create_sabers\")") && around.contains("isLoaded(\"create\")"),
                "registration must be guarded by create_sabers + create presence");
        assertTrue(around.contains("event.enqueueWork("), "must run after registries freeze (FMLCommonSetupEvent)");
    }

    @Test
    void minSpeedTooltipExistsInAllThreeLocales() throws IOException {
        String zhCn = MixinSourceContractSupport.readSource(
                "src/main/resources/assets/dimblend_experience/lang/zh_cn.json");
        String zhTw = MixinSourceContractSupport.readSource(
                "src/main/resources/assets/dimblend_experience/lang/zh_tw.json");
        String enUs = MixinSourceContractSupport.readSource(
                "src/main/resources/assets/dimblend_experience/lang/en_us.json");
        String key = "\"tooltip.dimblend_experience.saber_table.min_speed\"";
        assertEquals(1, countOf(zhCn, key));
        assertEquals(1, countOf(zhTw, key));
        assertEquals(1, countOf(enUs, key));
        assertTrue(zhCn.contains(key + ": \"最低需求转速：%s RPM\""));
        assertTrue(zhTw.contains(key + ": \"最低需求轉速：%s RPM\""));
        assertTrue(enUs.contains(key + ": \"Requires at least %s RPM\""));
    }

    private static int countOf(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int hit = text.indexOf(needle, from);
            if (hit < 0) {
                return count;
            }
            count++;
            from = hit + needle.length();
        }
    }
}