package dimblend.blocks.fragile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import dimblend.blocks.testing.RecordingLevel;
import dimblend.blocks.testing.RecordingPlayer;
import dimblend.blocks.testing.TestRegistries;
import dimblend.blocks.testing.TestingFml;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.loading.LoadingModList;

/**
 * 脆冰的三条硬口径（1207 锁定规范 item07）：破坏不放水、融化必成空气、精准采集才掉自身。
 *
 * <p>掉落物本身由战利品表决定（{@code FragileIceAssetsTest} 校验 JSON），这里校验的是
 * {@link FragileIceBlock#playerDestroy} 不再走 {@link IceBlock} 的放水分支、以及
 * {@link FragileIceBlock#melt} 只写空气。为了让"断言能抓到水"这件事本身可信，
 * {@link #vanillaIceStillPlacesWaterInTheSameHarness()} 用同一套替身跑原版冰，必须能写出水。</p>
 */
class FragileIceBlockTest {

    private static final BlockPos POS = new BlockPos(0, 64, 0);

    @BeforeAll
    static void bootstrapRegistries() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static FragileIceBlock block;

    /** 用生产属性直接造方块（不重复写一套属性，避免测试替身与真实注册漂移）。 */
    private static FragileIceBlock newBlock() {
        if (block == null) {
            TestRegistries.unfreezeBuiltIns();
            block = new FragileIceBlock(FragileIces.fragileIceProps());
            block.defaultBlockState().initCache();
        }
        return block;
    }

    /** 破坏：只记统计/耗饱食/掉战利品，一个方块都不写（原版冰在这里会把方块换成水）。 */
    @Test
    void breakingNeverPlacesWaterOrAnyOtherBlock() {
        FragileIceBlock block = newBlock();
        RecordingLevel level = RecordingLevel.create();
        RecordingPlayer player = RecordingPlayer.create();
        BlockState state = block.defaultBlockState();
        level.states.put(POS, state);
        level.states.put(POS.below(), Blocks.STONE.defaultBlockState());

        block.playerDestroy(level, player, POS, state, null, new ItemStack(Items.DIAMOND_PICKAXE));

        assertTrue(level.writes.isEmpty(), "脆冰被破坏时不该写任何方块，实际写入: " + level.writes);
        assertEquals(state, level.states.get(POS), "脆冰被破坏后原坐标不该被改写成水/空气");
        assertEquals(1, player.stats.size(), "应记一次 BLOCK_MINED 统计");
        assertSame(block, player.stats.get(0).getValue(), "统计的方块必须是脆冰自己");
        assertEquals(0.005F, player.exhaustion, 1.0E-6F, "耗饱食必须与原版 Block#playerDestroy 一致");
    }

    /** 反色对照：同一套替身 + 同一套调用，原版冰必须写出水，否则"没写水"的断言是假的。 */
    @Test
    void vanillaIceStillPlacesWaterInTheSameHarness() {
        // 原版路径会进 NeoForge 的 EnchantmentHelper 补丁，那里要读 FMLEnvironment.dist。
        TestingFml.forceServerDist();
        RecordingLevel level = RecordingLevel.create();
        RecordingPlayer player = RecordingPlayer.create();
        BlockState state = Blocks.ICE.defaultBlockState();
        level.states.put(POS, state);
        level.states.put(POS.below(), Blocks.STONE.defaultBlockState());

        Blocks.ICE.playerDestroy(level, player, POS, state, null, ItemStack.EMPTY);

        assertEquals(Blocks.WATER.defaultBlockState(), level.states.get(POS),
                "替身必须能抓到原版冰的放水，否则脆冰的'不放水'断言不可信");
        assertEquals(List.of(Blocks.WATER.defaultBlockState()), level.writes);
    }

    /** 融化：光照融化统一走 melt，产物只能是空气，且不通知邻居（原版那条 neighborChanged 是给水流用的）。 */
    @Test
    void meltTurnsIntoAirNeverWater() {
        FragileIceBlock block = newBlock();
        RecordingLevel level = RecordingLevel.create();
        BlockState state = block.defaultBlockState();
        level.states.put(POS, state);

        block.melt(state, level, POS);

        assertEquals(Blocks.AIR.defaultBlockState(), level.states.get(POS));
        assertTrue(level.writes.stream().noneMatch(written -> written.is(Blocks.WATER)),
                "融化绝不能落水，实际写入: " + level.writes);
    }

    /** 半透明相邻面剔除：只认冰家族四件套，普通方块照常渲染。 */
    @Test
    void skipRenderingCullsAgainstTheIceFamilyOnly() {
        FragileIceBlock block = newBlock();
        BlockState state = block.defaultBlockState();

        assertTrue(block.skipRendering(state, state, Direction.UP), "同类必须剔除");
        assertTrue(block.skipRendering(state, Blocks.ICE.defaultBlockState(), Direction.NORTH));
        assertTrue(block.skipRendering(state, Blocks.BLUE_ICE.defaultBlockState(), Direction.EAST));
        assertTrue(block.skipRendering(state, Blocks.FROSTED_ICE.defaultBlockState(), Direction.DOWN));
        assertFalse(block.skipRendering(state, Blocks.STONE.defaultBlockState(), Direction.UP),
                "普通方块不该被剔除，否则冰面会透出空洞");
    }

    /** 方块身份与注册属性：继承 IceBlock、自有 CODEC、原版冰的物理手感。 */
    @Test
    void blockKeepsVanillaIcePhysicsAndItsOwnCodec() {
        FragileIceBlock block = newBlock();
        BlockState state = block.defaultBlockState();
        RecordingLevel level = RecordingLevel.create();

        assertInstanceOf(IceBlock.class, block, "脆冰必须是 IceBlock 的子类");
        assertSame(FragileIceBlock.CODEC, block.codec(), "必须自带 CODEC，否则存档回读会退回原版冰");
        assertEquals(0.98F, block.getFriction(), 1.0E-6F);
        assertEquals(0.5F, state.getDestroySpeed(level, POS), 1.0E-6F);
        assertEquals(SoundType.GLASS, state.getSoundType());
        assertTrue(state.isRandomlyTicking(), "没有随机 tick 就不会光照融化");
        assertFalse(state.canOcclude(), "冰是半透明方块，不能遮挡相邻面");
        assertFalse(state.requiresCorrectToolForDrops(), "徒手即可挖，与原版冰一致");
        // 刷怪位与原版冰一致：只认北极熊，其余生物不能在冰面上生成。
        assertTrue(state.isValidSpawn(level, POS, EntityType.POLAR_BEAR));
        assertFalse(state.isValidSpawn(level, POS, EntityType.ZOMBIE));
    }
}
