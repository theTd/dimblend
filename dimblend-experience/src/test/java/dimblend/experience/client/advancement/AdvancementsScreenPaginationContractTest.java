package dimblend.experience.client.advancement;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * 静态契约：成就分页修复依赖的两条链路必须保持。
 * <ol>
 *   <li>{@code AdvancementsScreenGuidePaginationMixin} 在 {@code init()V} HEAD（早于
 *       {@code advancements.setListener(this)} 回放根节点）用
 *       {@code advancements.getTree().roots()} 重建布局；增量新根到达时也能重建并同步 {@code maxPages}。</li>
 *   <li>{@code AdvancementTabOrdering.reorderHolders} 只做重排，绝不调用
 *       {@code AdvancementPageLayout.prepare(...)}（否则增量同步的空/部分 roots 会清空全量布局）。</li>
 * </ol>
 */
class AdvancementsScreenPaginationContractTest {

    @Test
    void mixinPreparesLayoutFromLiveTreeRootsAtInitHead() throws IOException {
        String source = stripCommentsAndLiterals(readSource(
                "src/main/java/dimblend/experience/mixin/client/AdvancementsScreenGuidePaginationMixin.java"));

        assertTrue(source.contains("private ClientAdvancements advancements;"),
                "mixin 必须 @Shadow advancements 才能读活体成就树");
        assertTrue(source.contains("@Inject(method = \"init()V\", at = @At(\"HEAD\"), require = 1, allow = 1)"),
                "必须在 init()V HEAD 注入（先于 advancements.setListener(this)）");

        String initBody = methodBody(source, "dimblend$prepareLayoutFromLiveTree");
        assertTrue(initBody.contains("AdvancementTabOrdering.prepareFromTreeRoots(this.advancements.getTree().roots())"),
                "init() HEAD 必须从 this.advancements.getTree().roots() 全量重建布局: " + initBody);

        String createBody = methodBody(source, "dimblend$createWithLogicalPage");
        assertTrue(createBody.contains("AdvancementPageLayout.preparedSlot(rootId) == null"),
                "增量新根（preparedSlot 未命中）必须触发重建");
        assertTrue(createBody.contains("prepareFromTreeRoots(this.advancements.getTree().roots())"),
                "增量新根重建必须基于活体树的全部可见根");
        assertTrue(createBody.contains("maxPages ="), "增量新根重建后必须同步 maxPages");
        assertTrue(createBody.contains("AdvancementPageLayout.syntheticIndex(rootId, index)"),
                "create 包装必须使用合成下标");

        String clearedBody = methodBody(source, "dimblend$clearPreparedOnReset");
        assertTrue(clearedBody.contains("AdvancementPageLayout.clearPrepared()"),
                "整包 reset 清空旧布局，避免重同步误用旧槽位");
    }

    @Test
    void reorderHoldersNeverPreparesOrWipesLayout() throws IOException {
        String source = stripCommentsAndLiterals(readSource(
                "src/main/java/dimblend/experience/client/advancement/AdvancementTabOrdering.java"));
        String body = methodBody(source, "reorderHolders");
        assertFalse(body.contains("prepare("),
                "reorderHolders 不得调用 AdvancementPageLayout.prepare（增量批次会清空全量布局）: " + body);
        assertFalse(body.contains("AdvancementPageLayout."),
                "reorderHolders 只负责重排，不读写布局状态: " + body);
        assertTrue(body.contains("reorder(holders, AdvancementHolder::id)"),
                "reorderHolders 必须仍然重排输入列表");
    }

    private static String readSource(String relativePath) throws IOException {
        Path moduleRoot = Path.of("").toAbsolutePath();
        Path direct = moduleRoot.resolve(relativePath);
        Path resolved = Files.isRegularFile(direct) ? direct : moduleRoot.resolve("dimblend-experience").resolve(relativePath);
        assertTrue(Files.isRegularFile(resolved), "找不到源码文件: " + resolved);
        return Files.readString(resolved, StandardCharsets.UTF_8);
    }

    /** 按大括号配对取出包含 {@code methodName} 的方法体（输入已剥离注释与字符串字面量）。 */
    private static String methodBody(String code, String methodName) {
        int nameIdx = code.indexOf(methodName + "(");
        assertTrue(nameIdx >= 0, "找不到方法: " + methodName);
        int open = code.indexOf('{', nameIdx);
        assertTrue(open >= 0, "找不到方法体起始: " + methodName);
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return code.substring(open, i + 1);
                }
            }
        }
        throw new AssertionError("方法体大括号不配对: " + methodName);
    }

    /** 保留字符串字面量（注解里的 method 字符串要用），只去掉行/块注释。 */
    private static String stripCommentsAndLiterals(String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        int i = 0;
        int n = raw.length();
        while (i < n) {
            char c = raw.charAt(i);
            if (c == '/' && i + 1 < n && raw.charAt(i + 1) == '/') {
                while (i < n && raw.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && raw.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(raw.charAt(i) == '*' && raw.charAt(i + 1) == '/')) {
                    i++;
                }
                i += 2;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }
}