package dimblend.blocks.compat.create.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import codechicken.enderstorage.api.Frequency;
import codechicken.lib.colour.EnumColour;
import dimblend.blocks.compat.enderstorage.TrainChestStatus;
import dimblend.blocks.compat.enderstorage.TrainEnderChestBlockEntity;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class TrainChestScenes {
    private static final BlockPos A = new BlockPos(9, 4, 5);
    private static final BlockPos C = new BlockPos(1, 4, 5);
    private static final BlockPos PLATFORM = new BlockPos(5, 2, 2);
    private static final Frequency CHANNEL = new Frequency(EnumColour.RED, EnumColour.WHITE, EnumColour.BLUE);

    public static void basics(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("train_ender_chest_basics", "Train Ender Logistics Chest Sharing");
        track(scene, util);
        chest(scene, A, new Frequency(), TrainChestStatus.NORMAL);
        scene.world().showSection(util.select().fromTo(8, 2, 4, 10, 3, 6), Direction.DOWN);
        scene.idle(12);
        scene.world().showSection(util.select().position(A), Direction.DOWN);
        scene.overlay().showText(85).attachKeyFrame()
                .text("Place Train Ender Logistics Chests only on trains; they use separate train channels.")
                .pointAt(A.getCenter());
        scene.idle(90);

        scene.overlay().showText(95).attachKeyFrame()
                .text("Dye the 3 top wool buttons to set a channel. Matching color sequences share storage.")
                .pointAt(A.getCenter().add(0, .5, 0));
        Item[] dyes = { Items.RED_DYE, Items.WHITE_DYE, Items.BLUE_DYE };
        for (int i = 0; i < dyes.length; i++) {
            Vec3 button = A.getCenter().add((1 - i) * .1875, .4375, 0);
            scene.overlay().showControls(button, Pointing.DOWN, 22).rightClick().withItem(new ItemStack(dyes[i]));
            scene.idle(15);
            Frequency next = i == 2 ? CHANNEL : new Frequency(EnumColour.RED, EnumColour.WHITE, EnumColour.WHITE);
            chest(scene, A, next, TrainChestStatus.NORMAL);
            scene.idle(15);
        }
        scene.idle(12);

        chest(scene, C, CHANNEL, TrainChestStatus.NORMAL);
        scene.world().showSection(util.select().fromTo(3, 2, 4, 7, 3, 6), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().fromTo(0, 2, 4, 2, 3, 6), Direction.DOWN);
        scene.world().showSection(util.select().position(C), Direction.DOWN);
        scene.idle(12);
        scene.overlay().showText(95).attachKeyFrame()
                .text("Works on one force-loaded carriage or across ones linked by Automatic Couplers.")
                .pointAt(new Vec3(5.5, 4, 5.5));
        for (int x = 8; x >= 0; x -= 4) {
            scene.overlay().showOutline(PonderPalette.GREEN, x, util.select().fromTo(x, 2, 4, x + 2, 3, 6), 50);
            scene.idle(15);
        }
        scene.overlay().showLine(PonderPalette.GREEN, A.getCenter(), C.getCenter(), 45);
        scene.idle(58);

        scene.world().showSection(util.select().position(A.east()).add(util.select().position(C.east())), Direction.DOWN);
        scene.overlay().showText(95).attachKeyFrame()
                .text("While on one train, funnels, chutes, packagers, and players can freely insert and take.")
                .pointAt(C.getCenter());
        scene.idle(15);
        lid(scene, A, true);
        transfer(scene, A.east(), -1);
        lid(scene, A, false);
        scene.overlay().showLine(PonderPalette.GREEN, A.getCenter(), C.getCenter(), 28);
        scene.idle(25);
        lid(scene, C, true);
        transfer(scene, C.east(), 1);
        lid(scene, C, false);
        scene.idle(35);
        scene.markAsFinished();
    }

    public static void locks(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("train_ender_chest_locks", "Split-Channel Lock and Invalid Positions");
        track(scene, util);
        pair(scene, TrainChestStatus.NORMAL);
        chest(scene, PLATFORM, CHANNEL, TrainChestStatus.UNAVAILABLE_POSITION);
        scene.world().showSection(util.select().fromTo(4, 2, 4, 10, 4, 6), Direction.DOWN);
        var coupler = util.select().position(3, 3, 5);
        scene.world().showSection(coupler, Direction.DOWN);
        var car = scene.world().showIndependentSection(util.select().fromTo(0, 2, 4, 2, 4, 6), Direction.DOWN);
        scene.world().showSection(util.select().fromTo(4, 1, 2, 6, 2, 2), Direction.DOWN);
        scene.idle(35);

        Vec3 shift = new Vec3(-1.5, 0, 0);
        BlockPos leftBogey = new BlockPos(1, 2, 5);
        scene.overlay().showText(90).attachKeyFrame()
                .text("If uncoupling splits a channel across two trains, the latch turns red automatically.")
                .pointAt(new Vec3(3.5, 3.5, 5.5));
        scene.world().hideSection(coupler, Direction.DOWN);
        scene.world().moveSection(car, shift, 20);
        scene.world().animateBogey(leftBogey, (float) -shift.x, 20);
        pair(scene, TrainChestStatus.CHANNEL_SPLIT);
        scene.idle(20);
        highlight(scene, A, Vec3.ZERO, PonderPalette.RED);
        highlight(scene, C, shift, PonderPalette.RED);
        scene.idle(75);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Under \"Channel spans trains\", players can only take out; all external logistics stop.")
                .pointAt(A.getCenter());
        scene.overlay().showControls(A.getCenter(), Pointing.DOWN, 23).rightClick();
        scene.idle(20);
        lid(scene, A, true);
        scene.idle(12);
        var taken = scene.world().createItemEntity(A.getCenter().add(0, .5, 0), new Vec3(0, .18, -.09),
                new ItemStack(Items.IRON_INGOT));
        scene.idle(14);
        scene.world().modifyEntity(taken, Entity::discard);
        lid(scene, A, false);
        scene.overlay().showOutline(PonderPalette.RED, "blocked", util.select().position(A.east()), 45);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.RED, "out", new AABB(C.east()).move(shift), 45);
        scene.idle(50);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Recouple the carriages, or recolor/remove the split chest, to restore full access.")
                .pointAt(A.getCenter());
        scene.world().moveSection(car, shift.reverse(), 20);
        scene.world().animateBogey(leftBogey, (float) shift.x, 20);
        scene.idle(20);
        scene.world().showSection(coupler, Direction.UP);
        pair(scene, TrainChestStatus.NORMAL);
        highlight(scene, A, Vec3.ZERO, PonderPalette.GREEN);
        highlight(scene, C, Vec3.ZERO, PonderPalette.GREEN);
        scene.idle(75);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Off a force-loaded train, \"Position unavailable\" locks it, ignoring channels and items.")
                .pointAt(PLATFORM.getCenter());
        highlight(scene, PLATFORM, Vec3.ZERO, PonderPalette.RED);
        scene.idle(95);
        scene.markAsFinished();
    }

    private static void track(CreateSceneBuilder scene, SceneBuildingUtil util) {
        scene.configureBasePlate(0, 0, 11);
        scene.scaleSceneView(.65f);
        scene.setSceneOffsetY(-1);
        scene.showBasePlate();
        scene.rotateCameraY(18);
        scene.world().showSection(util.select().fromTo(0, 1, 5, 10, 1, 5), Direction.DOWN);
        scene.idle(12);
    }

    private static void pair(CreateSceneBuilder scene, TrainChestStatus status) {
        chest(scene, A, CHANNEL, status);
        chest(scene, C, CHANNEL, status);
    }

    private static void chest(CreateSceneBuilder scene, BlockPos pos, Frequency frequency, TrainChestStatus status) {
        scene.world().modifyBlockEntity(pos, TrainEnderChestBlockEntity.class, be -> {
            be.rotation = 2; // North, towards the viewer.
            be.setFreq(frequency);
            // Disk NBT omits the transient status. Preserve the complete frequency in the client update tag.
            var registries = be.getLevel().registryAccess();
            var tag = be.getUpdateTag(registries);
            tag.putByte("TrainChestStatus", (byte) status.id());
            be.handleUpdateTag(tag, registries);
        });
    }

    private static void lid(CreateSceneBuilder scene, BlockPos pos, boolean open) {
        scene.world().modifyBlockEntity(pos, TrainEnderChestBlockEntity.class, be -> be.triggerEvent(1, open ? 1 : 0));
    }

    private static void transfer(CreateSceneBuilder scene, BlockPos funnel, int direction) {
        scene.world().flapFunnel(funnel, direction > 0);
        Vec3 start = funnel.getCenter().add(-.55 * direction, .35, 0);
        var item = scene.world().createItemEntity(start, new Vec3(.1 * direction, .2, 0),
                new ItemStack(Items.IRON_INGOT));
        scene.idle(12);
        scene.world().modifyEntity(item, Entity::discard);
    }

    private static void highlight(CreateSceneBuilder scene, BlockPos pos, Vec3 shift, PonderPalette color) {
        scene.overlay().chaseBoundingBoxOutline(color, pos, new AABB(pos).move(shift), 65);
    }
}
