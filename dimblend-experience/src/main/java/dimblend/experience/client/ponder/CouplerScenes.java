package dimblend.experience.client.ponder;

import com.simibubi.create.AllItems;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.element.ElementLink;
import net.createmod.ponder.api.element.WorldSectionElement;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.api.scene.Selection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 自动车钩（Simurail）的连挂与解钩。结构文件存的是两车已挂上的姿态，用 {@code moveSection} 拉开；
 * 只演示扳手解钩，不出现红石解钩。
 */
final class CouplerScenes {
    private static final BlockPos LEFT = new BlockPos(4, 3, 5);
    private static final BlockPos RIGHT = new BlockPos(5, 3, 5);
    private static final BlockPos LEFT_BOGEY = new BlockPos(2, 2, 5);
    private static final BlockPos RIGHT_BOGEY = new BlockPos(7, 2, 5);
    /** 两只车钩头部相接处。 */
    private static final Vec3 JOINT = new Vec3(5, 3.75, 5.5);

    static void connect(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("coupler_connect", "Automatic Coupler: Coupling Carriages");
        track(scene, util);
        var left = scene.world().showIndependentSection(leftCar(util), Direction.DOWN);
        var right = scene.world().showIndependentSection(rightCar(util), Direction.DOWN);
        scene.world().moveSection(right, new Vec3(2, 0, 0), 0);
        scene.idle(20);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Mount Automatic Couplers facing each other on two carriage ends")
                .pointAt(new Vec3(4.5, 3.75, 5.5));
        scene.overlay().showOutline(PonderPalette.WHITE, "left", util.select().position(LEFT), 80);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.WHITE, "right", new AABB(RIGHT).move(2, 0, 0), 80);
        scene.idle(100);

        scene.overlay().showText(100).attachKeyFrame()
                .text("When ready couplers approach, they lock into one coupled train")
                .pointAt(JOINT);
        move(scene, right, RIGHT_BOGEY, -2, 30);
        scene.idle(30);
        setCoupled(scene, util, true);
        scene.effects().indicateSuccess(LEFT);
        scene.effects().indicateSuccess(RIGHT);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.GREEN, "locked", couplers(), 60);
        scene.idle(80);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Coupled carriages share traction and travel together on the rails")
                .pointAt(JOINT);
        moveTrain(scene, left, right, 1.5, 40);
        scene.idle(45);
        moveTrain(scene, left, right, -2, 50);
        scene.idle(60);
        scene.markAsFinished();
    }

    static void release(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("coupler_release", "Automatic Coupler: Uncoupling & Auto-Reset");
        track(scene, util);
        setCoupled(scene, util, true);
        var left = scene.world().showIndependentSection(leftCar(util), Direction.DOWN);
        var right = scene.world().showIndependentSection(rightCar(util), Direction.DOWN);
        scene.world().moveSection(left, new Vec3(2, 0, 0), 0);
        scene.world().moveSection(right, new Vec3(2, 0, 0), 0);
        scene.idle(20);
        // 先快后慢再停，对应"低于 1 m/s 才能解钩"
        moveTrain(scene, left, right, -1.5, 20);
        scene.idle(20);
        moveTrain(scene, left, right, -.5, 25);
        scene.idle(30);

        Vec3 leftPost = new Vec3(3.5, 4.95, 5.5);
        Vec3 rightPost = new Vec3(6.5, 4.95, 5.5);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Slow below 1 m/s, then Wrench-click the Automatic Coupler to release")
                .pointAt(JOINT);
        // 跨车电线：解钩那一刻断开
        scene.overlay().showLine(PonderPalette.OUTPUT, leftPost, rightPost, 57);
        scene.idle(50);
        scene.overlay().showControls(util.vector().topOf(LEFT), Pointing.DOWN, 30).rightClick()
                .withItem(AllItems.WRENCH.asStack());
        scene.idle(7);
        setCoupled(scene, util, false);
        var dust = scene.effects().particleEmitterWithinBlockSpace(DustParticleOptions.REDSTONE, Vec3.ZERO);
        // 粒子一直发到第四段拉开之前
        scene.effects().emitParticles(LEFT.getCenter(), dust, 1, 243);
        scene.effects().emitParticles(RIGHT.getCenter(), dust, 1, 243);
        scene.idle(43);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Released couplers emit particles; Wrench-click again anytime to cancel")
                .pointAt(JOINT);
        scene.overlay().showOutline(PonderPalette.RED, "released", util.select().fromTo(LEFT, RIGHT), 80);
        scene.idle(40);
        scene.overlay().showControls(util.vector().topOf(LEFT), Pointing.DOWN, 30).rightClick()
                .withItem(AllItems.WRENCH.asStack());
        scene.idle(60);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Uncoupling also severs wires stretched between the two carriages")
                .pointAt(new Vec3(5, 4.75, 5.5));
        scene.overlay().showLine(PonderPalette.RED, leftPost, new Vec3(4.4, 4.45, 5.5), 85);
        scene.overlay().showLine(PonderPalette.RED, rightPost, new Vec3(5.6, 4.45, 5.5), 85);
        scene.idle(100);

        scene.overlay().showText(100).attachKeyFrame()
                .text("Pulling over 2 blocks apart automatically re-arms the coupler")
                .pointAt(JOINT);
        move(scene, left, LEFT_BOGEY, -1, 35);
        move(scene, right, RIGHT_BOGEY, 1.75, 35);
        scene.idle(35);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.GREEN, "left", new AABB(LEFT).move(-1, 0, 0), 60);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.GREEN, "right", new AABB(RIGHT).move(1.75, 0, 0), 60);
        scene.idle(75);
        scene.markAsFinished();
    }

    private static void track(CreateSceneBuilder scene, SceneBuildingUtil util) {
        scene.configureBasePlate(0, 0, 11);
        scene.scaleSceneView(.7f);
        scene.setSceneOffsetY(-1);
        scene.showBasePlate();
        scene.rotateCameraY(18);
        scene.idle(5);
        scene.world().showSection(util.select().fromTo(0, 1, 5, 10, 1, 5), Direction.DOWN);
        scene.idle(10);
    }

    private static Selection leftCar(SceneBuildingUtil util) {
        return util.select().fromTo(1, 2, 4, 4, 4, 6);
    }

    private static Selection rightCar(SceneBuildingUtil util) {
        return util.select().fromTo(5, 2, 4, 8, 4, 6);
    }

    private static AABB couplers() {
        return new AABB(LEFT).minmax(new AABB(RIGHT));
    }

    private static void moveTrain(CreateSceneBuilder scene, ElementLink<WorldSectionElement> left,
            ElementLink<WorldSectionElement> right, double dx, int ticks) {
        move(scene, left, LEFT_BOGEY, dx, ticks);
        move(scene, right, RIGHT_BOGEY, dx, ticks);
    }

    private static void move(CreateSceneBuilder scene, ElementLink<WorldSectionElement> car, BlockPos bogey,
            double dx, int ticks) {
        scene.world().moveSection(car, new Vec3(dx, 0, 0), ticks);
        // 轮子的滚动方向与 Create 自带列车场景一致：向 -x 开为正
        scene.world().animateBogey(bogey, (float) -dx, ticks);
    }

    /** 车钩渲染器按同步来的伙伴坐标把钩头对到对方身上；这里直接写同一个 NBT 键。 */
    private static void setCoupled(CreateSceneBuilder scene, SceneBuildingUtil util, boolean coupled) {
        partner(scene, util, LEFT, coupled ? RIGHT : null);
        partner(scene, util, RIGHT, coupled ? LEFT : null);
    }

    private static void partner(CreateSceneBuilder scene, SceneBuildingUtil util, BlockPos pos, BlockPos partner) {
        scene.world().modifyBlockEntityNBT(util.select().position(pos), BlockEntity.class, tag -> {
            if (partner == null) {
                tag.remove("partner");
            } else {
                tag.put("partner", NbtUtils.writeBlockPos(partner));
            }
        });
    }

    private CouplerScenes() {
    }
}
