package dimblend.blocks.compat.create.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 光伏发电板 Ponder 场景（批次 1229 B2/N15：仅保留基本操作说明，去掉全部数值，修复底板与文字重叠）。
 */
public final class SolarPanelScenes {
    public static void basics(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("solar_panel", "Solar Panel");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.9f);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos center = new BlockPos(3, 2, 3);
        BlockPos west = center.west();
        BlockPos east = center.east();
        BlockPos cover = center.above();

        // 1) 朝上放置于露天位置
        scene.world().showSection(util.select().position(1, 1, 3), Direction.DOWN);
        scene.world().showSection(util.select().position(5, 1, 3), Direction.DOWN);
        scene.world().showSection(util.select().position(center), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(85).attachKeyFrame()
                .text("Place Solar Panels face-up under open sky to generate power.")
                .pointAt(center.getCenter());
        scene.overlay().showOutline(PonderPalette.GREEN, "single", util.select().position(center), 70);
        scene.idle(95);

        // 2) 严格露天：正上方任意方块（包括玻璃）都会遮挡
        scene.overlay().showText(95).attachKeyFrame()
                .text("Any block directly above — even glass — blocks sunlight and stops generation.")
                .colored(PonderPalette.RED).pointAt(cover.getCenter());
        scene.overlay().showControls(cover.getCenter(), Pointing.DOWN, 25).rightClick()
                .withItem(new ItemStack(Blocks.GLASS));
        scene.idle(25);
        scene.world().setBlock(cover, Blocks.GLASS.defaultBlockState(), true);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.RED, center, new AABB(center), 55);
        scene.idle(65);
        scene.world().setBlock(cover, Blocks.AIR.defaultBlockState(), true);
        scene.idle(15);

        // 3) 水平相邻自动联排并共享储能
        scene.world().showSection(util.select().position(west), Direction.DOWN);
        scene.world().showSection(util.select().position(east), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Horizontally adjacent Solar Panels connect automatically and share one combined energy buffer.")
                .pointAt(center.getCenter());
        scene.overlay().showOutline(PonderPalette.GREEN, "group", util.select().fromTo(west, east), 75);
        scene.idle(100);

        // 4) 任意一块底面抽取整组电力 + 护目镜查看状态
        scene.overlay().showText(95).attachKeyFrame()
                .text("Extract the shared energy from the bottom face of any connected panel; goggles show both single and group output.")
                .pointAt(center.below().getCenter());
        bottomArrow(scene, center, 80);
        bottomArrow(scene, west, 80);
        bottomArrow(scene, east, 80);
        scene.idle(105);

        // 5) 发电受区域、时段与天气影响
        scene.overlay().showText(90).attachKeyFrame()
                .text("Generation depends on the current region, time of day, and weather.")
                .pointAt(center.getCenter());
        scene.overlay().showOutline(PonderPalette.BLUE, "rates", util.select().fromTo(west, east), 75);
        scene.idle(100);

        scene.markAsFinished();
    }

    private static void bottomArrow(CreateSceneBuilder scene, BlockPos panel, int duration) {
        Vec3 from = panel.getCenter().add(0, -0.35, 0);
        Vec3 to = panel.getCenter().add(0, -1.05, 0);
        scene.overlay().showBigLine(PonderPalette.OUTPUT, from, to, duration);
    }
}
