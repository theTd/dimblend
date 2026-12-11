package dimblend.carwash.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.fml.loading.LoadingModList;
import sun.misc.Unsafe;

/**
 * 洗净事件自检：发事件判定、构造器空值护栏、坐标防御性复制。
 * {@link ServerLevel} 与具体方块实体只当不透明身份用 {@link Unsafe} 免构造分配
 * （同 {@code ChassisSprayWashQueueTest} / {@code TrainTubeLifecycleTest}）；
 * 必须先跑 {@link Bootstrap#bootStrap()}，否则 {@code ServerLevel.<clinit>} 会先污染同 JVM 后续测试。
 */
class CarwashCleanedEventTest {

    @BeforeAll
    static void bootstrapRegistries() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void firesOnlyWhenDirtFallsFromDirtyToZero() {
        assertTrue(CarwashCleanedEvent.shouldFire(1, 0), "1 -> 0 是一次洗净");
        assertTrue(CarwashCleanedEvent.shouldFire(511, 0), "511 -> 0 是一次洗净");

        assertFalse(CarwashCleanedEvent.shouldFire(0, 0), "本来就是干净，不算洗净");
        assertFalse(CarwashCleanedEvent.shouldFire(10, 1), "仍有余脏，不算洗净");
        assertFalse(CarwashCleanedEvent.shouldFire(0, 32), "弄脏不能触发");
        assertFalse(CarwashCleanedEvent.shouldFire(-1, 0), "负脏值不是有效的「有脏」");
    }

    @Test
    void gettersReturnConstructorArguments() {
        ServerLevel level = allocate(ServerLevel.class);
        BlockPos pos = new BlockPos(12, 64, -3);
        ChestBlockEntity blockEntity = allocate(ChestBlockEntity.class);

        CarwashCleanedEvent event = new CarwashCleanedEvent(level, pos, blockEntity, true);

        assertSame(level, event.getLevel());
        assertEquals(pos, event.getPos());
        assertSame(blockEntity, event.getBlockEntity());
        assertTrue(event.isCreativeSlab());
        assertFalse(new CarwashCleanedEvent(level, pos, blockEntity, false).isCreativeSlab(),
                "伪装板洗到 0 时 creativeSlab 必须是 false");
    }

    @Test
    void getPosIsAnImmutableCopy() {
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos(3, 70, -9);
        CarwashCleanedEvent event = new CarwashCleanedEvent(allocate(ServerLevel.class), mutable,
                allocate(ChestBlockEntity.class), false);

        mutable.set(0, 0, 0);

        assertEquals(new BlockPos(3, 70, -9), event.getPos(),
                "getPos 必须是不可变副本：事后改可变坐标不能穿透事件");
    }

    @Test
    void constructorRejectsNullLevel() {
        NullPointerException thrown = assertThrows(NullPointerException.class,
                () -> new CarwashCleanedEvent(null, BlockPos.ZERO, allocate(ChestBlockEntity.class), false));

        assertEquals("level", thrown.getMessage());
    }

    @Test
    void constructorRejectsNullPos() {
        NullPointerException thrown = assertThrows(NullPointerException.class,
                () -> new CarwashCleanedEvent(allocate(ServerLevel.class), null,
                        allocate(ChestBlockEntity.class), false));

        assertEquals("pos", thrown.getMessage());
    }

    @Test
    void constructorRejectsNullBlockEntity() {
        NullPointerException thrown = assertThrows(NullPointerException.class,
                () -> new CarwashCleanedEvent(allocate(ServerLevel.class), BlockPos.ZERO, null, false));

        assertEquals("blockEntity", thrown.getMessage());
    }

    /**
     * 免构造分配身份实例（不开世界、不跑构造器）：测试只用引用相等，不读对象状态。
     * {@code BlockEntity} 本身是抽象类，故取具体子类顶上。
     */
    private static <T> T allocate(Class<T> type) {
        try {
            Field theUnsafe = Unsafe.class.getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            return type.cast(((Unsafe) theUnsafe.get(null)).allocateInstance(type));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法为 " + type.getName() + " 分配测试实例", e);
        }
    }
}
