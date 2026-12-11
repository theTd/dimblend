package dimblend.experience.compat.cookery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.bowls.BowlTestBootstrap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 黏液球点火：判定只认黏液球 + 监听器注册/分发 + 客户端玩家（非 {@code ServerPlayer}）不触发。
 *
 * <p>「创造模式不扣物品、生存扣 1 个」在 {@code CookeryStoveLighterMixin} 的 {@code shrink} 包装里，
 * 单测没有 {@code Player} 夹具，只能实机或 GameTest 验。</p>
 */
class StoveSlimeIgnitionTest {

    @BeforeAll
    static void bootstrap() {
        BowlTestBootstrap.initialize();
    }

    @Test
    void onlySlimeBallsCountAsIgniter() {
        assertTrue(StoveSlimeIgnition.isSlimeIgniter(new ItemStack(Items.SLIME_BALL)));
        assertTrue(StoveSlimeIgnition.isSlimeIgniter(new ItemStack(Items.SLIME_BALL, 16)), "整组也认");
        assertFalse(StoveSlimeIgnition.isSlimeIgniter(new ItemStack(Items.FIRE_CHARGE)), "火焰弹走厨房原有分支");
        assertFalse(StoveSlimeIgnition.isSlimeIgniter(new ItemStack(Items.FLINT_AND_STEEL)));
        assertFalse(StoveSlimeIgnition.isSlimeIgniter(ItemStack.EMPTY));
        assertFalse(StoveSlimeIgnition.isSlimeIgniter(null), "null 不得抛 NPE");
    }

    @Test
    void everyRegisteredListenerHearsEachIgnitionOnce() {
        AtomicInteger first = new AtomicInteger();
        AtomicInteger second = new AtomicInteger();
        StoveSlimeIgnition.registerIgniteListener(player -> first.incrementAndGet());
        StoveSlimeIgnition.registerIgniteListener(player -> second.incrementAndGet());

        int firstBefore = first.get();
        int secondBefore = second.get();
        // 普通 JUnit 里没有 ServerPlayer 夹具（要 MinecraftServer + 连接 + 维度），
        // notifyIgnited 这个包级接缝就是用来证明「注册了就一定会被叫到」的。
        StoveSlimeIgnition.notifyIgnited(null);

        assertEquals(firstBefore + 1, first.get());
        assertEquals(secondBefore + 1, second.get());
    }

    @Test
    void clientSidePlayersNeverReachTheListeners() {
        AtomicInteger seen = new AtomicInteger();
        StoveSlimeIgnition.registerIgniteListener(player -> seen.incrementAndGet());

        int before = seen.get();
        StoveSlimeIgnition.onSlimeIgnited(null);
        assertEquals(before, seen.get(), "非 ServerPlayer（含 null）一律不分发");
    }

    @Test
    void ignoresNullListeners() {
        StoveSlimeIgnition.registerIgniteListener(null);
        StoveSlimeIgnition.notifyIgnited(null);
    }
}
