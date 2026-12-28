package dimblend.experience.client.ponder;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.gauge.StressGaugeBlockEntity;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** 蒸汽引擎：用基础燃烧室（Create Low-Heated）供热，以及过载断轴、泄压与恢复。 */
final class SteamEngineScenes {
    static void basicBurner(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("steam_engine_basic_burner", "Heating Boilers with Basic Burners");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(5);
        BlockPos burner = new BlockPos(3, 1, 2);
        BlockPos engine = new BlockPos(2, 3, 3);
        BlockPos fan = new BlockPos(2, 1, 2);
        Vec3 burnerFront = util.vector().blockSurface(burner, Direction.NORTH);
        var output = util.select().fromTo(0, 3, 2, 0, 3, 4);
        var burnerBlock = util.select().position(burner);

        // 结构里存的是基础燃烧室；先换成营火，演示后再复原
        scene.world().setBlock(burner, Blocks.CAMPFIRE.defaultBlockState(), false);
        scene.world().showSection(util.select().fromTo(3, 1, 2, 4, 3, 3), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().fromTo(4, 1, 4, 5, 2, 6), Direction.NORTH);
        scene.world().setKineticSpeed(util.select().position(4, 2, 5), -32);
        scene.world().setKineticSpeed(util.select().fromTo(5, 2, 5, 5, 2, 6), 32);
        scene.idle(5);
        scene.world().showSection(util.select().position(engine), Direction.EAST);
        scene.world().showSection(util.select().fromTo(0, 1, 4, 0, 2, 4), Direction.DOWN);
        scene.world().showSection(output, Direction.EAST);
        scene.idle(20);

        scene.overlay().showText(130).attachKeyFrame()
                .text("Campfires and lava no longer heat boilers; use a Basic Burner instead.")
                .pointAt(burnerFront);
        scene.overlay().showOutline(PonderPalette.RED, "heat", burnerBlock, 55);
        scene.idle(60);
        scene.world().hideSection(burnerBlock, Direction.NORTH);
        scene.idle(20);
        scene.world().restoreBlocks(burnerBlock);
        scene.world().showSection(burnerBlock, Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showOutline(PonderPalette.GREEN, "heat", burnerBlock, 40);
        scene.idle(50);

        scene.overlay().showText(150).attachKeyFrame()
                .text("Load fuel and light with Flint and Steel; a Shovel extinguishes it.")
                .pointAt(burnerFront);
        use(scene, burnerFront, new ItemStack(Items.COAL));
        burnerState(scene, burner, "fueled", "true");
        scene.idle(30);
        use(scene, burnerFront, new ItemStack(Items.FLINT_AND_STEEL));
        ignite(scene, burner, true);
        particles(scene, burner.getCenter(), ParticleTypes.FLAME, 1, 30);
        scene.idle(35);
        use(scene, burnerFront, new ItemStack(Items.IRON_SHOVEL));
        ignite(scene, burner, false);
        particles(scene, burner.getCenter(), ParticleTypes.SMOKE, 3, 10);
        scene.idle(35);
        use(scene, burnerFront, new ItemStack(Items.FLINT_AND_STEEL));
        ignite(scene, burner, true);
        particles(scene, burner.getCenter(), ParticleTypes.FLAME, 1, 150);
        scene.idle(25);

        scene.overlay().showText(130).attachKeyFrame()
                .text("Passive heat is shared across Steam Engines; Platinum Fluid Tanks can't boil.")
                .pointAt(util.vector().blockSurface(engine, Direction.NORTH));
        scene.world().setKineticSpeed(output, 16);
        scene.effects().rotationSpeedIndicator(new BlockPos(0, 3, 3));
        scene.idle(60);
        Vec3 tankFront = util.vector().blockSurface(new BlockPos(3, 2, 2), Direction.NORTH);
        // 未装 Create Propulsion 时没有铂金储罐可展示，只跳过这个图标
        BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse("createpropulsion:platinum_fluid_tank"))
                .ifPresent(tank -> scene.overlay().showControls(tankFront, Pointing.RIGHT, 50)
                        .withItem(new ItemStack(tank)));
        scene.overlay().showOutline(PonderPalette.RED, "tank", util.select().fromTo(3, 2, 2, 4, 3, 3), 50);
        scene.idle(85);

        // 鼓风机必须紧贴燃烧室、水平直吹
        var fanLine = util.select().fromTo(0, 1, 2, 2, 1, 2);
        scene.world().showSection(fanLine, Direction.EAST);
        scene.idle(15);
        scene.overlay().showText(130).attachKeyFrame()
                .text("A 256 RPM Encased Fan blowing horizontally upgrades it to active heat.")
                .pointAt(util.vector().blockSurface(fan, Direction.NORTH));
        scene.world().setKineticSpeed(fanLine, 256);
        scene.effects().rotationSpeedIndicator(fan);
        scene.idle(25);
        scene.world().modifyBlock(burner, state -> PonderStates.with(PonderStates.with(PonderStates.with(state,
                "empowered", "true"), "dunswe", "2"), "low", "kindled"), false);
        particles(scene, burner.getCenter(), ParticleTypes.FLAME, 4, 100);
        scene.overlay().showOutline(PonderPalette.OUTPUT, "heat", burnerBlock, 90);
        scene.idle(15);
        scene.world().setKineticSpeed(output, 64);
        scene.effects().rotationSpeedIndicator(new BlockPos(0, 3, 3));
        scene.idle(100);
        scene.markAsFinished();
    }

    static void overload(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("steam_engine_overload", "Steam Engine Overload & Venting");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(5);
        BlockPos engine = new BlockPos(3, 3, 3);
        BlockPos shaft = new BlockPos(1, 3, 3);
        Vec3 engineTop = util.vector().topOf(engine);
        var line = util.select().fromTo(1, 3, 0, 1, 3, 5);
        var extraLoad = util.select().fromTo(1, 3, 0, 1, 3, 1);
        var locked = util.select().position(engine).add(util.select().fromTo(4, 2, 3, 4, 3, 3));

        scene.world().showSection(util.select().fromTo(3, 1, 3, 4, 3, 3), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().fromTo(1, 1, 2, 1, 3, 5), Direction.EAST);
        scene.idle(10);
        load(scene, util, 64, 0.5f);
        scene.effects().rotationSpeedIndicator(shaft);
        scene.idle(20);

        scene.overlay().showText(140).attachKeyFrame()
                .text("Overstress triggers 8 seconds of warnings; relieve load in time to cancel.")
                .pointAt(engineTop);
        scene.world().showSection(extraLoad, Direction.SOUTH);
        scene.idle(15);
        load(scene, util, 0, 1.125f);
        particles(scene, engine.getCenter(), ParticleTypes.CLOUD, 0.5f, 60);
        scene.overlay().showOutline(PonderPalette.RED, "engine", util.select().position(engine), 60);
        scene.idle(60);
        scene.world().hideSection(extraLoad, Direction.NORTH);
        scene.idle(10);
        load(scene, util, 64, 0.5f);
        scene.effects().indicateSuccess(engine);
        scene.overlay().showOutline(PonderPalette.GREEN, "engine", util.select().position(engine), 40);
        scene.idle(65);

        scene.overlay().showText(150).attachKeyFrame()
                .text("If ignored, the shaft pops off and hot steam vents for 32 seconds.")
                .pointAt(util.vector().topOf(shaft));
        scene.world().showSection(extraLoad, Direction.SOUTH);
        scene.idle(15);
        load(scene, util, 0, 1.125f);
        particles(scene, engine.getCenter(), ParticleTypes.CLOUD, 0.5f, 50);
        scene.idle(50);
        scene.world().destroyBlock(shaft);
        var dropped = scene.world().createItemEntity(shaft.getCenter(), new Vec3(-0.05, 0.2, 0), AllBlocks.SHAFT.asStack());
        dial(scene, util, 0);
        particles(scene, engine.getCenter(), ParticleTypes.CLOUD, 4, 235);
        scene.idle(100);

        scene.overlay().showText(130).attachKeyFrame()
                .text("While venting, engine and tank cannot be broken or wrenched, and radiate heat.")
                .pointAt(engineTop);
        scene.overlay().showOutline(PonderPalette.RED, "locked", locked, 120);
        scene.idle(20);
        scene.overlay().showControls(engineTop, Pointing.DOWN, 35).rightClick().withItem(AllItems.WRENCH.asStack());
        scene.idle(50);
        scene.overlay().showControls(util.vector().topOf(4, 3, 3), Pointing.DOWN, 35).leftClick()
                .withItem(new ItemStack(Items.IRON_PICKAXE));
        scene.idle(70);

        scene.world().modifyEntity(dropped, Entity::discard);
        scene.world().hideSection(extraLoad, Direction.NORTH);
        scene.idle(15);
        scene.overlay().showText(120).attachKeyFrame()
                .text("Once venting ends, reattach the shaft to resume—no repair item needed.")
                .pointAt(util.vector().centerOf(shaft));
        scene.idle(10);
        scene.overlay().showControls(util.vector().topOf(shaft), Pointing.DOWN, 30).rightClick()
                .withItem(AllBlocks.SHAFT.asStack());
        scene.idle(10);
        scene.world().restoreBlocks(util.select().position(shaft));
        scene.idle(15);
        load(scene, util, 64, 0.5f);
        scene.effects().rotationSpeedIndicator(shaft);
        scene.effects().indicateSuccess(shaft);
        scene.overlay().showOutline(PonderPalette.GREEN, "line", line.substract(extraLoad), 60);
        scene.idle(95);
        scene.markAsFinished();
    }

    private static void use(CreateSceneBuilder scene, Vec3 at, ItemStack item) {
        scene.overlay().showControls(at, Pointing.RIGHT, 25).rightClick().withItem(item);
        scene.idle(7);
    }

    private static void burnerState(CreateSceneBuilder scene, BlockPos burner, String property, String value) {
        scene.world().modifyBlock(burner, state -> PonderStates.with(state, property, value), false);
    }

    /** 被动热源的 {@code low} 档是该模组追加的取值，与点燃状态同步切换。 */
    private static void ignite(CreateSceneBuilder scene, BlockPos burner, boolean lit) {
        burnerState(scene, burner, "lit", String.valueOf(lit));
        burnerState(scene, burner, "low", lit ? "low" : "none");
    }

    /** 过载时整条传动停转、应力表打满；断轴后另由 {@link #dial} 归零。 */
    private static void load(CreateSceneBuilder scene, SceneBuildingUtil util, float speed, float load) {
        scene.world().setKineticSpeed(util.select().fromTo(1, 3, 0, 1, 3, 5), speed);
        dial(scene, util, load);
    }

    private static void dial(CreateSceneBuilder scene, SceneBuildingUtil util, float load) {
        scene.world().modifyBlockEntityNBT(util.select().position(1, 3, 4), StressGaugeBlockEntity.class,
                nbt -> nbt.putFloat("Value", load));
    }

    private static void particles(CreateSceneBuilder scene, Vec3 at, ParticleOptions particle, float amount, int ticks) {
        scene.effects().emitParticles(at, scene.effects()
                .particleEmitterWithinBlockSpace(particle, new Vec3(0, 0.04, 0)), amount, ticks);
    }

    private SteamEngineScenes() {
    }
}
