package dimblend.blocks.compat.create;

import com.simibubi.create.infrastructure.ponder.AllCreatePonderTags;

import dimblend.blocks.DimBlendBlocks;
import dimblend.blocks.compat.create.funnel.DumpFunnels;
import dimblend.blocks.compat.create.ponder.DumpFunnelScene;
import dimblend.blocks.compat.create.ponder.DumpGaugeScene;
import dimblend.blocks.compat.create.ponder.TrainChestScenes;
import dimblend.blocks.compat.create.ponder.TrainTubeScenes;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.registration.PonderTagRegistrationHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

/** Client only. Keep optional dependencies out of the plugin's class initialization. */
public class DimBlendBlocksPonderPlugin implements PonderPlugin {
    private static final ResourceLocation GAUGE = ResourceLocation.fromNamespaceAndPath(DimBlendBlocks.MODID, "dump_gauge");
    private static final ResourceLocation CHEST = ResourceLocation.fromNamespaceAndPath(DimBlendBlocks.MODID, "train_ender_chest");
    private static final ResourceLocation TUBE = ResourceLocation.fromNamespaceAndPath(DimBlendBlocks.MODID, "train_pressured_tube");

    @Override
    public String getModId() {
        return DimBlendBlocks.MODID;
    }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.addStoryBoard(DumpFunnels.DUMP_FUNNEL_ID, "logistics/dump_funnel", DumpFunnelScene::extraction);
        if (ModList.get().isLoaded("deployer")) {
            helper.addStoryBoard(GAUGE, "logistics/dump_gauge", DumpGaugeScene::dispatch);
        }
        if (ModList.get().isLoaded("enderstorage") && ModList.get().isLoaded("sable")) {
            helper.addStoryBoard(CHEST, "logistics/train_ender_chest_basics", TrainChestScenes::basics);
            helper.addStoryBoard(CHEST, "logistics/train_ender_chest_locks", TrainChestScenes::locks);
        }
        if (ModList.get().isLoaded("sable")) {
            helper.addStoryBoard(TUBE, "logistics/train_pressured_tube_basics", TrainTubeScenes::basics);
            helper.addStoryBoard(TUBE, "logistics/train_pressured_tube_linking", TrainTubeScenes::linking);
        }
    }

    @Override
    public void registerTags(PonderTagRegistrationHelper<ResourceLocation> helper) {
        helper.addTagToComponent(DumpFunnels.DUMP_FUNNEL_ID, AllCreatePonderTags.LOGISTICS);
        if (ModList.get().isLoaded("deployer")) {
            helper.addTagToComponent(GAUGE, AllCreatePonderTags.HIGH_LOGISTICS);
        }
        if (ModList.get().isLoaded("enderstorage") && ModList.get().isLoaded("sable")) {
            helper.addToComponent(CHEST).add(AllCreatePonderTags.TRAIN_RELATED).add(AllCreatePonderTags.LOGISTICS);
        }
        if (ModList.get().isLoaded("sable")) {
            helper.addToComponent(TUBE).add(AllCreatePonderTags.TRAIN_RELATED).add(AllCreatePonderTags.FLUIDS);
        }
    }
}
