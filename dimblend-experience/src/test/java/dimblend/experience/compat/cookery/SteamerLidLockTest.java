package dimblend.experience.compat.cookery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Lidded-steamer interaction lock: pure rule matrix plus source contracts for the mixin,
 * mixin config, plugin gate, and the steamer tooltip handler.
 */
class SteamerLidLockTest {

    private static final String MIXIN_RELATIVE_PATH =
            "src/main/java/dimblend/experience/mixin/compat/cookery/SteamerBlockLidLockMixin.java";
    private static final String PLUGIN_RELATIVE_PATH =
            "src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java";
    private static final String MIXINS_JSON_RELATIVE_PATH =
            "src/main/resources/dimblend_experience.mixins.json";
    private static final String TOOLTIP_RELATIVE_PATH =
            "src/main/java/dimblend/experience/client/CookwareTooltipHandler.java";

    private static final String USE_ITEM_ON_DESCRIPTOR =
            "useItemOn(Lnet/minecraft/world/item/ItemStack;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/entity/player/Player;"
                    + "Lnet/minecraft/world/InteractionHand;"
                    + "Lnet/minecraft/world/phys/BlockHitResult;)"
                    + "Lnet/minecraft/world/ItemInteractionResult;";

    @Test
    void liddedSteamerAllowsOnlySneakEmptyHandLidToggle() {
        // Sneak + empty hand: vanilla L194-197 toggles HAS_LID off -> must pass through.
        assertEquals(SteamerInteractionRules.Action.PASS_TO_VANILLA,
                SteamerInteractionRules.decide(true, true, true),
                "封盖+潜行空手必须保留原版掀盖逻辑");
        assertFalse(SteamerInteractionRules.blocksInteraction(true, true, true));

        // Empty hand without sneaking: vanilla would call takeFood and pull items out -> blocked.
        assertEquals(SteamerInteractionRules.Action.BLOCK,
                SteamerInteractionRules.decide(true, false, true),
                "封盖+不潜行空手必须阻止 takeFood");
        assertTrue(SteamerInteractionRules.blocksInteraction(true, false, true));
    }

    @Test
    void liddedSteamerBlocksFoodAndItemInteractions() {
        // Food / generic item / steamer item all arrive as handEmpty=false.
        assertEquals(SteamerInteractionRules.Action.BLOCK,
                SteamerInteractionRules.decide(true, false, false),
                "封盖+手持食物/物品必须阻止 placeFood 与默认放置");
        assertEquals(SteamerInteractionRules.Action.BLOCK,
                SteamerInteractionRules.decide(true, true, false),
                "封盖+潜行手持物品同样不得误放/误取");

        // Full lidded matrix: exactly one combination passes.
        for (boolean sneaking : new boolean[] {false, true}) {
            for (boolean handEmpty : new boolean[] {false, true}) {
                SteamerInteractionRules.Action expected = (sneaking && handEmpty)
                        ? SteamerInteractionRules.Action.PASS_TO_VANILLA
                        : SteamerInteractionRules.Action.BLOCK;
                assertEquals(expected, SteamerInteractionRules.decide(true, sneaking, handEmpty),
                        "lidded sneaking=" + sneaking + " handEmpty=" + handEmpty);
            }
        }
    }

    @Test
    void unliddedSteamerPassesEveryCombinationToVanilla() {
        // Place food, take food, stack steamers, dismantle steamer and close lid all stay vanilla.
        for (boolean sneaking : new boolean[] {false, true}) {
            for (boolean handEmpty : new boolean[] {false, true}) {
                assertEquals(SteamerInteractionRules.Action.PASS_TO_VANILLA,
                        SteamerInteractionRules.decide(false, sneaking, handEmpty),
                        "unlidded sneaking=" + sneaking + " handEmpty=" + handEmpty);
                assertFalse(SteamerInteractionRules.blocksInteraction(false, sneaking, handEmpty),
                        "未封盖不得拦截任何交互");
            }
        }
    }

    @Test
    void hasLidPropertyNameMatchesCookeryBlockState() {
        assertEquals("has_lid", SteamerInteractionRules.HAS_LID_PROPERTY);
    }

    @Test
    void mixinCarriesPseudoTargetAndStrictInjectionContract() throws IOException {
        String stripped = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(MIXIN_RELATIVE_PATH));

        assertTrue(stripped.contains("@Pseudo"), "Mixin 必须带 @Pseudo");
        assertTrue(stripped.contains(
                        "@Mixin(targets = \"com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.SteamerBlock\", remap = false)"),
                "必须按 targets + remap = false 指向 SteamerBlock");
        assertTrue(stripped.contains(USE_ITEM_ON_DESCRIPTOR),
                "注入点必须是实装 SteamerBlock.useItemOn 完整描述符");
        assertTrue(stripped.contains("at = @At(\"HEAD\"), cancellable = true, require = 1, allow = 1"),
                "HEAD 注入必须 cancellable=true 且 require=1, allow=1");
        String compact = stripped.replaceAll("\\s+", " ")
                .replace("( ", "(")
                .replace(" ,", ",")
                .replace(" )", ")");
        assertTrue(compact.contains(
                        "private void dimblend$lockLiddedSteamerInteraction(ItemStack stack, BlockState state, "
                                + "Level level, BlockPos pos, Player player, InteractionHand hand, "
                                + "BlockHitResult hitResult, CallbackInfoReturnable<ItemInteractionResult> cir)"),
                "handler 必须是 private 实例方法并带完整目标参数 + CallbackInfoReturnable");
        assertTrue(compact.contains("SteamerInteractionRules.decide("),
                "拦截判定必须委托 SteamerInteractionRules");
        assertTrue(compact.contains("cir.setReturnValue(ItemInteractionResult.CONSUME);"),
                "阻止时必须返回 CONSUME（consumesAction=true，阻止原版继续走 ItemStack#useOn）");
        assertFalse(stripped.contains("ItemInteractionResult.FAIL"),
                "不能返回 FAIL：ServerPlayerGameMode 在 FAIL 后仍会调用 ItemStack#useOn 误放/误吃手持物");
        assertFalse(stripped.contains("ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION"),
                "阻止时不得回退到默认方块/物品交互");
        assertFalse(stripped.contains("import com.github.ysbbbbbb"),
                "Mixin 不得直接 import cookery 类，保持 cookery 缺席时类加载安全");
        assertFalse(stripped.contains("public void dimblend$"),
                "Mixin handler 不得为 public");

        assertEquals(List.of(),
                MixinSourceContractSupport.findInjectCallbackProblems(stripped),
                "@Inject handler 必须带尾部 CallbackInfoReturnable");
    }

    @Test
    void mixinIsRegisteredInCommonMixinsJsonOnly() throws IOException {
        String raw = MixinSourceContractSupport.readSource(MIXINS_JSON_RELATIVE_PATH);
        JsonObject root = JsonParser.parseString(raw).getAsJsonObject();

        List<String> commonMixins = stringArray(root.getAsJsonArray("mixins"));
        assertTrue(commonMixins.contains("compat.cookery.SteamerBlockLidLockMixin"),
                "SteamerBlockLidLockMixin 必须注册在 mixins 段");
        List<String> clientMixins = stringArray(root.getAsJsonArray("client"));
        assertFalse(clientMixins.contains("compat.cookery.SteamerBlockLidLockMixin"),
                "SteamerBlockLidLockMixin 是服务端也需要的行为锁，不能只放 client 段");
    }

    @Test
    void mixinIsGatedByCookeryPresenceAndTargetClassInPlugin() throws IOException {
        String stripped = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(PLUGIN_RELATIVE_PATH));
        String compact = stripped.replaceAll("\\s+", " ");
        String expectedGate = "if (mixinClassName.endsWith(\".compat.cookery.SteamerBlockLidLockMixin\")) { "
                + "return isLoaded(\"kaleidoscope_cookery\") "
                + "&& classPresent(\"com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.SteamerBlock\"); }";
        assertTrue(compact.contains(expectedGate),
                "DimBlendMixinPlugin 必须按 kaleidoscope_cookery 在场 + SteamerBlock 字节码存在性门控");
        int specificGate = compact.indexOf(".compat.cookery.SteamerBlockLidLockMixin");
        int fallbackGate = compact.indexOf("if (mixinClassName.contains(\".compat.cookery.\"))");
        assertTrue(specificGate >= 0 && fallbackGate > specificGate,
                "专门的 SteamerBlockLidLockMixin 门控必须排在 .compat.cookery. 兜底之前");
    }

    @Test
    void tooltipHandlerIsClientOnlyEventSubscriberWithSteamerDescription() throws IOException {
        String stripped = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(TOOLTIP_RELATIVE_PATH));

        assertTrue(stripped.contains("package dimblend.experience.client;"));
        assertTrue(stripped.contains("@EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT)"),
                "必须挂 @EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT)");
        assertTrue(stripped.contains("@SubscribeEvent"),
                "§8.86：@EventBusSubscriber 客户端类必须至少含 1 个 @SubscribeEvent");
        assertTrue(stripped.contains("public static void onItemTooltip(ItemTooltipEvent event)"),
                "必须监听 ItemTooltipEvent");
        assertTrue(stripped.contains("\"kaleidoscope_cookery\""),
                "必须按注册名精确匹配 kaleidoscope_cookery 命名空间");
        assertTrue(stripped.contains("\"steamer\""),
                "必须精确匹配 steamer 物品 id");
        assertTrue(stripped.contains("Component.translatableWithFallback("),
                "描述行使用 translatableWithFallback，无需改 lang 文件即可立即生效");
        assertTrue(stripped.contains("\"篝火+汤锅+水 点火加燃料开蒸\""),
                "回退文案必须逐字为 篝火+汤锅+水 点火加燃料开蒸");
        assertTrue(stripped.contains("ChatFormatting.GRAY"),
                "描述行必须为灰色（ChatFormatting.GRAY）");
        assertTrue(stripped.contains("event.getToolTip().add("),
                "必须追加到原有 tooltip 而不是覆盖原版提示");
    }

    private static List<String> stringArray(JsonArray array) {
        assertNotNull(array, "mixin json 缺少必要数组");
        List<String> out = new ArrayList<>();
        for (JsonElement element : array) {
            out.add(element.getAsString());
        }
        return out;
    }
}