package dimblend.blocks.compat.create;

import com.simibubi.create.infrastructure.ponder.AllCreatePonderTags;

import dimblend.blocks.DimBlendBlocks;
import dimblend.blocks.compat.create.funnel.DumpFunnels;
import dimblend.blocks.compat.create.ponder.CreativeCopycatScenes;
import dimblend.blocks.compat.create.ponder.DumpFunnelScene;
import dimblend.blocks.compat.create.ponder.DumpGaugeScene;
import dimblend.blocks.compat.create.ponder.IsotopeGeneratorScenes;
import dimblend.blocks.compat.create.ponder.RecipeFilterScenes;
import dimblend.blocks.compat.create.ponder.SolarPanelScenes;
import dimblend.blocks.compat.create.ponder.TrainChestScenes;
import dimblend.blocks.compat.create.ponder.TrainKineticScenes;
import dimblend.blocks.compat.create.ponder.TrainTubeScenes;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.registration.PonderTagRegistrationHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

/** Client only. Keep optional dependencies out of the plugin's class initialization. */
public class DimBlendBlocksPonderPlugin implements PonderPlugin {
    private static final ResourceLocation GAUGE = id("dump_gauge");
    private static final ResourceLocation CHEST = id("train_ender_chest");
    private static final ResourceLocation TUBE = id("train_pressured_tube");
    private static final ResourceLocation FILTER = id("recipe_filter");
    private static final ResourceLocation SHAFT = id("creative_shaft");
    private static final ResourceLocation COGWHEEL = id("creative_cogwheel");
    private static final ResourceLocation SLAB = id("creative_copycat_slab");
    private static final ResourceLocation PANEL = id("creative_copycat_panel");
    private static final ResourceLocation BEAM = id("creative_copycat_beam");
    private static final ResourceLocation CLEAN_SLAB = id("creative_clean_copycat_slab");
    private static final ResourceLocation CLEAN_PANEL = id("creative_clean_copycat_panel");
    private static final ResourceLocation SOLAR_PANEL = id("solar_panel");
    private static final ResourceLocation ISOTOPE_GENERATOR = id("isotope_generator");

    @Override
    public String getModId() {
        return DimBlendBlocks.MODID;
    }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.addStoryBoard(DumpFunnels.DUMP_FUNNEL_ID, "logistics/dump_funnel", DumpFunnelScene::extraction);
        helper.addStoryBoard(FILTER, "logistics/recipe_filter_capture", RecipeFilterScenes::capture);
        helper.addStoryBoard(FILTER, "logistics/recipe_filter_stock_ticker", RecipeFilterScenes::stockTicker);
        helper.addStoryBoard(SHAFT, "kinetics/creative_shaft_convert", TrainKineticScenes::convert);
        helper.addStoryBoard(COGWHEEL, "kinetics/creative_shaft_convert", TrainKineticScenes::convert);
        helper.addStoryBoard(SOLAR_PANEL, "power/solar_panel", SolarPanelScenes::basics);
        helper.addStoryBoard(ISOTOPE_GENERATOR, "power/isotope_generator", IsotopeGeneratorScenes::basics);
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
        if (ModList.get().isLoaded("copycats")) {
            helper.addStoryBoard(SLAB, "copycat/copycat_edit", CreativeCopycatScenes::edit);
            helper.addStoryBoard(PANEL, "copycat/copycat_edit", CreativeCopycatScenes::edit);
            helper.addStoryBoard(BEAM, "copycat/copycat_edit", CreativeCopycatScenes::edit);
            helper.addStoryBoard(CLEAN_SLAB, "copycat/copycat_edit", CreativeCopycatScenes::edit);
            helper.addStoryBoard(CLEAN_PANEL, "copycat/copycat_edit", CreativeCopycatScenes::edit);
            helper.addStoryBoard(SLAB, "copycat/copycat_hide", CreativeCopycatScenes::hide);
            helper.addStoryBoard(PANEL, "copycat/copycat_hide", CreativeCopycatScenes::hide);
            helper.addStoryBoard(CLEAN_SLAB, "copycat/copycat_hide", CreativeCopycatScenes::hide);
            helper.addStoryBoard(CLEAN_PANEL, "copycat/copycat_hide", CreativeCopycatScenes::hide);
        }
        if (ModList.get().isLoaded("copycats") && ModList.get().isLoaded("dimblend_carwash")) {
            helper.addStoryBoard(SLAB, "copycat/copycat_wash", CreativeCopycatScenes::wash);
            helper.addStoryBoard(PANEL, "copycat/copycat_wash", CreativeCopycatScenes::wash);
        }
    }

    @Override
    public void registerTags(PonderTagRegistrationHelper<ResourceLocation> helper) {
        helper.addTagToComponent(DumpFunnels.DUMP_FUNNEL_ID, AllCreatePonderTags.LOGISTICS);
        helper.addToComponent(FILTER).add(AllCreatePonderTags.LOGISTICS).add(AllCreatePonderTags.HIGH_LOGISTICS);
        helper.addToComponent(SHAFT, COGWHEEL).add(AllCreatePonderTags.KINETIC_RELAYS).add(AllCreatePonderTags.TRAIN_RELATED);
        if (ModList.get().isLoaded("deployer")) {
            helper.addTagToComponent(GAUGE, AllCreatePonderTags.HIGH_LOGISTICS);
        }
        if (ModList.get().isLoaded("enderstorage") && ModList.get().isLoaded("sable")) {
            helper.addToComponent(CHEST).add(AllCreatePonderTags.TRAIN_RELATED).add(AllCreatePonderTags.LOGISTICS);
        }
        if (ModList.get().isLoaded("sable")) {
            helper.addToComponent(TUBE).add(AllCreatePonderTags.TRAIN_RELATED).add(AllCreatePonderTags.FLUIDS);
        }
        if (ModList.get().isLoaded("copycats")) {
            helper.addToComponent(SLAB, PANEL, BEAM, CLEAN_SLAB, CLEAN_PANEL)
                    .add(AllCreatePonderTags.TRAIN_RELATED).add(AllCreatePonderTags.DECORATION);
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(DimBlendBlocks.MODID, path);
    }
}
