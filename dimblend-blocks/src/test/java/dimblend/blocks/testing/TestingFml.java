package dimblend.blocks.testing;

import java.lang.reflect.Field;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;

import sun.misc.Unsafe;

/**
 * 单测里的 FML 环境替身。
 *
 * <p>NeoForge 把 {@code EnchantmentHelper.hasTag} 改成了"先问 {@code CommonHooks.resolveLookup}，
 * 拿不到再退回物品自身组件"。{@code resolveLookup} 在服务端为 null 时会读
 * {@code FMLEnvironment.dist.isClient()}，而纯 JUnit 进程里 {@code dist} 是 null，
 * 于是原版 {@code IceBlock#playerDestroy} 直接 NPE——这正是反色对照测试要踩的路径。</p>
 *
 * <p>把 dist 钉成 SERVER 后，{@code resolveLookup} 返回 null，{@code hasTag} 退回读物品组件
 * （空附魔 → false），原版冰就能正常走到"下方有挡块 → 放水"那一支。</p>
 */
public final class TestingFml {

    private TestingFml() {
    }

    public static void forceServerDist() {
        try {
            Field field = FMLEnvironment.class.getDeclaredField("dist");
            field.setAccessible(true);
            try {
                field.set(null, Dist.DEDICATED_SERVER);
            } catch (IllegalAccessException finalField) {
                Unsafe unsafe = theUnsafe();
                Object base = unsafe.staticFieldBase(field);
                long offset = unsafe.staticFieldOffset(field);
                unsafe.putObject(base, offset, Dist.DEDICATED_SERVER);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法设置 FMLEnvironment.dist", e);
        }
    }

    private static Unsafe theUnsafe() throws ReflectiveOperationException {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (Unsafe) field.get(null);
    }
}
