package dimblend.blocks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.Event;
import net.neoforged.fml.loading.LoadingModList;

import sun.misc.Unsafe;

/**
 * 两个对外 API 事件的数据契约：构造期只做「非空 + 坐标快照」，getter 原样回读。
 *
 * <p>事件不碰维度、不碰玩家状态，所以 {@link ServerLevel} / {@link ServerPlayer} 一律用
 * {@link Unsafe} 跳过构造器造替身（与 {@code TrainTubeLifecycleTest} 同一套手法），
 * 纯 JUnit 进程里不需要起服务端。真正重要的口径只有两条：空参数必须炸，
 * 传入可变 {@code BlockPos} 时必须留快照——监听者拿到的事件不该被调用方事后改写。</p>
 *
 * <p>发布点（易碎石头成形的两处、拉环拉下的一处）属于方块行为，由 GameTest 覆盖，这里不重复。</p>
 */
class BlockApiEventsTest {

    private static final BlockPos POS = new BlockPos(12, 64, -30);

    @BeforeAll
    static void bootstrapRegistries() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void fragileStoneFormedEventReadsBackItsInputs() {
        ServerLevel level = allocate(ServerLevel.class);
        BlockState state = Blocks.COBBLESTONE.defaultBlockState();

        FragileStoneFormedEvent event = new FragileStoneFormedEvent(level, POS, state);

        assertSame(level, event.getLevel(), "维度必须原样回读");
        assertEquals(POS, event.getPos());
        assertSame(state, event.getState(), "产物状态必须原样回读（监听者要按它区分圆石/石头）");
    }

    @Test
    void fragileStoneFormedEventSnapshotsAMutablePos() {
        ServerLevel level = allocate(ServerLevel.class);
        BlockPos.MutableBlockPos mutable = new BlockPos(1, 2, 3).mutable();

        FragileStoneFormedEvent event = new FragileStoneFormedEvent(level, mutable, Blocks.STONE.defaultBlockState());
        mutable.set(9, -4, 7);

        assertEquals(new BlockPos(1, 2, 3), event.getPos(), "事件坐标必须是构造那一刻的快照");
        assertNotSame(mutable, event.getPos());
        assertFalse(event.getPos() instanceof BlockPos.MutableBlockPos, "对外暴露的坐标不许是可变实例");
    }

    @Test
    void fragileStoneFormedEventRejectsNulls() {
        ServerLevel level = allocate(ServerLevel.class);
        BlockState state = Blocks.STONE.defaultBlockState();

        assertEquals("level", assertThrows(NullPointerException.class,
                () -> new FragileStoneFormedEvent(null, POS, state)).getMessage());
        assertEquals("pos", assertThrows(NullPointerException.class,
                () -> new FragileStoneFormedEvent(level, null, state)).getMessage());
        assertEquals("state", assertThrows(NullPointerException.class,
                () -> new FragileStoneFormedEvent(level, POS, null)).getMessage());
    }

    @Test
    void pullRingPulledEventReadsBackItsInputs() {
        ServerLevel level = allocate(ServerLevel.class);
        ServerPlayer player = allocate(ServerPlayer.class);

        PullRingPulledEvent event = new PullRingPulledEvent(level, player, POS, 1234L);

        assertSame(level, event.getLevel(), "维度必须原样回读");
        assertSame(player, event.getPlayer(), "拉下者必须原样回读");
        assertEquals(POS, event.getPos());
        assertEquals(1234L, event.getGameTime());
    }

    @Test
    void pullRingPulledEventKeepsTheWideGameTimeRange() {
        ServerLevel level = allocate(ServerLevel.class);
        ServerPlayer player = allocate(ServerPlayer.class);

        assertEquals(0L, new PullRingPulledEvent(level, player, POS, 0L).getGameTime(), "开服第一 tick 是合法值");
        assertEquals(Long.MIN_VALUE, new PullRingPulledEvent(level, player, POS, Long.MIN_VALUE).getGameTime(),
                "gameTime 是长期运行的 tick 计数，不许按 int 截断或做符号判断");
        assertEquals(Long.MAX_VALUE, new PullRingPulledEvent(level, player, POS, Long.MAX_VALUE).getGameTime());
    }

    @Test
    void pullRingPulledEventSnapshotsAMutablePos() {
        ServerLevel level = allocate(ServerLevel.class);
        ServerPlayer player = allocate(ServerPlayer.class);
        BlockPos.MutableBlockPos mutable = new BlockPos(4, 70, 4).mutable();

        PullRingPulledEvent event = new PullRingPulledEvent(level, player, mutable, 20L);
        mutable.set(0, 0, 0);

        assertEquals(new BlockPos(4, 70, 4), event.getPos(), "事件坐标必须是构造那一刻的快照");
        assertFalse(event.getPos() instanceof BlockPos.MutableBlockPos, "对外暴露的坐标不许是可变实例");
    }

    @Test
    void pullRingPulledEventRejectsNulls() {
        ServerLevel level = allocate(ServerLevel.class);
        ServerPlayer player = allocate(ServerPlayer.class);

        assertEquals("level", assertThrows(NullPointerException.class,
                () -> new PullRingPulledEvent(null, player, POS, 0L)).getMessage());
        assertEquals("player", assertThrows(NullPointerException.class,
                () -> new PullRingPulledEvent(level, null, POS, 0L)).getMessage());
        assertEquals("pos", assertThrows(NullPointerException.class,
                () -> new PullRingPulledEvent(level, player, null, 0L)).getMessage());
    }

    @Test
    void bothEventsArePublicFinalNeoForgeEvents() throws ReflectiveOperationException {
        for (Class<?> type : List.of(FragileStoneFormedEvent.class, PullRingPulledEvent.class)) {
            assertEquals(Event.class, type.getSuperclass(), type.getSimpleName() + " 必须直接继承 NeoForge 的 Event");
            assertTrue(Modifier.isPublic(type.getModifiers()), type.getSimpleName() + " 必须对其它模组可见");
            assertTrue(Modifier.isFinal(type.getModifiers()), type.getSimpleName() + " 是数据载体，不许被继承改写");
        }
        assertNotNull(FragileStoneFormedEvent.class.getConstructor(ServerLevel.class, BlockPos.class, BlockState.class));
        assertNotNull(PullRingPulledEvent.class
                .getConstructor(ServerLevel.class, ServerPlayer.class, BlockPos.class, long.class));
    }

    private static <T> T allocate(Class<T> type) {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            Unsafe unsafe = (Unsafe) field.get(null);
            return type.cast(unsafe.allocateInstance(type));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unsafe 分配失败: " + type, e);
        }
    }
}
