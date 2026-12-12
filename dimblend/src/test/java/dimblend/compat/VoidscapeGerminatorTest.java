package dimblend.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.TestSourceTree;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import io.netty.buffer.Unpooled;

import org.junit.jupiter.api.Test;

/**
 * 虚空催熟机改造成本、体积、网络与结构契约的自检（用户逐条锁定的口径）。
 *
 * <p>纯逻辑与常量直接调；「mixin 到底注到哪、有没有偷偷回退原版、有没有把客户端类
 * 拖进 common / mixin 包」这类只能看源码的契约走 {@link TestSourceTree} 读源文件，
 * 与 {@code VoidscapeMixinContractTest} 同一套做法。</p>
 */
class VoidscapeGerminatorTest {

    private static final String MIXIN_PATH = "java/dimblend/mixin/voidscape/GerminatorBlockEntityMixin.java";
    private static final String GERMINATOR_PATH = "java/dimblend/compat/VoidscapeGerminator.java";
    private static final String PAYLOAD_PATH = "java/dimblend/compat/GerminatorPulsePayload.java";
    private static final String RENDERER_PATH = "java/dimblend/client/GerminatorOutlineRenderer.java";

    @Test
    void costAndCooldownMatchTheLockedDecisions() {
        assertEquals(10, VoidscapeGerminator.COST_MB, "每次 10 mB 虚空晶液");
        assertEquals(160, VoidscapeGerminator.COOLDOWN_TICKS, "冷却 8 s = 160 tick");
        assertEquals(4, VoidscapeGerminator.RADIUS, "pos +/- 4 的 9x9x9 立方体");
        assertEquals(32.0D, VoidscapeGerminator.PULSE_RADIUS, 0.0D, "绿框与发包半径 32 格");
    }

    /** 整 9x9x9：三轴闭区间 ±4、含中心那格，正好 729 格。 */
    @Test
    void sweptVolumeIsTheWholeNineCubeIncludingTheMachine() {
        int count = 0;
        for (int dx = -5; dx <= 5; dx++) {
            for (int dy = -5; dy <= 5; dy++) {
                for (int dz = -5; dz <= 5; dz++) {
                    if (VoidscapeGerminator.isSwept(dx, dy, dz)) {
                        count++;
                    }
                }
            }
        }
        assertEquals(9 * 9 * 9, count, "9x9x9 全量 = 729（中心那格也算）");
        assertTrue(VoidscapeGerminator.isSwept(0, 0, 0),
                "中心块也在扫描范围内（机器自身 isRandomlyTicking()==false，扫到只会跳过）");
        assertTrue(VoidscapeGerminator.isSwept(4, 4, 4), "角点 (4,4,4) 在范围内");
        assertTrue(VoidscapeGerminator.isSwept(-4, -4, -4), "角点 (-4,-4,-4) 在范围内");
        assertTrue(VoidscapeGerminator.isSwept(4, 0, -4), "单轴边界也要算进去");
        assertTrue(VoidscapeGerminator.isSwept(0, 0, 1), "中心正上方那格当然也在范围内");
        assertFalse(VoidscapeGerminator.isSwept(5, 0, 0), "+X 第 5 格在范围外");
        assertFalse(VoidscapeGerminator.isSwept(0, -5, 0), "-Y 第 5 格在范围外");
        assertFalse(VoidscapeGerminator.isSwept(0, 0, 5), "+Z 第 5 格在范围外");
    }

    /**
     * 冷却必须是精确 160 tick：施加的那一拍写入 160，之后 159 拍递减并等待，第 160 拍从 1 递减到 0
     * 并<b>当拍</b>立即施加。旧实现（写 {@code processTick - 1} 后无条件 return）会多等一拍 = 161。
     */
    @Test
    void cooldownFiresOnTheExactOneHundredSixtiethTick() {
        int processTick = 0;
        List<Integer> fireTicks = new ArrayList<>();
        for (int tick = 0; tick <= 320; tick++) {
            if (processTick > 0) {
                int remaining = VoidscapeGerminator.decrementCooldown(processTick);
                processTick = remaining;
                if (remaining > 0) {
                    continue;
                }
            }
            fireTicks.add(tick);
            processTick = VoidscapeGerminator.COOLDOWN_TICKS;
        }
        assertEquals(List.of(0, 160, 320), fireTicks, "相邻两次施加必须恰好相隔 160 tick");
        assertEquals(159, VoidscapeGerminator.decrementCooldown(160), "施加后第一拍写回 159");
        assertEquals(1, VoidscapeGerminator.decrementCooldown(2), "T=159 那一拍还是 1，仍在等待");
        assertEquals(0, VoidscapeGerminator.decrementCooldown(1), "T=160 那一拍递减到 0 并当拍施加");
        assertEquals(0, VoidscapeGerminator.decrementCooldown(0), "没有冷却时不会倒扣成负数");
    }

    /** 脉冲包只带坐标，且坐标能原样往返（负坐标走 varint 也要对）。 */
    @Test
    void pulsePayloadRoundTripsItsBlockPos() {
        assertEquals("dimblend:germinator_pulse", GerminatorPulsePayload.TYPE.id().toString(),
                "通道 id 必须与注册名一致");
        BlockPos pos = new BlockPos(12, -30, 4000);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        GerminatorPulsePayload.STREAM_CODEC.encode(buffer, new GerminatorPulsePayload(pos));
        GerminatorPulsePayload decoded = GerminatorPulsePayload.STREAM_CODEC.decode(buffer);
        assertEquals(pos, decoded.pos(), "坐标必须原样回到客户端");
        assertEquals(GerminatorPulsePayload.TYPE, decoded.type());
    }

    @Test
    void mixinTakesOverTheWholeTickWithoutAnyStockFallback() throws Exception {
        String source = read(MIXIN_PATH);
        assertTrue(source.contains("@Mixin(targets = \"tamaized.voidscape.block.entity.GerminatorBlockEntity\""),
                "目标必须是 Voidscape 的催熟机方块实体");
        assertTrue(source.contains("remap = false"), "Voidscape 类不走 Mojmap 重映射");
        assertTrue(source.contains("method = \"tick\""), "接手点只能是 tick");
        assertTrue(source.contains("@At(\"HEAD\")"), "HEAD 注入才能整段替换");
        assertTrue(source.contains("cancellable = true"), "不 cancel 就还是原版逻辑");
        assertTrue(source.contains("require = 1"), "目标签名变动必须启动期硬失败");
        assertTrue(source.contains("allow = 1"), "只允许一处匹配，防止重复注入");
        assertTrue(source.contains("ci.cancel()"), "原版 tick 不许再跑");
        assertFalse(source.contains("original.call"), "绝不能留回退到原版 tick 的口子");
        assertTrue(source.contains("VoidscapeBand.run"), "旋转维度的 lane 上下文要保持");
        assertTrue(source.contains("VoidscapeGerminator.tick"), "实现在 compat 类里，mixin 只做接管");
        assertFalse(source.contains("@Shadow("), "mixin 里不声明任何 @Shadow 字段（AGENTS.md）");
        assertFalse(source.contains("dimblend.client"), "common 侧零客户端类");
    }

    @Test
    void serverLogicKeepsTheLockedBehaviour() throws Exception {
        String source = read(GERMINATOR_PATH);
        assertTrue(source.contains("package dimblend.compat;"), "实现在 compat 包，不在 mixin 包");
        assertFalse(source.contains("dimblend.client"), "common 侧零客户端类");
        assertTrue(source.contains("hasNeighborSignal"), "红石信号必须停机");
        assertTrue(source.contains("isRandomlyTicking"), "零过滤：只按随机刻资格筛");
        assertTrue(source.contains("randomTick"), "施加方式就是强制随机刻");
        assertTrue(source.contains("FluidAction.SIMULATE"), "先探底再扣液，液不足一滴不许少");
        assertTrue(source.contains("FluidAction.EXECUTE"), "够 10 mB 才真扣");
        assertTrue(source.contains("isLoaded"), "未加载区块跳过，不拉区块");
        // 冷却：逐拍递减后必须立刻 setChanged() 落盘，0 那拍直接落到施加逻辑（精确 160 拍）。
        assertTrue(source.contains("int remaining = decrementCooldown(processTick);")
                        && source.contains("handles.writeProcessTick(be, remaining);")
                        && source.contains("be.setChanged();"),
                "冷却每拍递减后要 setChanged() 落盘，remaining==0 当拍继续施加");
        assertFalse(source.contains("handles.writeProcessTick(be, processTick - 1);"),
                "旧写法（写 processTick-1 后直接 return、从不落盘）必须消失");
        assertTrue(source.contains("advancementTriggers"), "成就走 Voidscape 自己的触发器");
        assertTrue(source.contains("GERMINATOR_TRIGGER"), "成就 id 逐字对应 Voidscape 注册名");
        assertTrue(source.contains("GenericAdvancementTrigger"), "触发器类型逐字对应");
        assertTrue(source.contains("PacketDistributor.sendToPlayersNear"), "32 格内的玩家才收包");
        assertTrue(source.contains("GerminatorPulsePayload"), "脉冲包坐标即机器坐标");
        assertTrue(source.contains("\"advancementTriggers\"") && source.contains("\"processTick\"")
                && source.contains("\"fluids\""), "反射字段名必须与 javap 逐字一致");
        // 原版的虚空果分支必须彻底不存在：既没有 isInVoidDimension 判定，也没有任何放果/骨粉路径。
        assertFalse(source.contains("isInVoidDimension("), "虚空果分支必须整段废弃");
        assertFalse(source.contains("Bonemeal"), "骨粉分支同样不再存在");
        assertFalse(source.contains("EtherealFruit"), "不再给上方放虚空果");
    }

    /** 绿框：1 s 寿命、32 格裁剪、单 RenderType 单趟绘制（不许共享 BufferBuilder）。 */
    @Test
    void outlineRendererStaysSinglePassAndOneSecond() throws Exception {
        String source = read(RENDERER_PATH);
        assertTrue(source.contains("package dimblend.client;"), "渲染器只能在 client 包");
        assertTrue(source.contains("DURATION_NANOS = 1_000_000_000L"), "绿框保持 1 s");
        assertTrue(source.contains("AFTER_TRANSLUCENT_BLOCKS"), "固定画在半透明方块之后");
        assertTrue(source.contains("NO_DEPTH_TEST"), "被地形挡住的范围边也要看得见");
        assertTrue(source.contains("COLOR_WRITE"), "不写深度，后面还有粒子和天气要按原深度画");
        assertTrue(source.contains("+ VoidscapeGerminator.RADIUS + 1.0D"), "框上界是 pos + 5");
        assertTrue(source.contains("- VoidscapeGerminator.RADIUS"), "框下界是 pos - 4");
        assertTrue(source.contains("setSink"), "包接收器由渲染器自己装");
        assertTrue(source.contains("LoggingOut") && source.contains("LevelEvent.Unload"), "断线与卸载都要清表");
        // 两个 RenderType 抢同一个 BufferBuilder 是已知事故：本类只允许一条管线、一次 endBatch。
        assertEquals(1, occurrences(source, ".getBuffer("), "只许建一条线管线");
        assertEquals(1, occurrences(source, ".endBatch("), "写满就 endBatch，不做第二趟");
    }

    private static String read(String relative) throws IOException {
        return Files.readString(TestSourceTree.mainFile(relative), StandardCharsets.UTF_8);
    }

    private static int occurrences(String haystack, String needle) {
        int count = 0;
        for (int at = haystack.indexOf(needle); at >= 0; at = haystack.indexOf(needle, at + needle.length())) {
            count++;
        }
        return count;
    }

    @Test
    void payloadLivesInCommonSoTheDedicatedServerCanLoadIt() throws Exception {
        String source = read(PAYLOAD_PATH);
        assertTrue(source.contains("package dimblend.compat;"), "包类在 compat，不在 mixin 包");
        assertFalse(source.contains("dimblend.client"), "包类零客户端类型");
        assertTrue(source.contains("playToClient"), "只有服务端发给客户端这一个方向");
    }
}
