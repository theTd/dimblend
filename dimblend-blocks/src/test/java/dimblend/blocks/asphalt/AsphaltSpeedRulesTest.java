package dimblend.blocks.asphalt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

import com.google.gson.JsonParser;

import dev.ryanhcode.sable.companion.math.Pose3d;
import dimblend.blocks.testing.RecordingLevel;
import dimblend.blocks.testing.TestRegistries;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.loading.LoadingModList;

/** 沥青"踩着才加速"的判定表、方块范围、原版取值来源与车体坐标换算。 */
class AsphaltSpeedRulesTest {

    private static final float ASPHALT = AsphaltFloors.ASPHALT_SPEED_FACTOR;
    private static final String CARPET = "dimblend_blocks:asphalt_floor";
    private static final String CDG_BLOCK = "createdieselgenerators:asphalt_block";
    private static final String CDG_SLAB = "createdieselgenerators:asphalt_slab";
    private static final String CDG_STAIRS = "createdieselgenerators:asphalt_stairs";

    private static final BlockPos FEET = new BlockPos(3, 64, -5);
    private static final BlockPos BELOW = FEET.below();

    private static AsphaltFloorBlock carpet;

    @BeforeAll
    static void bootstrapRegistries() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        TestRegistries.unfreezeBuiltIns();
        carpet = new AsphaltFloorBlock(AsphaltFloors.asphaltFloorProps());
    }

    private static boolean targeted(String id, boolean fixCdg) {
        return AsphaltSpeedRules.isTargetAsphalt(ResourceLocation.parse(id), fixCdg);
    }

    // ---- 判定表：形状 × 着地/空中 × 世界/Sable × 两种范围 ----

    /**
     * {@code vanilla} 是原版在该姿态下的返回值：世界里踩着沥青都是 1.25；
     * Sable 上地毯与下半砖因为采样穿到下一格而是 1.0，其余形状是 1.25。
     */
    @ParameterizedTest(name = "{0} {1} sable={2} fixCdg={3}")
    @CsvSource({
            // 方块 id, 形状, 在 Sable 上, 修 CDG, 原版返回值, 着地期望, 空中期望
            CARPET + ",     carpet,      false, true,  1.25, 1.25, 1.0",
            CARPET + ",     carpet,      false, false, 1.25, 1.25, 1.0",
            CARPET + ",     carpet,      true,  true,  1.0,  1.25, 1.0",
            CARPET + ",     carpet,      true,  false, 1.0,  1.25, 1.0",
            CDG_SLAB + ",   bottom_slab, false, true,  1.25, 1.25, 1.0",
            CDG_SLAB + ",   bottom_slab, false, false, 1.25, 1.25, 1.25",
            CDG_SLAB + ",   bottom_slab, true,  true,  1.0,  1.25, 1.0",
            CDG_SLAB + ",   bottom_slab, true,  false, 1.0,  1.0,  1.25",
            CDG_SLAB + ",   top_slab,    false, true,  1.25, 1.25, 1.0",
            CDG_SLAB + ",   top_slab,    false, false, 1.25, 1.25, 1.25",
            CDG_SLAB + ",   top_slab,    true,  true,  1.25, 1.25, 1.0",
            CDG_SLAB + ",   top_slab,    true,  false, 1.25, 1.25, 1.25",
            CDG_STAIRS + ", stairs_low,  false, true,  1.25, 1.25, 1.0",
            CDG_STAIRS + ", stairs_low,  false, false, 1.25, 1.25, 1.25",
            CDG_STAIRS + ", stairs_low,  true,  true,  1.0,  1.25, 1.0",
            CDG_STAIRS + ", stairs_low,  true,  false, 1.0,  1.0,  1.25",
            CDG_STAIRS + ", stairs_high, false, true,  1.25, 1.25, 1.0",
            CDG_STAIRS + ", stairs_high, false, false, 1.25, 1.25, 1.25",
            CDG_STAIRS + ", stairs_high, true,  true,  1.25, 1.25, 1.0",
            CDG_STAIRS + ", stairs_high, true,  false, 1.25, 1.25, 1.25",
            CDG_BLOCK + ",  full,        false, true,  1.25, 1.25, 1.0",
            CDG_BLOCK + ",  full,        false, false, 1.25, 1.25, 1.25",
            CDG_BLOCK + ",  full,        true,  true,  1.25, 1.25, 1.0",
            CDG_BLOCK + ",  full,        true,  false, 1.25, 1.25, 1.25",
    })
    void asphaltBoostsOnlyWhileStoodOn(String id, String shape, boolean onSable, boolean fixCdg,
            float vanillaOnGround, float expectedOnGround, float expectedAirborne) {
        boolean asphalt = targeted(id, fixCdg);

        if (onSable) {
            assertEquals(expectedOnGround, AsphaltSpeedRules.resolveSpeedFactor(
                    true, vanillaOnGround, asphalt && vanillaOnGround != 1.0F, ASPHALT, asphalt), shape + " 着地");
        } else {
            // 踩在世界地面上不经过判定，原样返回。
            assertEquals(expectedOnGround, vanillaOnGround, shape + " 着地");
        }
        // 空中：采样点落进沥青格时原版返回 1.25。
        assertEquals(expectedAirborne, AsphaltSpeedRules.resolveSpeedFactor(
                false, ASPHALT, asphalt, onSable ? ASPHALT : 1.0F, onSable && asphalt),
                shape + " 空中");
    }

    @ParameterizedTest
    @ValueSource(floats = {0.4F, 1.0F, 1.25F, 1.5F})
    void factorsThatDoNotComeFromAsphaltAreUntouched(float factor) {
        for (boolean onGround : new boolean[] {true, false}) {
            assertEquals(factor, AsphaltSpeedRules.resolveSpeedFactor(onGround, factor, false, factor, false));
        }
        // 空中时 Sable 脚下是不是沥青都不得带来加速。
        assertEquals(factor, AsphaltSpeedRules.resolveSpeedFactor(false, factor, false, ASPHALT, true));
    }

    // ---- 方块范围 ----

    @Test
    void scopeSwitchOnlyAffectsTheThreeCdgBlocks() {
        assertTrue(targeted(CARPET, true));
        assertTrue(targeted(CARPET, false));
        for (String id : List.of(CDG_BLOCK, CDG_SLAB, CDG_STAIRS)) {
            assertTrue(targeted(id, true), id);
            assertFalse(targeted(id, false), id);
        }
        for (String id : List.of("minecraft:stone", "minecraft:soul_sand", "minecraft:asphalt_block",
                "createdieselgenerators:asphalt_floor", "dimblend_blocks:asphalt_block")) {
            assertFalse(targeted(id, true), id);
        }
    }

    @Test
    void blockStatesAreClassified() {
        assertTrue(AsphaltSpeedRules.isTargetAsphalt(carpet.defaultBlockState()));
        for (Block block : List.of(Blocks.SOUL_SAND, Blocks.HONEY_BLOCK, Blocks.STONE, Blocks.AIR, Blocks.WATER,
                Blocks.BLACK_CARPET)) {
            assertFalse(AsphaltSpeedRules.isTargetAsphalt(block.defaultBlockState()), block.toString());
        }
        assertEquals(0.4F, Blocks.SOUL_SAND.getSpeedFactor());
        assertEquals(0.4F, Blocks.HONEY_BLOCK.getSpeedFactor());
        assertEquals(1.0F, Blocks.STONE.getSpeedFactor());
    }

    // ---- 原版两步读取的来源 ----

    private static BlockState source(BlockState feet, BlockState below) {
        RecordingLevel level = RecordingLevel.create();
        level.states.put(FEET, feet);
        level.states.put(BELOW, below);
        return AsphaltSpeedRules.factorSource(level, FEET, () -> BELOW);
    }

    @Test
    void factorSourceFollowsTheVanillaReadOrder() {
        BlockState asphalt = carpet.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState soulSand = Blocks.SOUL_SAND.defaultBlockState();
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState bubbles = Blocks.BUBBLE_COLUMN.defaultBlockState();

        assertSame(asphalt, source(asphalt, soulSand), "脚所在格非 1.0 时直接采用");
        assertSame(asphalt, source(air, asphalt), "脚所在格为 1.0 时采用下方那格（跳起后的弹射来源）");
        assertSame(soulSand, source(soulSand, asphalt), "灵魂沙不能被下方沥青顶替");
        assertSame(water, source(water, asphalt), "水不看下方");
        assertSame(bubbles, source(bubbles, asphalt), "气泡柱不看下方");
    }

    // ---- 车体坐标换算 ----

    /** 把车体内的脚底坐标摆到世界，再走生产换算取回方块坐标。 */
    private static BlockPos sampleBelowFeet(Pose3d last, Pose3d logical, double x, double feetY, double z) {
        Vector3d world = last.transformPosition(new Vector3d(x, feetY, z), new Vector3d());
        world.y -= AsphaltSpeedRules.FOOT_SAMPLE_DEPTH;
        return AsphaltSpeedRules.SableProbe.footBlockPos(last, logical, world);
    }

    private static Pose3d pose(double worldY, double yawDegrees, Vector3d plotAnchor) {
        return new Pose3d(new Vector3d(120.3, worldY, -48.7),
                new Quaterniond().rotateY(Math.toRadians(yawDegrees)), plotAnchor, new Vector3d(1.0));
    }

    /** 顶面高度：地毯 0.0625、下半砖/楼梯低侧 0.5、整块/上半砖/楼梯高侧 1.0；含负坐标与真实 plot 量级。 */
    @ParameterizedTest
    @CsvSource({
            "0.0625, 20480008, 128, 20480008",
            "0.5,    20480008, 128, 20480008",
            "1.0,    20480008, 128, 20480008",
            "0.0625, -20480009, -17, -20480009",
            "0.5,    -20480009, -17, -20480009",
            "1.0,    -20480009, -17, -20480009",
            "0.0625, -1, -1, -1",
            "0.5,    -1, -1, -1",
            "1.0,    -1, -1, -1",
    })
    void footSampleLandsInTheBlockBeingStoodOn(double top, int x, int y, int z) {
        BlockPos block = new BlockPos(x, y, z);
        for (double yaw : new double[] {0.0, 37.0, 180.0, -90.0}) {
            Pose3d pose = pose(80.25, yaw, new Vector3d(x + 4.5, y + 0.5, z - 3.5));
            for (double edge : new double[] {0.05, 0.5, 0.95}) {
                assertEquals(block, sampleBelowFeet(pose, pose, x + edge, y + top, z + edge), "yaw=" + yaw);
            }
        }
    }

    /** 列车爬升/下降时实体坐标仍对齐上一 tick 的位姿；换成 logicalPose 会穿到地毯下面。 */
    @Test
    void climbingCarIsSampledInTheFrameTheFeetAreIn() {
        BlockPos block = new BlockPos(20480008, 128, 20480008);
        Vector3d anchor = new Vector3d(20480008.5, 128.5, 20480008.5);
        Pose3d last = pose(80.0, 0.0, anchor);
        for (double climb : new double[] {-0.5, -0.1, 0.1, 0.5}) {
            Pose3d logical = pose(80.0 + climb, 0.0, anchor);
            assertEquals(block, sampleBelowFeet(last, logical, block.getX() + 0.5, block.getY() + 0.0625,
                    block.getZ() + 0.5), "climb=" + climb);
        }

        Pose3d climbed = pose(80.1, 0.0, anchor);
        Vector3d world = last.transformPosition(
                new Vector3d(block.getX() + 0.5, block.getY() + 0.0625, block.getZ() + 0.5), new Vector3d());
        world.y -= AsphaltSpeedRules.FOOT_SAMPLE_DEPTH;
        assertNotEquals(block, AsphaltSpeedRules.SableProbe.footBlockPos(climbed, climbed, world),
                "对照：误用 logicalPose 时本用例必须能暴露问题");
    }

    // ---- 行驶中的混铺甲板 ----

    private static final BlockPos DECK = new BlockPos(20480008, 128, 20480008);

    /**
     * 站在 {@code DECK} 那一格上、车体这一 tick 位移 {@code carMotion} 时的最终系数。
     * 原版返回值按 Sable 的口径现算：世界坐标读一次，再用 {@code logicalPose} 往下 0.500001 读一次。
     */
    private static float factorOnMovingDeck(Map<BlockPos, BlockState> deck, double feetX, double feetZ,
            Vector3d carMotion, float expectedVanilla) {
        RecordingLevel level = RecordingLevel.create();
        level.states.putAll(deck);
        Pose3d last = pose(80.0, 0.0, new Vector3d(DECK.getX() + 0.5, DECK.getY() + 0.5, DECK.getZ() + 0.5));
        Pose3d logical = new Pose3d(last.position().add(carMotion, new Vector3d()), new Quaterniond(),
                new Vector3d(last.rotationPoint()), new Vector3d(1.0));
        Vector3d feet = last.transformPosition(
                new Vector3d(DECK.getX() + feetX, DECK.getY() + 1.0, DECK.getZ() + feetZ), new Vector3d());
        BlockPos worldFeet = BlockPos.containing(feet.x, feet.y, feet.z);

        Vector3d sampled = logical.transformPositionInverse(
                new Vector3d(feet.x, feet.y - 0.500001, feet.z), new Vector3d());
        BlockPos below = BlockPos.containing(sampled.x, sampled.y, sampled.z);
        float vanilla = AsphaltSpeedRules.factorSource(level, worldFeet, () -> below).getBlock().getSpeedFactor();
        assertEquals(expectedVanilla, vanilla, "前提：原版采样结果");

        BlockState foot = level.getBlockState(AsphaltSpeedRules.SableProbe.footBlockPos(last, logical,
                new Vector3d(feet.x, feet.y - AsphaltSpeedRules.FOOT_SAMPLE_DEPTH, feet.z)));
        return AsphaltSpeedRules.onDeck(level, foot, worldFeet, () -> below, vanilla);
    }

    /** 车体位移方向与沥青相对位置：前进、倒车、侧移、爬升各一例，采样点都落进相邻的沥青。 */
    @ParameterizedTest(name = "motion=({2},{3},{4})")
    @CsvSource({
            // 脚的 x, z,  车体位移 x, y, z,   沥青相对脚下方块的偏移
            "0.25, 0.5,  1.0,  0.0,  0.0,  -1,  0,  0",
            "0.75, 0.5, -1.0,  0.0,  0.0,   1,  0,  0",
            "0.5, 0.25,  0.0,  0.0,  1.0,   0,  0, -1",
            "0.5, 0.75,  0.0,  0.0, -1.0,   0,  0,  1",
            "0.5, 0.5,   0.0,  0.6,  0.0,   0, -1,  0",
    })
    void neighbouringAsphaltDoesNotLeakOntoOtherGround(double feetX, double feetZ, double mx, double my, double mz,
            int ax, int ay, int az) {
        Vector3d motion = new Vector3d(mx, my, mz);
        BlockPos asphaltPos = DECK.offset(ax, ay, az);
        BlockState asphalt = carpet.defaultBlockState();
        for (Block ground : List.of(Blocks.STONE, Blocks.SOUL_SAND, Blocks.HONEY_BLOCK)) {
            assertEquals(ground.getSpeedFactor(), factorOnMovingDeck(
                    Map.of(DECK, ground.defaultBlockState(), asphaltPos, asphalt), feetX, feetZ, motion, ASPHALT),
                    ground.toString());
        }
        // 悬在石头边缘：脚下是空气，也不该拿到隔壁沥青的加速。
        assertEquals(1.0F, factorOnMovingDeck(Map.of(asphaltPos, asphalt), feetX, feetZ, motion, ASPHALT));
        // 真踩着沥青时一直加速，不论采样点落到哪里。
        assertEquals(ASPHALT, factorOnMovingDeck(
                Map.of(DECK, asphalt, asphaltPos, Blocks.STONE.defaultBlockState()), feetX, feetZ, motion, 1.0F));
        assertEquals(ASPHALT, factorOnMovingDeck(
                Map.of(DECK, asphalt, asphaltPos, asphalt), feetX, feetZ, motion, ASPHALT));
    }

    /** 与沥青无关的系数照旧交给原版，哪怕它同样采偏了一格。 */
    @Test
    void factorsSampledFromOtherBlocksOnAMovingDeckStayVanilla() {
        Vector3d forward = new Vector3d(1.0, 0.0, 0.0);
        assertEquals(0.4F, factorOnMovingDeck(Map.of(DECK, Blocks.STONE.defaultBlockState(),
                DECK.west(), Blocks.SOUL_SAND.defaultBlockState()), 0.25, 0.5, forward, 0.4F));
        assertEquals(0.4F, factorOnMovingDeck(Map.of(DECK, Blocks.SOUL_SAND.defaultBlockState(),
                DECK.west(), Blocks.SOUL_SAND.defaultBlockState()), 0.25, 0.5, forward, 0.4F));
        assertEquals(1.0F, factorOnMovingDeck(Map.of(DECK, Blocks.STONE.defaultBlockState(),
                DECK.west(), Blocks.STONE.defaultBlockState()), 0.25, 0.5, forward, 1.0F));
    }

    /** 在行驶的车上跳起来：不论采到什么沥青都没有加速。 */
    @Test
    void airborneOverAMovingDeckGetsNoAsphaltBoost() {
        for (boolean footIsAsphalt : new boolean[] {true, false}) {
            assertEquals(1.0F, AsphaltSpeedRules.resolveSpeedFactor(false, ASPHALT, true, ASPHALT, footIsAsphalt));
        }
        assertEquals(0.4F, AsphaltSpeedRules.resolveSpeedFactor(false, 0.4F, false, ASPHALT, true));
    }

    /** 刚组装的车体 lastPose 没有旋转锚点，退回 logicalPose。 */
    @Test
    void freshCarWithoutALastPoseUsesTheLogicalPose() {
        BlockPos block = new BlockPos(20480008, 128, 20480008);
        Pose3d logical = pose(80.0, 0.0, new Vector3d(20480008.5, 128.5, 20480008.5));
        Vector3d world = logical.transformPosition(
                new Vector3d(block.getX() + 0.5, block.getY() + 0.0525, block.getZ() + 0.5), new Vector3d());

        assertEquals(block, AsphaltSpeedRules.SableProbe.footBlockPos(new Pose3d(), logical, world));
    }

    // ---- mixin 接线 ----

    /** mixin 用 require/allow = 2 钉死；NeoForge 升级若改了返回点数量，这里先红，而不是进游戏才崩。 */
    @Test
    void targetMethodStillHasTwoReturnsAndTheMixinIsRegistered() throws Exception {
        ClassNode entity = new ClassNode();
        try (InputStream in = Block.class.getClassLoader()
                .getResourceAsStream("net/minecraft/world/entity/Entity.class")) {
            new ClassReader(in).accept(entity, 0);
        }
        int returns = 0;
        for (var method : entity.methods) {
            if (method.name.equals("getBlockSpeedFactor") && method.desc.equals("()F")) {
                for (var insn : method.instructions) {
                    returns += insn.getOpcode() == Opcodes.FRETURN ? 1 : 0;
                }
            }
        }
        assertEquals(2, returns);

        var config = JsonParser.parseString(
                Files.readString(Path.of("src/main/resources/dimblend_blocks.mixins.json"))).getAsJsonObject();
        assertTrue(config.getAsJsonArray("mixins").contains(JsonParser.parseString("\"EntityAsphaltSpeedMixin\"")),
                "必须是双端 mixin：玩家移动由客户端计算");
    }
}
