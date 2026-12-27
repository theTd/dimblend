package dimblend.blocks.compat.create.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import dimblend.blocks.compat.create.funnel.DumpFunnelBlockEntity;
import dimblend.blocks.compat.create.funnel.DumpFunnelLayout;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

public final class DumpFunnelScene {
    public static void extraction(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("dump_funnel", "Dump Funnel Overflow Extraction");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.9f);
        scene.showBasePlate();
        BlockPos funnel = new BlockPos(4, 3, 3);
        BlockPos depot = funnel.below(2);
        BlockPos beltFunnel = new BlockPos(1, 2, 1);
        Vec3 slot = Vec3.atLowerCornerOf(funnel)
                .add(DumpFunnelLayout.slotOffset(Direction.NORTH, Direction.NORTH, null));
        ItemStack iron = new ItemStack(Items.IRON_INGOT);

        scene.world().showSection(util.select().fromTo(4, 1, 4, 5, 3, 4), Direction.DOWN);
        scene.world().showSection(util.select().position(depot), Direction.DOWN);
        scene.idle(15);
        scene.world().showSection(util.select().position(funnel), Direction.SOUTH);
        scene.overlay().showText(80).attachKeyFrame()
                .text("Attach a Dump Funnel to a container. It only extracts items and never inserts them.")
                .pointAt(slot);
        scene.idle(85);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Right-click with an item or filter to enable; hold to set the keep limit (1-64 stacks).")
                .pointAt(slot);
        scene.overlay().showFilterSlotInput(slot, Direction.NORTH, 75);
        scene.overlay().showControls(slot, Pointing.DOWN, 25).rightClick().withItem(iron);
        scene.idle(25);
        scene.world().setFilterData(util.select().position(funnel), DumpFunnelBlockEntity.class, iron);
        scene.idle(10);
        scene.overlay().showControls(slot, Pointing.DOWN, 45).rightClick();
        scene.world().modifyBlockEntityNBT(util.select().position(funnel), DumpFunnelBlockEntity.class,
                tag -> tag.putInt("FilterAmount", 1));
        scene.idle(60);

        Vec3 stock = funnel.south().getCenter().add(0, .5, 0);
        scene.overlay().showText(100).attachKeyFrame()
                .text("When matching stock exceeds the limit, it extracts one item at a time back to the cap.")
                .pointAt(Vec3.atCenterOf(depot));
        scene.overlay().showControls(stock, Pointing.DOWN, 22).withItem(iron.copyWithCount(64));
        scene.idle(25);
        scene.overlay().showControls(stock, Pointing.DOWN, 18).rightClick().withItem(iron.copyWithCount(3));
        scene.idle(20);
        for (int i = 0; i < 3; i++) {
            scene.world().flapFunnel(funnel, true);
            var drop = scene.world().createItemEntity(Vec3.atBottomCenterOf(funnel), Vec3.ZERO, iron.copy());
            scene.idle(8);
            scene.world().modifyEntity(drop, Entity::discard);
            scene.world().createItemOnBeltLike(depot, Direction.UP, iron.copy());
            scene.idle(8);
        }
        scene.overlay().showControls(stock, Pointing.DOWN, 25).withItem(iron.copyWithCount(64));
        scene.idle(28);

        var belt = util.select().fromTo(0, 1, 1, 5, 1, 1).add(util.select().position(0, 1, 2));
        scene.world().showSection(belt, Direction.DOWN);
        scene.world().showSection(util.select().fromTo(1, 1, 2, 1, 2, 2), Direction.DOWN);
        scene.world().setKineticSpeed(belt, -40);
        scene.idle(12);
        scene.world().showSection(util.select().position(beltFunnel), Direction.DOWN);
        scene.world().setFilterData(util.select().position(beltFunnel), DumpFunnelBlockEntity.class, iron);
        scene.overlay().showText(110).attachKeyFrame()
                .text("Over a belt it becomes a belt funnel. Standard form can be paused with redstone.")
                .pointAt(Vec3.atCenterOf(beltFunnel));
        scene.idle(15);
        scene.world().createItemOnBelt(beltFunnel.below(), Direction.UP, iron.copy());
        scene.idle(28);
        BlockPos lever = funnel.east();
        scene.world().showSection(util.select().position(lever), Direction.SOUTH);
        scene.overlay().showControls(Vec3.atCenterOf(lever), Pointing.DOWN, 22).rightClick();
        scene.idle(20);
        scene.world().toggleRedstonePower(util.select().fromTo(funnel, lever));
        scene.effects().indicateRedstone(lever);
        scene.overlay().showOutline(PonderPalette.RED, funnel, util.select().position(funnel), 45);
        scene.world().createItemOnBelt(beltFunnel.below(), Direction.UP, iron.copy());
        scene.idle(55);
        scene.markAsFinished();
    }
}
