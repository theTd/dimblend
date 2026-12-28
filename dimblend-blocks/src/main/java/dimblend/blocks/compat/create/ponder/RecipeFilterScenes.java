package dimblend.blocks.compat.create.ponder;

import java.util.List;

import com.simibubi.create.content.logistics.funnel.FunnelBlockEntity;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import dimblend.blocks.compat.create.filter.RecipeFilterData;
import dimblend.blocks.compat.create.filter.RecipeFilterItems;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class RecipeFilterScenes {
    /** A few smithing ingredients stand in for the whole captured list. */
    private static final List<Item> SAMPLES = List.of(
            Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE, Items.DIAMOND_CHESTPLATE, Items.NETHERITE_INGOT);

    public static void capture(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("recipe_filter_capture", "Recipe Filter: Capturing Station Ingredients");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.9f);
        scene.showBasePlate();
        BlockPos smithing = new BlockPos(1, 1, 3);
        BlockPos furnace = new BlockPos(3, 1, 3);
        BlockPos crafting = new BlockPos(5, 1, 3);
        BlockPos millstone = new BlockPos(3, 1, 5);
        scene.world().showSection(util.select().fromTo(smithing, crafting), Direction.DOWN);
        scene.idle(15);

        scene.overlay().showText(85).attachKeyFrame()
                .text("Right-click a manual station with a blank Recipe Filter to capture it")
                .pointAt(util.vector().topOf(smithing));
        use(scene, util.vector().topOf(smithing), blank(), 35);
        scene.idle(25);
        scene.effects().indicateSuccess(smithing);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.GREEN, smithing, new AABB(smithing), 45);
        scene.idle(70);

        scene.overlay().showText(85).attachKeyFrame()
                .text("Once locked, right-click air or a station to preview its ingredients")
                .pointAt(util.vector().topOf(furnace));
        use(scene, util.vector().of(2.5, 3, 2), bound(), 30);
        scene.idle(36);
        use(scene, util.vector().topOf(furnace), bound(), 30);
        scene.idle(10);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.BLUE, furnace, new AABB(furnace), 35);
        scene.idle(49);

        scene.world().showSection(util.select().position(millstone), Direction.DOWN);
        scene.idle(12);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Automated Create machines and overly large stations cannot be captured")
                .colored(PonderPalette.RED).pointAt(util.vector().topOf(crafting));
        use(scene, util.vector().topOf(crafting), blank(), 28);
        scene.idle(12);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.RED, crafting, new AABB(crafting), 70);
        scene.idle(23);
        use(scene, util.vector().topOf(millstone), blank(), 28);
        scene.idle(12);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.RED, millstone, new AABB(millstone), 35);
        scene.idle(52);

        scene.overlay().showText(85).attachKeyFrame()
                .text("Place a bound Recipe Filter alone in a crafting grid to clear it")
                .pointAt(util.vector().topOf(crafting));
        scene.overlay().showControls(util.vector().topOf(crafting), Pointing.DOWN, 30).withItem(bound());
        scene.idle(38);
        scene.effects().indicateSuccess(crafting);
        scene.overlay().showControls(util.vector().topOf(crafting), Pointing.DOWN, 35).withItem(blank());
        scene.idle(55);
        scene.markAsFinished();
    }

    public static void stockTicker(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("recipe_filter_stock_ticker", "Recipe Filter: Using with a Stock Ticker");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.9f);
        scene.showBasePlate();
        BlockPos ticker = new BlockPos(2, 1, 2);
        BlockPos link = new BlockPos(5, 2, 4);
        BlockPos funnel = new BlockPos(3, 1, 5);
        var vault = util.select().fromTo(4, 1, 5, 5, 2, 5);
        scene.world().showSection(vault, Direction.DOWN);
        scene.idle(8);
        scene.world().showSection(util.select().fromTo(5, 1, 4, 5, 2, 4), Direction.SOUTH);
        scene.idle(8);
        scene.world().showSection(util.select().fromTo(2, 1, 2, 3, 1, 2), Direction.DOWN);
        scene.idle(15);

        Vec3 tickerTop = util.vector().topOf(ticker);
        scene.overlay().showText(80).attachKeyFrame()
                .text("Right-click a Stock Ticker to open its category settings")
                .pointAt(tickerTop);
        scene.overlay().showControls(tickerTop, Pointing.DOWN, 35).rightClick();
        scene.idle(20);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.BLUE, ticker, new AABB(ticker), 55);
        scene.idle(70);

        scene.overlay().showText(80).attachKeyFrame()
                .text("Place a captured Recipe Filter into a category slot")
                .pointAt(tickerTop);
        scene.overlay().showControls(tickerTop, Pointing.DOWN, 40).withItem(bound());
        scene.idle(35);
        scene.effects().indicateSuccess(ticker);
        scene.idle(55);

        scene.overlay().showText(105).attachKeyFrame()
                .text("The category automatically displays only that station's ingredients")
                .pointAt(tickerTop);
        scene.overlay().showOutline(PonderPalette.GREEN, "stock", vault, 95);
        scene.overlay().showLine(PonderPalette.GREEN, util.vector().centerOf(link), util.vector().centerOf(ticker), 95);
        for (Item sample : SAMPLES) {
            scene.overlay().showControls(tickerTop, Pointing.DOWN, 26).withItem(new ItemStack(sample));
            scene.idle(32);
        }
        scene.idle(19);

        scene.world().showSection(util.select().position(funnel), Direction.EAST);
        scene.idle(15);
        Vec3 slot = util.vector().of(3.45, 1.76, 5.5);
        scene.overlay().showText(90).attachKeyFrame()
                .text("It also works in other Create filter slots to match those ingredients")
                .pointAt(slot);
        scene.overlay().showFilterSlotInput(slot, Direction.WEST, 85);
        use(scene, slot, bound(), 35);
        scene.idle(20);
        scene.world().setFilterData(util.select().position(funnel), FunnelBlockEntity.class, bound());
        scene.idle(75);
        scene.markAsFinished();
    }

    private static void use(CreateSceneBuilder scene, Vec3 at, ItemStack item, int ticks) {
        scene.overlay().showControls(at, Pointing.DOWN, ticks).rightClick().withItem(item);
    }

    private static ItemStack blank() {
        return new ItemStack(RecipeFilterItems.RECIPE_FILTER.get());
    }

    private static ItemStack bound() {
        ItemStack stack = blank();
        stack.set(RecipeFilterItems.dataComponent(), new RecipeFilterData(
                BuiltInRegistries.BLOCK.getKey(Blocks.SMITHING_TABLE), "",
                SAMPLES.stream().map(Ingredient::of).toList()));
        return stack;
    }
}
