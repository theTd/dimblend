package dimblend.experience.compat.sable;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import net.minecraft.resources.ResourceLocation;

import org.junit.jupiter.api.Test;

/**
 * 「载具上不许放的地面机器」名单的自检：虚空催熟机必须在内（2026-12-12 用户口径
 * 「不能放置于列车上」），既有四条不许被顺手删掉，名单也不能膨胀成「所有虚空方块」。
 *
 * <p>只碰 {@link SablePlacementBanRules#BANNED_ON_SUBLEVEL} 与纯判定
 * {@link SablePlacementBanRules#isBannedBlock(ResourceLocation)}：不加载 Sable、
 * 不需要启动 Minecraft。</p>
 */
class SablePlacementBanRulesTest {

    private static final ResourceLocation GERMINATOR =
            ResourceLocation.fromNamespaceAndPath("voidscape", "machine_germinator");

    @Test
    void germinatorIsBannedOnSableSubLevels() {
        assertTrue(SablePlacementBanRules.BANNED_ON_SUBLEVEL.contains(GERMINATOR),
                "voidscape:machine_germinator 必须进禁令名单");
        assertTrue(SablePlacementBanRules.isBannedBlock(GERMINATOR), "催熟机必须判为禁放方块");
    }

    @Test
    void existingGroundMachinesStayBanned() {
        Set<ResourceLocation> banned = SablePlacementBanRules.BANNED_ON_SUBLEVEL;
        assertTrue(banned.contains(ResourceLocation.fromNamespaceAndPath("eternal_starlight", "crystalborn_catalyst")));
        assertTrue(banned.contains(ResourceLocation.fromNamespaceAndPath("create", "windmill_bearing")));
        assertTrue(banned.contains(ResourceLocation.fromNamespaceAndPath("create", "water_wheel")));
        assertTrue(banned.contains(ResourceLocation.fromNamespaceAndPath("create", "large_water_wheel")));
        assertTrue(banned.size() >= 5, "四条既有 + 催熟机，名单只增不减");
    }

    @Test
    void unrelatedBlocksStayPlaceable() {
        assertFalse(SablePlacementBanRules.isBannedBlock(ResourceLocation.withDefaultNamespace("stone")),
                "普通方块不能被误伤");
        assertFalse(SablePlacementBanRules.isBannedBlock(
                ResourceLocation.fromNamespaceAndPath("voidscape", "machine_liquifier")),
                "禁令按方块 id 逐条列，不能按命名空间整片封杀");
        assertFalse(SablePlacementBanRules.isBannedBlock(null), "null 一律放行，绝不 NPE");
    }

    /** 名单没有消费者就等于没写：放置拦截 mixin 必须仍在配置里注册。 */
    @Test
    void placementBanMixinStaysRegistered() throws IOException {
        try (InputStream in = SablePlacementBanRulesTest.class
                .getResourceAsStream("/dimblend_experience.mixins.json")) {
            assertNotNull(in, "缺少 dimblend_experience.mixins.json");
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(text.contains("\"compat.sable.CreateGeneratorPlacementBanMixin\""),
                    "放置禁令的 mixin 必须留在 mixins.json 的 mixins 数组里");
        }
    }

    /** 空守卫：拿不到 level / pos 时只能放行，不能抛异常把放置流程打断。 */
    @Test
    void missingContextNeverBlocks() {
        assertFalse(SablePlacementBanRules.shouldBlockPlacement(GERMINATOR, null, null),
                "null level 必须放行");
    }
}
