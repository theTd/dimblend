package dimblend.experience.client.ponder;

import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import dimblend.experience.compat.create.conduit.TrainConduitRules;
import dimblend.experience.compat.create.conduit.TrainConduitStatus;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;

/** 分液池：管道供水、湿润 7×7 耕地、催熟作物、正上方须为空气，以及下界的蒸发；另有一幕为列车上的潮涌核心供水。 */
final class ItemDrainScenes {
    private static final BlockPos DRAIN = new BlockPos(4, 1, 4);
    private static final BlockPos PUMP = new BlockPos(4, 1, 7);
    private static final BlockPos CONDUIT = new BlockPos(4, 4, 4);
    private static final BlockPos CONDUIT_DRAIN = CONDUIT.below();
    private static final BlockPos CONDUIT_PUMP = new BlockPos(3, 2, 1);

    static void farming(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("item_drain_farming", "Irrigating & Growing with Item Drains");
        scene.configureBasePlate(0, 0, 9);
        scene.scaleSceneView(.8f);
        scene.showBasePlate();
        scene.idle(5);
        Vec3 top = util.vector().topOf(DRAIN);
        var topPipe = util.select().fromTo(4, 2, 4, 4, 3, 4);
        var supply = util.select().fromTo(4, 1, 5, 4, 1, 8).add(util.select().fromTo(4, 2, 7, 4, 2, 8));
        var field = util.select().fromTo(1, 1, 1, 7, 2, 7).substract(util.select().position(DRAIN))
                .substract(topPipe).substract(supply);

        scene.world().showSection(util.select().position(DRAIN), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(supply, Direction.NORTH);
        scene.idle(15);
        scene.overlay().showText(120).attachKeyFrame()
                .text("Pipes can pump water into an Item Drain from any side, including the top.")
                .pointAt(top);
        scene.world().setKineticSpeed(util.select().position(PUMP), -32);
        scene.world().setKineticSpeed(util.select().fromTo(4, 2, 7, 4, 2, 8), 32);
        scene.world().propagatePipeChange(PUMP);
        scene.overlay().showBigLine(PonderPalette.INPUT, new Vec3(4.5, 1.5, 6.5), new Vec3(4.5, 1.5, 5), 50);
        scene.idle(15);
        water(scene, DRAIN, 1000);
        scene.idle(40);
        scene.world().showSection(topPipe, Direction.DOWN);
        scene.idle(10);
        scene.overlay().showBigLine(PonderPalette.INPUT, new Vec3(4.5, 3.8, 4.5), new Vec3(4.5, 2, 4.5), 40);
        scene.idle(50);
        scene.world().hideSection(topPipe, Direction.UP);
        scene.idle(20);

        scene.world().showSection(field, Direction.DOWN);
        scene.idle(20);
        scene.overlay().showText(120).attachKeyFrame()
                .text("Any water inside keeps farmland moist in a 7×7 area without using water.")
                .pointAt(top);
        scene.overlay().showOutline(PonderPalette.BLUE, "area", util.select().fromTo(1, 1, 1, 7, 1, 7), 110);
        scene.idle(25);
        moisture(scene, util, FarmBlock.MAX_MOISTURE);
        scene.idle(105);

        scene.overlay().showText(130).attachKeyFrame()
                .text("With enough water, it periodically uses a bit of water to grow a crop.")
                .pointAt(top);
        scene.idle(15);
        for (BlockPos crop : new BlockPos[] {new BlockPos(2, 2, 2), new BlockPos(6, 2, 3), new BlockPos(3, 2, 5)}) {
            water(scene, DRAIN, -100);
            grow(scene, crop);
            scene.idle(35);
        }
        scene.idle(20);

        // 正上方被方块遮挡：灌溉与催熟一起暂停，耕地逐渐变干
        BlockPos above = DRAIN.above();
        scene.world().setBlock(above, Blocks.STONE_BRICKS.defaultBlockState(), false);
        scene.world().showSection(util.select().position(above), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(120).attachKeyFrame()
                .text("Keep the block directly above open air; covering it pauses both effects.")
                .pointAt(util.vector().topOf(above));
        scene.overlay().showOutline(PonderPalette.RED, "cover", util.select().position(above), 65);
        scene.idle(30);
        moisture(scene, util, 0);
        scene.idle(40);
        scene.world().hideSection(util.select().position(above), Direction.UP);
        scene.idle(15);
        moisture(scene, util, FarmBlock.MAX_MOISTURE);
        scene.effects().indicateSuccess(DRAIN);
        scene.idle(45);

        scene.overlay().showText(110).attachKeyFrame()
                .text("In Nether biomes, open Item Drains slowly evaporate and cannot boost crops.")
                .pointAt(top);
        scene.overlay().showOutline(PonderPalette.RED, "drain", util.select().position(DRAIN), 100);
        scene.world().setKineticSpeed(util.select().position(PUMP), 0);
        scene.world().setKineticSpeed(util.select().fromTo(4, 2, 7, 4, 2, 8), 0);
        scene.world().propagatePipeChange(PUMP);
        scene.effects().emitParticles(top, scene.effects()
                .particleEmitterWithinBlockSpace(ParticleTypes.CLOUD, new Vec3(0, 0.05, 0)), 0.5f, 90);
        for (int i = 0; i < 4; i++) {
            scene.idle(22);
            water(scene, DRAIN, -200);
        }
        scene.idle(35);
        scene.markAsFinished();
    }

    /** 列车潮涌核心：车厢地板上的 42 格框架，水管从框架的空隙伸进内圈，接到核心正下方的分液池。 */
    static void conduit(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("item_drain_conduit", "Train Conduit with Item Drains");
        scene.configureBasePlate(0, 0, 9);
        scene.scaleSceneView(.75f);
        scene.showBasePlate();
        scene.idle(5);
        var core = util.select().position(CONDUIT);
        var drain = util.select().position(CONDUIT_DRAIN);
        var interior = util.select().fromTo(3, 3, 3, 5, 5, 5);
        var supply = util.select().fromTo(3, 2, 0, 3, 2, 3).add(util.select().fromTo(3, 3, 3, 4, 3, 3))
                .add(util.select().fromTo(2, 2, 0, 2, 2, 1));

        scene.world().showSection(util.select().fromTo(1, 1, 0, 7, 1, 8), Direction.DOWN);
        scene.idle(15);
        // 框架自下而上搭起，核心与分液池趁顶部未封时放入
        for (int y = 2; y <= 6; y++) {
            scene.world().showSection(util.select().fromTo(2, y, 2, 6, y, 6)
                    .substract(interior).substract(supply), Direction.DOWN);
            scene.idle(6);
            if (y == 3) {
                scene.world().showSection(drain, Direction.DOWN);
                scene.idle(6);
            } else if (y == 4) {
                scene.world().showSection(core, Direction.DOWN);
                scene.idle(6);
            }
        }
        scene.idle(10);
        scene.overlay().showText(120).attachKeyFrame()
                .text("On a train, an Item Drain under a 42-block Conduit activates it out of water.")
                .pointAt(CONDUIT.getCenter());
        scene.overlay().showOutline(PonderPalette.BLUE, "frame", util.select().fromTo(2, 2, 2, 6, 6, 6), 50);
        scene.idle(55);
        scene.overlay().showOutline(PonderPalette.GREEN, "drain", drain, 60);
        scene.idle(80);

        // 内圈混入其他方块就算被挡；水管则可以伸进来
        BlockPos obstacle = new BlockPos(5, 4, 3);
        scene.overlay().showText(150).attachKeyFrame()
                .text("Keep the 3×3×3 interior clear except air, water, Create pipes, and the drain.")
                .pointAt(CONDUIT.getCenter());
        scene.overlay().showOutline(PonderPalette.BLUE, "interior", interior, 40);
        scene.idle(45);
        scene.world().setBlock(obstacle, Blocks.STONE_BRICKS.defaultBlockState(), false);
        scene.world().showSection(util.select().position(obstacle), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showOutline(PonderPalette.RED, "obstacle", util.select().position(obstacle), 30);
        scene.idle(35);
        scene.world().hideSection(util.select().position(obstacle), Direction.UP);
        scene.idle(20);
        scene.world().setBlock(obstacle, Blocks.AIR.defaultBlockState(), false);
        scene.world().showSection(supply, Direction.SOUTH);
        scene.idle(55);

        scene.overlay().showText(170).attachKeyFrame()
                .text("With continuous water, the train Conduit grants Conduit Power dimension-wide.")
                .pointAt(CONDUIT.getCenter());
        scene.world().setKineticSpeed(util.select().position(CONDUIT_PUMP), -32);
        scene.world().setKineticSpeed(util.select().fromTo(2, 2, 0, 2, 2, 1), 32);
        scene.world().propagatePipeChange(CONDUIT_PUMP);
        scene.overlay().showBigLine(PonderPalette.INPUT, new Vec3(3.5, 2.5, 1.5), new Vec3(3.5, 2.5, 3.5), 45);
        scene.idle(20);
        for (int i = 0; i < 3; i++) {
            water(scene, CONDUIT_DRAIN, 500);
            scene.idle(10);
        }
        activate(scene, util);
        scene.effects().indicateSuccess(CONDUIT);
        scene.idle(15);
        // 向外扩散的方框表示效果不限于核心附近
        AABB wave = new AABB(CONDUIT);
        for (int i = 0; i < 8; i++) {
            scene.overlay().chaseBoundingBoxOutline(PonderPalette.OUTPUT, "power", wave.inflate(i * 0.75, 0, i * 0.75), 12);
            scene.idle(8);
        }
        scene.idle(60);
        scene.markAsFinished();
    }

    /**
     * 写入与实机相同的同步标签，让核心按已激活渲染（张开的外壳、睁眼、气流与鹦鹉螺粒子）。
     * 思索世界不是 Sable 载具，不写标签时原版判定会因核心没有浸水而一直不激活。
     */
    private static void activate(CreateSceneBuilder scene, SceneBuildingUtil util) {
        scene.world().modifyBlockEntityNBT(util.select().position(CONDUIT), ConduitBlockEntity.class, tag -> {
            CompoundTag train = new CompoundTag();
            train.putInt(TrainConduitRules.TAG_STATUS, TrainConduitStatus.ACTIVE.ordinal());
            train.putBoolean(TrainConduitRules.TAG_ACTIVE, true);
            train.putBoolean(TrainConduitRules.TAG_HUNTING, true);
            tag.put(TrainConduitRules.SYNC_TAG, train);
        });
    }

    /** 直接改分液池存量（负数为消耗）；画面只表示多少，具体数值以实机为准。 */
    private static void water(CreateSceneBuilder scene, BlockPos pos, int change) {
        scene.world().modifyBlockEntity(pos, ItemDrainBlockEntity.class, drain -> {
            var tank = drain.getBehaviour(SmartFluidTankBehaviour.TYPE).getPrimaryHandler();
            int amount = Math.clamp(tank.getFluidAmount() + change, 0, tank.getCapacity());
            tank.setFluid(amount == 0 ? FluidStack.EMPTY : new FluidStack(Fluids.WATER, amount));
        });
    }

    private static void moisture(CreateSceneBuilder scene, SceneBuildingUtil util, int moisture) {
        scene.world().modifyBlocks(util.select().fromTo(1, 1, 1, 7, 1, 7),
                state -> state.hasProperty(FarmBlock.MOISTURE) ? state.setValue(FarmBlock.MOISTURE, moisture) : state, false);
    }

    private static void grow(CreateSceneBuilder scene, BlockPos crop) {
        scene.world().modifyBlock(crop, state -> state.setValue(CropBlock.AGE, CropBlock.MAX_AGE), false);
        scene.effects().emitParticles(crop.getCenter(), scene.effects()
                .particleEmitterWithinBlockSpace(ParticleTypes.HAPPY_VILLAGER, Vec3.ZERO), 3, 8);
    }

    private ItemDrainScenes() {
    }
}
