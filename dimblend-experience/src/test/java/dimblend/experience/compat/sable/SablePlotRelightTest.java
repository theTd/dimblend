package dimblend.experience.compat.sable;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * {@link SablePlotRelight} 的契约自检：光照重算必须是「先整段清掉旧 DataLayer、再重建」的两趟，
 * 而不是在旧层上直接 propagate。
 *
 * <p>第一趟（{@code resetChunk}）：{@code setLightCorrect(false)} → {@code setLightEnabled(pos, false)}
 * → {@code retainData(pos, false)} → 逐段 {@code updateSectionStatus(section, true)}；随后调用方
 * {@code drain(engine)}，让 {@code markNewInconsistencies}/{@code swapSectionMap} 把旧层真正驱逐。
 * 第二趟（{@code rebuildChunk}）：{@code initializeLightSources} → 逐段
 * {@code updateSectionStatus(section, hasOnlyAir())} → {@code propagateLightSources} →
 * {@code setLightCorrect(true)}；再 drain 一次，最后才 {@code broadcastLight}。</p>
 *
 * <p>为什么盯顺序：{@code SkyLightEngine#propagateLightSources} 只在 {@code lowestSourceY} 及以上写
 * {@code 15}，<b>从不清理</b>屋顶下面的旧 {@code 15}；{@code updateSectionStatus(section, false)} 对已经
 * 有层的段又是空操作。旧实现只做后者，编译、启动、GameTest 全绿，实机是「实心屋顶下仍然全亮」。</p>
 *
 * <p>不加载 Sable、不启动世界：{@code SablePlotRelight} 直接引用 Sable 与 {@code ServerLevelPlot}，
 * 纯规则单测起不来，因此这里按 {@code SoulspringLampRulesTest} / {@code SableWaterClearTest} 的既有
 * 口径读源码做结构断言。顺序在类型系统里表达不出来，只能这样钉。</p>
 */
class SablePlotRelightTest {

    private static final String SOURCE =
            "src/main/java/dimblend/experience/compat/sable/SablePlotRelight.java";

    /**
     * 两个入口都委托到整 plot 流水线 {@code relightPlot}，保证哪怕是跨区块 plot 上的单点重打光也会
     * 先清空整个 plot 私有引擎的全部已加载区块（把跨区块邻居引用计数归零），再按
     * resetChunk → drain → prepareChunkForPropagation → propagateChunk → drain → broadcastLight
     * 顺序重建并广播。
     */
    @Test
    void bothEntryPointsDelegateToWholePlotResetPreparePropagateDrainSend() throws IOException {
        String source = read(SOURCE);

        assertTrue(methodBody(source, "public static int relight(")
                        .contains("return relightPlot(level, plot, engine);"),
                "relight 必须走整 plot 统一入口 relightPlot");
        assertTrue(methodBody(source, "public static boolean relightChunkAt(")
                        .contains("return relightPlot(target.getLevel(), plot, engine) > 0;"),
                "relightChunkAt 必须委托 relightPlot，避免相邻非空 plot 区块保活旧天光层");

        String body = methodBody(source, "private static int relightPlot(");
        int resetPass = indexOf(body, "resetChunk(engine, chunk)");
        int firstDrain = indexOf(body, "drain(engine)");
        int preparePass = indexOf(body, "prepareChunkForPropagation(engine, chunk)");
        int propagatePass = indexOf(body, "propagateChunk(engine, chunk)");
        int secondDrain = indexOf(body, "drain(engine)", firstDrain + 1);
        int sendPass = indexOf(body, "broadcastLight(level, chunk, engine)");

        assertTrue(resetPass < firstDrain, "第一趟 reset 必须在第一次 drain 之前跑完");
        assertTrue(firstDrain < preparePass, "第一次 drain（驱逐旧层）必须在 prepare 之前");
        assertTrue(preparePass < propagatePass,
                "所有区块的 prepare（重读高度图 + 声明 section）必须先于 propagate，避免跨区块读到旧高度图");
        assertTrue(propagatePass < secondDrain, "propagate 之后必须再 drain 一次，光才可信");
        assertTrue(secondDrain < sendPass, "必须 drain 完再 broadcastLight：否则发出去的是半算完的光");
    }

    /**
     * 第一趟：先停掉 correct 标记，再把整列从「有源列」里摘掉并放弃保留队列数据，最后逐段标空。
     * 顺序错了（比如先标空再 retainData(false)）驱逐就会被 {@code queuedSections} 兜住，旧 15 留下来。
     */
    @Test
    void resetPassDisablesTheColumnAndMarksEverySectionEmptyBeforeTheDrain() throws IOException {
        String body = methodBody(read(SOURCE), "private static void resetChunk(");

        int markUnlit = indexOf(body, "chunk.setLightCorrect(false)");
        int lightEnabled = indexOf(body, "engine.setLightEnabled(pos, false)");
        int retainData = indexOf(body, "engine.retainData(pos, false)");
        int sectionLoop = indexOf(body, "for (int index = 0; index < chunk.getSectionsCount(); index++)");
        int sectionEmpty = indexOf(body,
                "engine.updateSectionStatus(section, true)");

        assertTrue(markUnlit < lightEnabled,
                "setLightCorrect(false) 必须在最前：ServerLevelPlot#correctLight 见到 correct 就直接早退");
        assertTrue(lightEnabled < retainData, "setLightEnabled → retainData 顺序对齐原版 initializeLight");
        assertTrue(retainData < sectionEmpty,
                "retainData(false) 必须先于逐段标空：否则 drain 会把驱逐掉的层留在 queuedSections");
        assertTrue(sectionLoop < sectionEmpty,
                "updateSectionStatus(..., true) 必须对每个 section 跑，不能只处理非空段");
        assertTrue(!body.contains("drain("),
                "drain 必须留在调用方：整段 reset 跑完才允许驱动器把层换掉");
    }

    /** 第二趟：Pass 2a 重读高度图并自下而上声明 section（全零层）；Pass 2b 传播并标回正确。 */
    @Test
    void rebuildPassesPrepareSourcesAndSectionsThenPropagate() throws IOException {
        String source = read(SOURCE);
        String prepare = methodBody(source, "private static void prepareChunkForPropagation(");

        int initializeSources = indexOf(prepare, "chunk.initializeLightSources()");
        int sectionLoop = indexOf(prepare, "for (int index = 0; index < chunk.getSectionsCount(); index++)");
        int sectionStatus = indexOf(prepare,
                "engine.updateSectionStatus(section, chunk.getSection(index).hasOnlyAir())");

        assertTrue(initializeSources < sectionStatus,
                "initializeLightSources 必须先于 updateSectionStatus：ChunkSkyLightSources 要拿新方块重填");
        assertTrue(sectionLoop < sectionStatus,
                "updateSectionStatus 必须自下而上对每个 section 跑（确保新建全零 DataLayer）");
        assertTrue(!prepare.contains("propagateLightSources") && !prepare.contains("drain("),
                "prepare 阶段不能提前传播或 drain");

        String propagate = methodBody(source, "private static void propagateChunk(");
        int propCall = indexOf(propagate, "engine.propagateLightSources(pos)");
        int markLit = indexOf(propagate, "chunk.setLightCorrect(true)");
        assertTrue(propCall < markLit, "propagate 之后才允许把 chunk 标回 light-correct");
        assertTrue(!propagate.contains("drain("), "drain 必须留在调用方：整套 propagate 结束才结算");
    }

    /**
     * 广播必须发给「正在追踪该 plot 区块的玩家」，并且是整段光（{@code null, null} 即全部
     * section 的天空光 + 方块光）；只发单层或只发本地玩家都修不好全黑。
     */
    @Test
    void lightIsBroadcastToEveryTrackingPlayerAsAWholeChunkUpdate() throws IOException {
        String body = methodBody(read(SOURCE), "private static void broadcastLight(");

        assertTrue(body.contains("SubLevelContainer.getContainer(level)"),
                "追踪玩家只能从 plot 容器取（SubLevelContainer#getContainer(Level)）");
        assertTrue(body.contains("container.getPlayersTracking(chunk.getPos())"),
                "必须用 SubLevelContainer#getPlayersTracking(ChunkPos) 取追踪该区块的玩家");
        assertTrue(body.contains("new ClientboundLightUpdatePacket(chunk.getPos(), engine, null, null)"),
                "null,null 才表示所有 section 的天空光与方块光；带掩码只会补一部分");
        assertTrue(body.contains("player.connection.send(packet)"),
                "包必须真的发到玩家的连接上（Sable 自己的 chunk sender 只在 addChunkHolder 发一次）");
        assertTrue(body.contains("player == null || player.connection == null"),
                "断线中的玩家可能没有 connection，必须跳过而不是抛出");
    }

    // —— helpers ——

    private static int indexOf(String haystack, String needle) {
        int index = haystack.indexOf(needle);
        assertTrue(index >= 0, "missing `" + needle + "`");
        return index;
    }

    private static int indexOf(String haystack, String needle, int fromIndex) {
        int index = haystack.indexOf(needle, fromIndex);
        assertTrue(index >= 0, "missing second `" + needle + "`");
        return index;
    }

    /** 取一个方法自己的方法体（按花括号配对，避免被后面的方法干扰）。 */
    private static String methodBody(String source, String signature) {
        int start = indexOf(source, signature);
        int brace = source.indexOf('{', start);
        assertTrue(brace > start, "signature without a body: " + signature);
        int depth = 0;
        for (int i = brace; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(brace, i + 1);
                }
            }
        }
        throw new AssertionError("unbalanced braces after " + signature);
    }

    private static Path resolve(String relative) {
        Path module = Path.of("").toAbsolutePath();
        Path direct = module.resolve(relative);
        if (Files.exists(direct)) {
            return direct;
        }
        return module.resolve("dimblend-experience").resolve(relative);
    }

    private static String read(String relative) throws IOException {
        Path path = resolve(relative);
        assertTrue(Files.exists(path), "missing source " + path);
        return Files.readString(path, StandardCharsets.UTF_8);
    }
}
