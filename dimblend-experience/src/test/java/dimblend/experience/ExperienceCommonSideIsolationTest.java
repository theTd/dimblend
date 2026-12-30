package dimblend.experience;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * dimblend-experience 公共侧（common）隔离契约：common mixin 列表与本批公共类不得物理依赖客户端类。
 *
 * <p>测试运行目录随 Gradle 配置可能是模块根、{@code build/} 或仓库根，统一向上定位
 * {@code dimblend_experience.mixins.json} 所在模块根。</p>
 */
class ExperienceCommonSideIsolationTest {

    private static final Pattern CLIENT_IMPORT = Pattern.compile(
            "(?m)^\\s*import\\s+(?:static\\s+)?(?:dimblend\\.experience\\.client\\.|"
                    + "(?:net\\.minecraft|net\\.neoforged\\.neoforge)\\.client\\.)");
    private static final Pattern CLIENT_MIXIN_TARGET = Pattern.compile(
            "(?m)^.*@Mixin.*(?:\\.client\\.|ESClientHandler|SodiumWorldRenderer)");

    /**
     * 历史遗留白名单：common mixin 列表里仅有这一条物理引用客户端类，本批不动；
     * 其余任何 common mixin 都不得再出现客户端 import 或客户端 {@code @Mixin} 目标。
     */
    private static final String LEGACY_CLIENT_COUPLED_MIXIN = "compat.firefighting.WaterIntakeVoidMixin";

    @Test
    void commonMixinListEntriesHaveNoPhysicalClientImportsOrTargets() throws Exception {
        Path moduleRoot = moduleRoot();
        Path config = moduleRoot.resolve("src/main/resources/dimblend_experience.mixins.json");
        var json = JsonParser.parseString(Files.readString(config)).getAsJsonObject();
        String basePackage = json.get("package").getAsString();
        for (var entry : json.getAsJsonArray("mixins")) {
            String relativeName = entry.getAsString();
            if (LEGACY_CLIENT_COUPLED_MIXIN.equals(relativeName)) {
                continue;
            }
            String qualified = basePackage + "." + relativeName;
            int nested = qualified.indexOf('$');
            if (nested >= 0) {
                qualified = qualified.substring(0, nested);
            }
            Path source = moduleRoot.resolve("src/main/java/" + qualified.replace('.', '/') + ".java");
            assertTrue(Files.exists(source), "Missing common mixin source: " + source);
            String code = Files.readString(source);
            assertFalse(CLIENT_IMPORT.matcher(code).find(), qualified);
            assertFalse(CLIENT_MIXIN_TARGET.matcher(code).find(), qualified);
        }
    }

    @Test
    void batchCommonClassesHaveNoPhysicalClientImports() throws Exception {
        Path moduleRoot = moduleRoot();
        List<String> classes = List.of(
                "compat/sable/ForceloadThrustPolicy.java",
                "compat/simurail/BogeyDiagramForceMath.java",
                "compat/simurail/TrainForceGroups.java",
                "compat/cdg/CdgEngineAudioMath.java",
                "compat/coldsweat/ColdSweatHeatSources.java",
                "compat/coldsweat/PoweredGutterHeat.java",
                "compat/connected/BasicBurnerFluidVessel.java",
                "compat/create/PlatinumFluidTankBoilerRules.java",
                "compat/cca/SableLargeConnectorRules.java",
                "compat/yat/FoodBiteThirstHelper.java",
                "compat/connected/LinkedTransmitterDebugSettings.java",
                "compat/create/ItemDrainGrowthBoost.java",
                // Batch 1219: mechanical-arm pre-place rule (Layer B) + TaCZ kill-feed broadcast + gunshot attract
                "compat/create/ArmPrePlaceTargetRules.java",
                "compat/tacz/TaczGunshotAttractRules.java",
                "compat/tacz/TaczGunshotMobAttract.java",
                "compat/tacz/TaczGunshotSableBridge.java",
                // Batch 1220: ammo loudness formula + recipe index (common; tooltip lives in compat/tacz/client)
                "compat/tacz/TaczAmmoLoudnessRules.java",
                "compat/tacz/TaczAmmoLoudnessRegistry.java",
                "compat/tacz/killfeed/KillFeedRules.java",
                "compat/tacz/killfeed/KillFeedBroadcastPayload.java",
                "compat/tacz/killfeed/KillFeedNetwork.java",
                "compat/tacz/killfeed/TaczKillFeedGlobal.java",
                // Batch 1219: Eternal Starlight alloy furnace auto mode (common rules/state/service/network);
                // the client package under compat/starlight/alloyfurnace/client/ is client-only by design
                "compat/starlight/alloyfurnace/AlloyFurnaceAutoRules.java",
                "compat/starlight/alloyfurnace/AlloyFurnaceAutoAccess.java",
                "compat/starlight/alloyfurnace/AlloyFurnaceMenuAutoAccess.java",
                "compat/starlight/alloyfurnace/AlloyFurnaceItemHandler.java",
                "compat/starlight/alloyfurnace/AlloyFurnaceAutoState.java",
                "compat/starlight/alloyfurnace/AlloyFurnaceAutoService.java",
                "compat/starlight/alloyfurnace/network/AlloyFurnaceAutoSyncPayload.java",
                "compat/starlight/alloyfurnace/network/AlloyFurnaceFilterPayload.java",
                "compat/starlight/alloyfurnace/network/AlloyFurnaceAutoPayloads.java",
                // Batch 1225: bogey Jade status (sync/payload/client cache), sculk sensor whistle rules,
                // kitchen ingredient bowls, pending item-frame placements
                "compat/simurail/BogeyJadeStatus.java",
                "compat/simurail/BogeyJadeStatusPayload.java",
                "compat/simurail/BogeyJadeStatusSync.java",
                "compat/simurail/ClientBogeyJadeStatus.java",
                "compat/create/WhistleSculkRules.java",
                "compat/create/WhistleSculkActivation.java",
                "compat/bowls/KitchenIngredientBowls.java",
                "advancement/guide/PendingItemFramePlacements.java",
                // Batch 1228: diagram force categories, deployer restock limit, thruster mounts
                "compat/simulated/DiagramForceDisplayRules.java",
                "compat/create/DeployerRestockRules.java",
                "compat/create/DeployerUnpackingHandler.java",
                "compat/sable/ThrusterMountGuard.java",
                "compat/sable/ThrusterMountRules.java",
                // Batch 1230: ColdSweat negative log math + copycat particle resolver
                "compat/coldsweat/ColdSweatLogMath.java",
                "compat/copycat/CopycatParticleResolver.java",
                // Batch 1230b: drawer enchanted book, firefighting wrench, gauge half-shaft, kinetic wrench guard, train HVAC
                "compat/createitemdrawers/EnchantedBookCanonicalizer.java",
                "compat/createitemdrawers/DrawerEnchantedBookDisplay.java",
                "compat/firefighting/FireFightingWrenchRotation.java",
                "compat/create/GaugeHalfShaftRules.java",
                "compat/create/GaugeShaftSideAccess.java",
                "compat/create/GaugeHalfShaftHelper.java",
                "compat/create/KineticWrenchGuardRules.java",
                "compat/create/KineticWrenchGuard.java",
                "compat/coldsweat/TrainHvacRules.java",
                "compat/coldsweat/PumpDrivenHvacAccess.java",
                "compat/coldsweat/PumpLockedExtractOnlySlot.java",
                "compat/coldsweat/TrainHvacHelper.java",
                "compat/coldsweat/TrainHvacVentRuntime.java");
        for (String relative : classes) {
            Path source = moduleRoot.resolve("src/main/java/dimblend/experience/" + relative);
            assertTrue(Files.exists(source), "Missing common class: " + source);
            assertFalse(CLIENT_IMPORT.matcher(Files.readString(source)).find(), relative);
        }
    }

    private static Path moduleRoot() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("src/main/resources/dimblend_experience.mixins.json"))) {
                return dir;
            }
            Path nested = dir.resolve("dimblend-experience/src/main/resources/dimblend_experience.mixins.json");
            if (Files.isRegularFile(nested)) {
                return dir.resolve("dimblend-experience");
            }
        }
        throw new IllegalStateException(
                "cannot locate dimblend-experience module root above " + Path.of("").toAbsolutePath());
    }
}
