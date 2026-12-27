package dimblend.blocks.compat.create.ponder;

import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlock.PanelSlot;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelPosition;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import dimblend.blocks.compat.deployer.DumpGauges;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.liukrast.deployer.lib.helper.PonderSceneHelpers.Gauge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class DumpGaugeScene {
    public static void dispatch(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("dump_gauge", "Dump Gauge Network Overflow Dispatch");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.92f);
        scene.showBasePlate();
        BlockPos link = new BlockPos(1, 2, 3);
        BlockPos gauge = new BlockPos(3, 2, 3);
        FactoryPanelPosition panel = new FactoryPanelPosition(gauge, PanelSlot.TOP_LEFT);
        Vec3 face = Vec3.atLowerCornerOf(gauge).add(.75, .75, .9);
        AABB slot = AABB.ofSize(face, .52, .52, .2);
        ItemStack item = new ItemStack(DumpGauges.DUMP_GAUGE_ITEM.get());
        scene.world().showSection(util.select().fromTo(1, 1, 1, 1, 1, 4), Direction.DOWN);
        scene.world().showSection(util.select().fromTo(3, 1, 4, 5, 3, 4), Direction.DOWN);
        scene.world().showSection(util.select().position(link), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Tune a Dump Gauge on a Stock Link, then place up to 4 on a wall or surface.")
                .pointAt(Vec3.atCenterOf(link));
        scene.overlay().showControls(Vec3.atCenterOf(link), Pointing.DOWN, 30).rightClick().withItem(item);
        scene.idle(28);
        scene.effects().indicateSuccess(link);
        scene.idle(10);
        scene.overlay().showControls(face, Pointing.DOWN, 25).rightClick().withItem(item);
        scene.idle(20);
        Gauge.setPanelItem(scene, panel, ItemStack.EMPTY);
        Gauge.setGaugeCount(scene, panel, 0);
        Gauge.withGaugeDo(scene, panel, p -> p.recipeAddress = "");
        scene.world().showSection(util.select().position(gauge), Direction.SOUTH);
        scene.idle(38);

        scene.overlay().showText(110).attachKeyFrame()
                .text("Set an item (no filters), click empty-handed for address, hold for limit (0=empty).")
                .pointAt(face);
        ItemStack sample = new ItemStack(Items.IRON_INGOT);
        scene.overlay().showControls(face, Pointing.DOWN, 24).rightClick().withItem(sample);
        scene.idle(24);
        Gauge.setPanelItem(scene, panel, sample);
        scene.idle(8);
        scene.overlay().showControls(face, Pointing.DOWN, 20).rightClick();
        scene.idle(22);
        Gauge.withGaugeDo(scene, panel, p -> p.recipeAddress = "Dock");
        scene.idle(10);
        scene.overlay().showControls(face, Pointing.DOWN, 40).rightClick();
        scene.idle(38);
        setLimit(scene, panel, 13); // Raw 13 keeps 12 items.
        scene.idle(15);

        scene.overlay().showText(125).attachKeyFrame()
                .text("Every 4s it checks the network and sends excess stock to the address (up to 1 package).")
                .pointAt(Vec3.atCenterOf(link.below()));
        // Two checks exactly 80 ticks apart. No network requests or real inventories.
        for (int i = 0; i < 2; i++) {
            Gauge.flash(scene, panel);
            scene.overlay().showLine(PonderPalette.GREEN, face, Vec3.atCenterOf(link), 20);
            scene.idle(10);
            var box = scene.world().showIndependentSection(util.select().position(1, 2, 2), Direction.NORTH);
            scene.idle(12);
            scene.world().moveSection(box, new Vec3(0, 0, -1), 12);
            scene.idle(14);
            scene.world().hideIndependentSection(box, Direction.DOWN);
            scene.effects().indicateSuccess(new BlockPos(1, 1, 1));
            scene.idle(i == 0 ? 44 : 20);
        }

        Vec3 plus = face.add(.245, 0, -.03);
        scene.overlay().showText(100).attachKeyFrame()
                .text("Left '+' inputs: redstone pauses, numbers override the limit, strings override address.")
                .pointAt(plus);
        scene.overlay().showLine(PonderPalette.WHITE, plus.add(-.08, 0, 0), plus.add(.08, 0, 0), 95);
        scene.overlay().showLine(PonderPalette.WHITE, plus.add(0, -.08, 0), plus.add(0, .08, 0), 95);
        PonderPalette[] colors = { PonderPalette.RED, PonderPalette.OUTPUT, PonderPalette.BLUE };
        for (int i = 0; i < colors.length; i++) {
            BlockPos source = new BlockPos(5, 3 - i, 3);
            scene.world().showSection(util.select().position(source), Direction.SOUTH);
            scene.idle(10);
            scene.overlay().showOutline(colors[i], source, util.select().position(source), 20);
            scene.overlay().showLine(colors[i], Vec3.atCenterOf(source), plus, 80 - 30 * i);
            scene.idle(20);
        }
        scene.idle(16);

        scene.overlay().showText(105).attachKeyFrame()
                .text("Indicator light: off when disabled, red when redstone-paused, green when active.")
                .pointAt(face);
        setLimit(scene, panel, 0);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.BLACK, gauge, slot, 30);
        scene.idle(35);
        setLimit(scene, panel, 13);
        Gauge.setPanelPowered(scene, panel, true);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.RED, gauge, slot, 30);
        scene.idle(35);
        Gauge.setPanelPowered(scene, panel, false);
        Gauge.flash(scene, panel);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.GREEN, gauge, slot, 35);
        scene.idle(45);
        scene.markAsFinished();
    }

    private static void setLimit(CreateSceneBuilder scene, FactoryPanelPosition panel, int count) {
        Gauge.setGaugeCount(scene, panel, count);
        // The passive/active housing is baked into the section, while the lamp is a live BER.
        scene.world().modifyBlock(panel.pos(), state -> state, false);
    }
}
