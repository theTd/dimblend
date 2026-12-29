package dimblend.experience.client.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;

/**
 * 批次 1229 N4：晶生催化器思索（{@code eternal_starlight:crystalborn_catalyst}，需 {@code eternal_starlight} 在场）。
 */
final class CrystalbornCatalystScenes {

    private static final BlockPos TEMPLATE = new BlockPos(2, 1, 2);
    private static final BlockPos CATALYST = new BlockPos(2, 2, 2);
    private static final BlockPos REDSTONE_BLOCK = new BlockPos(3, 2, 2);
    private static final BlockPos ORE_A = new BlockPos(0, 1, 2);
    private static final BlockPos ORE_B = new BlockPos(4, 1, 2);
    private static final BlockPos ORE_C = new BlockPos(2, 1, 4);

    static void catalyst(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("crystalborn_catalyst", "Crystalborn Catalyst");
        scene.configureBasePlate(0, 0, 5);
        scene.showBasePlate();
        scene.idle(10);

        // 1) 仅限地面放置，不可上列车
        scene.world().showSection(util.select().fromTo(0, 1, 0, 4, 1, 4), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().position(CATALYST), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Place the Crystalborn Catalyst on solid terrain — it cannot be placed or run on trains.")
                .pointAt(util.vector().topOf(CATALYST));
        scene.overlay().showOutline(PonderPalette.BLUE, "catalyst", util.select().position(CATALYST), 75);
        scene.idle(100);

        // 2) 贴放红石块启用定点模板挖掘模式
        scene.world().showSection(util.select().position(REDSTONE_BLOCK), Direction.WEST);
        scene.idle(15);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Place a Redstone Block next to the catalyst to activate targeted template mining.")
                .pointAt(util.vector().topOf(REDSTONE_BLOCK));
        scene.world().modifyBlock(CATALYST, s -> PonderStates.with(s, "lit", "true"), false);
        scene.overlay().showOutline(PonderPalette.RED, "redstone", util.select().position(REDSTONE_BLOCK), 75);
        scene.idle(100);

        // 3) 正下方方块为模板，不会被破坏
        scene.overlay().showText(90).attachKeyFrame()
                .text("The block directly underneath serves as the template and is never mined itself.")
                .pointAt(util.vector().centerOf(TEMPLATE));
        scene.overlay().showOutline(PonderPalette.GREEN, "template", util.select().position(TEMPLATE), 75);
        scene.idle(100);

        // 4) 放入燃料后挖掘周边相同方块并将掉落物收入内部
        scene.overlay().showText(95).attachKeyFrame()
                .text("With fuel supplied, it mines matching blocks nearby and stores the drops inside.")
                .pointAt(util.vector().centerOf(ORE_A));
        var targets = util.select().position(ORE_A)
                .add(util.select().position(ORE_B))
                .add(util.select().position(ORE_C));
        scene.overlay().showOutline(PonderPalette.OUTPUT, "targets", targets, 45);
        scene.idle(35);
        scene.world().setBlock(ORE_A, Blocks.AIR.defaultBlockState(), true);
        scene.idle(15);
        scene.world().setBlock(ORE_B, Blocks.AIR.defaultBlockState(), true);
        scene.idle(15);
        scene.world().setBlock(ORE_C, Blocks.AIR.defaultBlockState(), true);
        scene.effects().indicateSuccess(CATALYST);
        scene.idle(40);
        scene.markAsFinished();
    }

    private CrystalbornCatalystScenes() {
    }
}
