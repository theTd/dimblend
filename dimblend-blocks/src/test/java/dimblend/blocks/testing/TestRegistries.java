package dimblend.blocks.testing;

import net.neoforged.neoforge.registries.GameData;

/**
 * 单测里"在 bootstrap 之后构造方块"的那一步准备工作。
 *
 * <p>1.21.1 的 {@code Block} 构造器会向 {@code BuiltInRegistries.BLOCK} 申请一个 intrusive holder，
 * 而 {@code Bootstrap.bootStrap()} 之后注册表是冻结的（直接 new 会抛
 * {@code IllegalStateException: Registry is already frozen}）。单测又必须先 bootstrap 才能拿到
 * {@code Blocks.AIR}/{@code Blocks.WATER} 这些原版对象，所以借用 NeoForge 的
 * {@link GameData#unfreezeData()} 把内置注册表临时解冻一次。</p>
 *
 * <p>解冻只在测试 JVM 内生效，不写盘、不影响正式运行。</p>
 */
public final class TestRegistries {

    private static boolean unfrozen;

    private TestRegistries() {
    }

    public static synchronized void unfreezeBuiltIns() {
        if (!unfrozen) {
            GameData.unfreezeData();
            unfrozen = true;
        }
    }
}
