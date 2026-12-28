package dimblend.experience.client.ponder;

import com.simibubi.create.AllItems;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 列车探照灯（Design n' Decor 车灯）与观察者烈焰人。思索世界里没有 Sable 载具，也不跑实机的光束与
 * 熔岩描边渲染，所以光束用线段、标定用 {@link LavaMarkInstruction} 表示。
 */
final class SearchlightScenes {
    private static final BlockPos LAMP = new BlockPos(5, 3, 5);
    private static final BlockPos LEVER = new BlockPos(6, 4, 5);
    private static final BlockPos BURNER = new BlockPos(8, 4, 5);
    private static final Vec3 LENS = new Vec3(5.4, 3.5, 5.5);
    private static final AABB LAVA = new AABB(0, 1, 4, 2, 1.9, 7).inflate(0.03);
    private static final Vec3 LAVA_TOP = new Vec3(1, 1.9, 5.5);

    static void searchlight(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("searchlight", "Train Searchlight: Beam & Lava Marking");
        front(scene, util);
        scene.world().showSection(util.select().fromTo(5, 2, 4, 9, 4, 6), Direction.DOWN);
        scene.idle(20);

        Vec3 face = util.vector().blockSurface(LAMP, Direction.WEST);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Right-click a Train Searchlight with an Amethyst Shard to enable it")
                .pointAt(face);
        scene.idle(20);
        scene.overlay().showControls(util.vector().topOf(LAMP), Pointing.DOWN, 30).rightClick()
                .withItem(new ItemStack(Items.AMETHYST_SHARD));
        scene.idle(7);
        enable(scene);
        scene.effects().indicateRedstone(LAMP);
        scene.idle(73);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Power the Train Searchlight from the back with redstone to turn on")
                .pointAt(util.vector().topOf(LEVER.below()));
        scene.overlay().showOutline(PonderPalette.INPUT, "back", util.select().position(LAMP.east()), 80);
        scene.idle(30);
        switchLamp(scene, util);
        scene.idle(5);
        beam(scene, LAVA.minX, 65);
        scene.idle(65);

        scene.overlay().showText(150).attachKeyFrame()
                .text("Illuminated lava glows orange; solid blocks obstruct the beam")
                .pointAt(LAVA_TOP);
        beam(scene, LAVA.minX, 65);
        scene.addInstruction(new LavaMarkInstruction(LAVA, 65));
        scene.idle(55);
        // 落下一堵墙：光束止于墙面，熔岩轮廓熄灭
        var wallBlocks = util.select().fromTo(4, 1, 4, 4, 3, 6);
        var wall = scene.world().showIndependentSection(wallBlocks, Direction.DOWN);
        scene.idle(10);
        scene.overlay().showOutline(PonderPalette.RED, "wall", wallBlocks, 45);
        scene.overlay().showLine(PonderPalette.OUTPUT, LENS, new Vec3(5, 3.4, 5.5), 45);
        scene.idle(50);
        scene.world().hideIndependentSection(wall, Direction.UP);
        scene.idle(15);
        beam(scene, LAVA.minX, 30);
        scene.addInstruction(new LavaMarkInstruction(LAVA, 30));
        scene.idle(35);

        scene.overlay().showText(110).attachKeyFrame()
                .text("Wrench-click the front to rotate 45°, or the side to switch style")
                .pointAt(face);
        scene.overlay().showControls(face, Pointing.RIGHT, 35).rightClick().withItem(AllItems.WRENCH.asStack());
        scene.idle(10);
        scene.world().modifyBlock(LAMP, state -> PonderStates.with(state, "rotated", "true"), true);
        scene.idle(45);
        scene.overlay().showControls(util.vector().blockSurface(LAMP, Direction.NORTH), Pointing.LEFT, 35)
                .rightClick().withItem(AllItems.WRENCH.asStack());
        scene.idle(10);
        scene.world().modifyBlock(LAMP, state -> PonderStates.with(state, "additive", "grate"), true);
        scene.idle(55);
        scene.markAsFinished();
    }

    static void observerBlaze(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("observer_blaze", "Observer Blaze: Lava Hazard Alerts");
        front(scene, util);
        enable(scene);
        scene.world().showSection(util.select().fromTo(5, 2, 4, 10, 4, 6), Direction.DOWN);
        scene.idle(20);

        Vec3 burnerTop = util.vector().topOf(BURNER);
        var spyglass = new ItemStack(Items.SPYGLASS);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Right-click a train's Blaze Burner with a Spyglass to make Observer Blaze")
                .pointAt(burnerTop);
        scene.idle(20);
        scene.overlay().showControls(burnerTop, Pointing.DOWN, 30).rightClick().withItem(spyglass);
        scene.idle(7);
        var observer = PonderStates.block("dimblend_experience:observer_blaze");
        scene.world().modifyBlock(BURNER, state -> observer, true);
        scene.effects().indicateSuccess(BURNER);
        scene.idle(73);

        // 观察者、四周的红石灯与红石线一起通断：POWERED / LIT / POWER 都由 toggleRedstonePower 处理
        var outputs = util.select().fromTo(8, 4, 4, 10, 4, 6);
        scene.overlay().showText(110).attachKeyFrame()
                .text("When a Train Searchlight marks lava, Observer Blaze outputs full redstone")
                .pointAt(burnerTop);
        switchLamp(scene, util);
        beam(scene, LAVA.minX, 215);
        scene.idle(20);
        scene.addInstruction(new LavaMarkInstruction(LAVA, 195));
        scene.idle(20);
        scene.world().toggleRedstonePower(outputs);
        scene.effects().indicateRedstone(BURNER);
        scene.overlay().showOutline(PonderPalette.RED, "observer", util.select().position(BURNER), 65);
        scene.idle(80);

        BlockPos alarm = new BlockPos(10, 4, 5);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Wire its redstone output to brakes or alarms for automatic warnings")
                .pointAt(util.vector().topOf(alarm));
        scene.overlay().showLine(PonderPalette.RED, BURNER.getCenter().add(0.5, -0.4, 0),
                alarm.getCenter().add(-0.5, -0.4, 0), 80);
        scene.overlay().showOutline(PonderPalette.OUTPUT, "alarms", util.select().position(alarm)
                .add(util.select().position(BURNER.south())), 80);
        scene.effects().indicateRedstone(alarm);
        scene.effects().indicateRedstone(BURNER.north());
        scene.idle(100);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Sneak right-click bare-handed to restore the Blaze Burner and Spyglass")
                .pointAt(burnerTop);
        scene.idle(20);
        scene.overlay().showControls(burnerTop, Pointing.DOWN, 25).rightClick().whileSneaking();
        scene.idle(7);
        scene.world().toggleRedstonePower(outputs);
        var burner = PonderStates.with(PonderStates.with(PonderStates.block("create:blaze_burner"),
                "blaze", "smouldering"), "facing", "west");
        scene.world().modifyBlock(BURNER, state -> burner, true);
        scene.idle(25);
        scene.overlay().showControls(burnerTop, Pointing.DOWN, 35).withItem(spyglass);
        scene.idle(50);
        scene.markAsFinished();
    }

    /** 底板、熔岩池与轨道；镜头默认从西北方看，正好对着朝西的车头。 */
    private static void front(CreateSceneBuilder scene, SceneBuildingUtil util) {
        scene.configureBasePlate(0, 0, 11);
        scene.scaleSceneView(.7f);
        scene.setSceneOffsetY(-1);
        scene.showBasePlate();
        scene.idle(5);
        scene.world().showSection(util.select().fromTo(0, 1, 3, 2, 1, 7), Direction.DOWN);
        scene.world().showSection(util.select().fromTo(5, 1, 5, 10, 1, 5), Direction.DOWN);
        scene.idle(10);
    }

    private static void enable(CreateSceneBuilder scene) {
        scene.world().modifyBlock(LAMP, state -> PonderStates.with(state, "dimblend_spotlight", "true"), false);
    }

    /** 车灯的 LIT 与 POWERED 初始同为 false，一次翻转正好对应实机"通电即点亮"。 */
    private static void switchLamp(CreateSceneBuilder scene, SceneBuildingUtil util) {
        scene.world().toggleRedstonePower(util.select().position(LEVER).add(util.select().position(LAMP)));
        scene.effects().indicateRedstone(LEVER);
    }

    /** 从灯口散向熔岩面远端的三条光线。 */
    private static void beam(CreateSceneBuilder scene, double farX, int ticks) {
        for (double z : new double[] {4.2, 5.5, 6.8}) {
            scene.overlay().showLine(PonderPalette.OUTPUT, LENS, new Vec3(farX + 0.3, 1.95, z), ticks);
        }
    }

    private SearchlightScenes() {
    }
}
