package dimblend.experience.compat.food;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.bowls.BowlTestBootstrap;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 沉浸式进食 → 香料猎人（SOL）桥：先快照后结算的顺序契约、结论透传，以及两个 mixin 的注册契约。
 *
 * <p>「事件真的在服务端发出去了」需要 {@code ServerPlayer} 与事件总线，只能在实机 / GameTest 里验；
 * 这里钉的是那条 {@code Finish} 事件<b>能不能拿到吃之前的栈</b>——这正是本 slice 的全部风险点
 * （{@code finishUsingItem} 会先把栈扣掉）。</p>
 */
class ImmersiveEatingSolBridgeTest {

    private static final List<String> MIXIN_FQCN = List.of(
            "compat.food.FinishUsePacketSolMixin",
            "compat.food.CustomUsingPacketSolMixin");

    @BeforeAll
    static void bootstrap() {
        BowlTestBootstrap.initialize();
    }

    @Test
    void runsTheActionFirstAndTheNotifierSecond() {
        ItemStack food = new ItemStack(Items.BREAD, 3);
        ItemStack bowl = new ItemStack(Items.BOWL);
        List<String> order = new ArrayList<>();

        ItemStack result = ImmersiveEatingSolBridge.finishWithNotifier(food, () -> {
            order.add("finish");
            food.shrink(1);
            return bowl;
        }, (before, outcome) -> {
            order.add("notify");
            return outcome;
        });

        assertEquals(List.of("finish", "notify"), order, "必须先结算再通知（通知要读结算结果）");
        assertSame(bowl, result);
        assertEquals(2, food.getCount(), "结算动作跑在原始栈上，不是副本上");
    }

    @Test
    void notifierSeesThePreConsumptionCopyNotTheShrunkStack() {
        ItemStack food = new ItemStack(Items.BREAD, 3);
        ItemStack[] seen = new ItemStack[1];

        ImmersiveEatingSolBridge.finishWithNotifier(food, () -> {
            food.shrink(1);
            return ItemStack.EMPTY;
        }, (before, outcome) -> {
            seen[0] = before;
            return outcome;
        });

        assertEquals(3, seen[0].getCount(), "事件里要的是吃之前的栈，不是已经扣掉一个的栈");
        assertEquals(2, food.getCount());
        assertNotSame(food, seen[0], "必须是副本：事件监听方改它不能动到玩家手上的物品");
    }

    @Test
    void notifierResultIsReturnedVerbatim() {
        ItemStack food = new ItemStack(Items.BREAD, 1);
        ItemStack replacement = new ItemStack(Items.BOWL);

        ItemStack result = ImmersiveEatingSolBridge.finishWithNotifier(
                food, () -> ItemStack.EMPTY, (before, outcome) -> replacement);

        assertSame(replacement, result, "事件的 getResultStack() 就是最终交回去的栈");
    }

    @Test
    void withoutAServerPlayerTheVanillaResultPassesThrough() {
        ItemStack food = new ItemStack(Items.BREAD, 1);
        ItemStack result = ImmersiveEatingSolBridge.finishUsing(food, null, () -> ItemStack.EMPTY);
        assertTrue(result.isEmpty(), "没有 ServerPlayer 就不发事件，原样返回结算结果");
    }

    @Test
    void bothMixinsAreRegisteredInTheCommonList() throws IOException {
        String json = read("src/main/resources/dimblend_experience.mixins.json");
        int listStart = json.indexOf("\"mixins\"");
        assertTrue(listStart >= 0, "mixins.json 缺少 \"mixins\" 列表");
        int listEnd = listEnd(json, listStart);

        for (String fqcn : MIXIN_FQCN) {
            String entry = '"' + fqcn + '"';
            int index = json.indexOf(entry);
            assertTrue(index >= 0, "dimblend_experience.mixins.json 必须登记 " + fqcn + "（否则静默不加载）");
            assertTrue(index > listStart && index < listEnd,
                    fqcn + " 必须落在 \"mixins\" 列表（服务端网络包处理，不是 client）");
        }
    }

    @Test
    void bothMixinsAreGatedOnTheFoodModAndTheTargetBytecode() throws IOException {
        String plugin = read("src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java");
        assertTrue(plugin.contains(".compat.food."), "DimBlendMixinPlugin 必须门控 .compat.food.");
        assertTrue(plugin.contains("isLoaded(\"food\")"), "门控必须认 food 的 modId（不是 jar 名）");
        assertTrue(plugin.contains("classPresent(targetClassName)"),
                "门控必须再查目标类字节码是否存在，版本变了就跳过而不是启动即崩");

        for (String fqcn : MIXIN_FQCN) {
            String source = read("src/main/java/dimblend/experience/mixin/" + fqcn.replace('.', '/') + ".java");
            assertTrue(source.contains("io.github.memorytoame.immersiveeating.neoforge.network.packet."),
                    fqcn + " 必须指向沉浸式进食的包处理类");
            assertTrue(source.contains("Lnet/minecraft/world/item/ItemStack;finishUsingItem"),
                    fqcn + " 必须包 finishUsingItem 这个唯一结算口");
            assertTrue(source.contains("require = 1, allow = 1"),
                    fqcn + " 必须钉死 require/allow = 1（字节码变了要立刻炸，而不是静默失效）");
            assertTrue(source.contains("remap = false"), fqcn + " 目标是第三方类，必须 remap = false");
            assertTrue(source.contains("ImmersiveEatingSolBridge.finishUsing"),
                    fqcn + " 必须走共享桥接（快照 / 只在服务端补发两条口径只有一份实现）");
        }
    }

    private static int listEnd(String json, int listStart) {
        int open = json.indexOf('[', listStart);
        assertTrue(open >= 0, "mixins.json 列表格式异常");
        int depth = 0;
        for (int i = open; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return json.length();
    }

    private static String read(String relativePath) throws IOException {
        Path moduleRoot = Path.of("").toAbsolutePath();
        List<Path> candidates = List.of(
                moduleRoot.resolve(relativePath),
                moduleRoot.resolve("dimblend-experience").resolve(relativePath));
        for (Path candidate : candidates) {
            if (Files.exists(candidate)) {
                return Files.readString(candidate, StandardCharsets.UTF_8);
            }
        }
        throw new IllegalStateException("Could not locate " + relativePath + " from " + moduleRoot);
    }
}
