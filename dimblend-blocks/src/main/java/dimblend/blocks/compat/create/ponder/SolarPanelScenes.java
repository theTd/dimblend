package dimblend.blocks.compat.create.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import dimblend.blocks.power.solar.SolarPanels;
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
 * 光伏发电板 Ponder 场景：
 * <ol>
 *   <li>朝上放置与额定 4 FE/s 发电；</li>
 *   <li>严格露天：正上方任意非空气方块（哪怕玻璃）都使发电降为 0；</li>
 *   <li>水平相邻自动联排，每块 100 FE 共享储能；</li>
 *   <li>任意一块底面抽取整组储能 + 护目镜显示本块/联排总发电；</li>
 *   <li>分区倍率：地表时段表 + 雨雪减半、天域 150%、暮色/星光 25%。</li>
 * </ol>
 */
public final class SolarPanelScenes {
    public static void basics(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("solar_panel", "Solar Panel: Sunlight Power");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.9f);
        scene.showBasePlate();

        BlockPos center = new BlockPos(3, 1, 3);
        BlockPos west = center.west();
        BlockPos east = center.east();
        BlockPos cover = center.above();

        // 1) 朝上放置 + 额定发电 4 FE/s
        scene.world().showSection(util.select().position(center), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(95).attachKeyFrame()
                .text("Place Solar Panels face-up. Under open sky each panel generates 4 FE/s.")
                .pointAt(center.getCenter());
        scene.overlay().showOutline(PonderPalette.GREEN, "single", util.select().position(center), 55);
        scene.idle(100);

        // 2) 严格露天：正上方放玻璃也降为 0
        scene.overlay().showText(105).attachKeyFrame()
                .text("Any non-air block directly above, even glass, blocks sunlight and drops output to 0.")
                .colored(PonderPalette.RED).pointAt(cover.getCenter());
        scene.overlay().showControls(cover.getCenter(), Pointing.DOWN, 25).rightClick()
                .withItem(new ItemStack(Blocks.GLASS));
        scene.idle(25);
        scene.world().setBlock(cover, Blocks.GLASS.defaultBlockState(), true);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.RED, center, new AABB(center), 50);
        scene.idle(60);
        scene.world().setBlock(cover, Blocks.AIR.defaultBlockState(), true);
        scene.idle(15);

        // 3) 水平相邻联排 + 共享容量
        scene.world().showSection(util.select().fromTo(west, east), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100).attachKeyFrame()
                .text("Horizontally adjacent panels join into one group; each panel adds 100 FE of shared storage.")
                .pointAt(center.getCenter());
        scene.overlay().showOutline(PonderPalette.GREEN, "group", util.select().fromTo(west, east), 60);
        scene.idle(75);

        // 4) 任意一块底面抽取整组储能 + 护目镜读数
        scene.overlay().showText(110).attachKeyFrame()
                .text("Extract from the bottom face of any panel. Goggles show this panel's output and the whole group's total.")
                .pointAt(center.below().getCenter());
        bottomArrow(scene, center, 55);
        bottomArrow(scene, west, 55);
        bottomArrow(scene, east, 55);
        scene.idle(75);

        // 5) 分区倍率
        scene.overlay().showText(130).attachKeyFrame()
                .text("Surface follows the day clock (50% / 100% / 50%) and rain or snow halves it; Aether 150%; Twilight and Starlight 25%.")
                .pointAt(center.getCenter());
        scene.overlay().showOutline(PonderPalette.BLUE, "rates", util.select().fromTo(west, east), 85);
        scene.idle(95);

        scene.markAsFinished();
    }

    private static void bottomArrow(CreateSceneBuilder scene, BlockPos panel, int duration) {
        Vec3 from = panel.getCenter().add(0, -0.28, 0);
        Vec3 to = panel.getCenter().add(0, -0.85, 0);
        scene.overlay().showBigLine(PonderPalette.OUTPUT, from, to, duration);
    }
}