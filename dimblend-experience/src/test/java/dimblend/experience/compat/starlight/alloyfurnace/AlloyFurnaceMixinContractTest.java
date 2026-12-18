package dimblend.experience.compat.starlight.alloyfurnace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Static Mixin / wiring / resource contract for the Eternal Starlight alloy furnace auto mode.
 *
 * <p>Headless JUnit never applies Mixins, so these checks stand in for apply-time failures:
 * registration lists (common vs client), {@code DimBlendMixinPlugin} gating order, injector
 * callback / cancellable / remap hygiene, private-only static members, language keys and
 * {@code mod_version}.</p>
 */
class AlloyFurnaceMixinContractTest {

    private static final String BLOCK_ENTITY_MIXIN =
            "src/main/java/dimblend/experience/mixin/compat/starlight/alloyfurnace/AlloyFurnaceBlockEntityMixin.java";
    private static final String MENU_MIXIN =
            "src/main/java/dimblend/experience/mixin/compat/starlight/alloyfurnace/AlloyFurnaceMenuMixin.java";
    private static final String SCREEN_MIXIN =
            "src/main/java/dimblend/experience/mixin/compat/starlight/alloyfurnace/AlloyFurnaceScreenMixin.java";
    private static final String PLUGIN_SOURCE =
            "src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java";
    private static final List<String> ALL_MIXINS = List.of(BLOCK_ENTITY_MIXIN, MENU_MIXIN, SCREEN_MIXIN);

    private static final Pattern CLIENT_IMPORT = Pattern.compile(
            "(?m)^\\s*import\\s+(?:static\\s+)?(?:dimblend\\.experience\\.client\\.|"
                    + "(?:net\\.minecraft|net\\.neoforged\\.neoforge)\\.client\\.|"
                    + "dimblend\\.experience\\.compat\\.starlight\\.alloyfurnace\\.client\\.)");
    private static final Pattern CJK = Pattern.compile("[\\u4e00-\\u9fff]");
    private static final Pattern VERSION = Pattern.compile("(?m)^mod_version=(\\S+)\\s*$");

    // ------------------------------------------------------------------ registration

    @Test
    void alloyFurnaceMixinsAreRegisteredUnderCorrectLists() throws IOException {
        JsonObject json = mixinsJson();
        assertEquals("dimblend.experience.mixin", json.get("package").getAsString());
        List<String> common = strings(json.getAsJsonArray("mixins"));
        List<String> client = strings(json.getAsJsonArray("client"));

        assertTrue(common.contains("compat.starlight.alloyfurnace.AlloyFurnaceBlockEntityMixin"));
        assertTrue(common.contains("compat.starlight.alloyfurnace.AlloyFurnaceMenuMixin"));
        assertFalse(common.contains("compat.starlight.alloyfurnace.AlloyFurnaceScreenMixin"),
                "screen mixin must stay in the client-only list");
        assertTrue(client.contains("compat.starlight.alloyfurnace.AlloyFurnaceScreenMixin"));
        assertEquals(1, client.stream()
                .filter(e -> e.equals("compat.starlight.alloyfurnace.AlloyFurnaceScreenMixin")).count());
    }

    @Test
    void commonAlloyFurnaceMixinsDoNotImportClientCode() throws IOException {
        for (String path : List.of(BLOCK_ENTITY_MIXIN, MENU_MIXIN)) {
            String source = MixinSourceContractSupport.readSource(path);
            assertFalse(CLIENT_IMPORT.matcher(source).find(),
                    path + " must not import client classes / targets");
            assertFalse(source.contains("alloyfurnace.client."),
                    path + " must not touch client package");
        }
    }

    // ------------------------------------------------------------------ plugin gating

    @Test
    void pluginGatesAlloyFurnaceMixinsBeforeStarlightCatchAll() throws IOException {
        String source = MixinSourceContractSupport.readSource(PLUGIN_SOURCE);
        int gate = source.indexOf("mixinClassName.contains(\".compat.starlight.alloyfurnace.\")");
        assertTrue(gate >= 0, "DimBlendMixinPlugin must have an explicit alloyfurnace gate");
        int fallback = source.indexOf("mixinClassName.contains(\".compat.starlight.\")");
        assertTrue(fallback >= 0, "DimBlendMixinPlugin must still have the starlight catch-all");
        assertTrue(gate < fallback, "alloyfurnace gate must precede the .compat.starlight. catch-all");

        int nextBranch = source.indexOf("CrystalbornCatalystPlacementMixin", gate);
        assertTrue(nextBranch > gate, "expected the next starlight branch after the alloyfurnace gate");
        String region = source.substring(gate, nextBranch);
        for (String name : List.of("AlloyFurnaceBlockEntityMixin", "AlloyFurnaceMenuMixin",
                "AlloyFurnaceScreenMixin")) {
            assertTrue(region.contains("." + name + "\")"), "gate missing " + name);
        }
        for (String target : List.of(
                "cn.leolezury.eternalstarlight.common.block.entity.AlloyFurnaceBlockEntity",
                "cn.leolezury.eternalstarlight.common.block.AlloyFurnaceBlock",
                "cn.leolezury.eternalstarlight.common.item.menu.AlloyFurnaceMenu",
                "cn.leolezury.eternalstarlight.common.client.gui.screen.AlloyFurnaceScreen")) {
            assertTrue(region.contains("classPresent(\"" + target + "\")"), "gate missing classPresent " + target);
        }
        assertEquals(3, countOccurrences(region, "isLoaded(\"eternal_starlight\")"),
                "each alloyfurnace mixin branch must check eternal_starlight");
    }

    // ------------------------------------------------------------------ mixin hygiene

    @Test
    void everyInjectHandlerDeclaresTrailingCallbackInfo() throws IOException {
        for (String path : ALL_MIXINS) {
            String stripped = MixinSourceContractSupport.stripComments(
                    MixinSourceContractSupport.readSource(path));
            List<String> problems = MixinSourceContractSupport.findInjectCallbackProblems(stripped);
            assertEquals(List.of(), problems, path + " has @Inject handlers without CallbackInfo");
        }
    }

    @Test
    void everyInjectorIsRemapFalseAndHasNoPublicHandler() throws IOException {
        for (String path : ALL_MIXINS) {
            String source = MixinSourceContractSupport.readSource(path);
            String stripped = MixinSourceContractSupport.stripComments(source);
            List<String> annotations = annotationBlocks(stripped, List.of("@Inject", "@Redirect"));
            assertFalse(annotations.isEmpty(), path + " should declare injectors");
            for (String annotation : annotations) {
                assertTrue(annotation.contains("remap = false"),
                        path + " injector must pin remap = false: " + annotation);
            }
            for (String handler : handlerDeclarations(stripped)) {
                assertFalse(handler.contains("public"),
                        path + " must not declare public injector handler: " + handler);
                assertFalse(handler.contains("protected"),
                        path + " must not declare protected injector handler: " + handler);
            }
        }
    }

    @Test
    void everyControlFlowInjectIsCancellable() throws IOException {
        for (String path : ALL_MIXINS) {
            String stripped = MixinSourceContractSupport.stripComments(
                    MixinSourceContractSupport.readSource(path));
            int cursor = 0;
            while (true) {
                int start = stripped.indexOf("@Inject", cursor);
                if (start < 0) {
                    break;
                }
                int after = start + "@Inject".length();
                if (after < stripped.length()
                        && Character.isJavaIdentifierPart(stripped.charAt(after))) {
                    cursor = after;
                    continue;
                }
                int paren = stripped.indexOf('(', after);
                assertTrue(paren > 0, path + ": malformed @Inject");
                int annotationEnd = MixinSourceContractSupport.matching(stripped, paren, '(', ')');
                String annotation = stripped.substring(start, annotationEnd + 1);
                int bodyOpen = stripped.indexOf('{', annotationEnd);
                assertTrue(bodyOpen > 0, path + ": @Inject without method body");
                int bodyClose = MixinSourceContractSupport.matching(stripped, bodyOpen, '{', '}');
                String body = stripped.substring(bodyOpen, bodyClose + 1);
                boolean mutatesControlFlow = body.contains("setReturnValue") || body.contains("cancel(");
                if (mutatesControlFlow) {
                    assertTrue(annotation.contains("cancellable = true"),
                            path + ": control-flow @Inject must declare cancellable = true:\n" + annotation);
                }
                cursor = bodyClose + 1;
            }
        }
    }

    @Test
    void mixinAnnotationsTargetEsClassesWithRemapFalse() throws IOException {
        assertMixinTarget(BLOCK_ENTITY_MIXIN, "AlloyFurnaceBlockEntity.class");
        assertMixinTarget(MENU_MIXIN, "AlloyFurnaceMenu.class");
        assertMixinTarget(SCREEN_MIXIN, "AlloyFurnaceScreen.class");
    }

    @Test
    void mixinClassesDeclareNoNonPrivateStaticMembers() throws IOException {
        for (String path : ALL_MIXINS) {
            String stripped = MixinSourceContractSupport.stripComments(
                    MixinSourceContractSupport.readSource(path));
            String[] lines = stripped.split("\\R", -1);
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                if (!Pattern.compile("\\bstatic\\b").matcher(line).find()) {
                    continue;
                }
                if (line.trim().startsWith("import ")) {
                    continue;
                }
                assertTrue(Pattern.compile("\\bprivate\\s+static\\b").matcher(line).find()
                                || Pattern.compile("\\bprivate\\s+(?:final\\s+)?static\\b").matcher(line).find(),
                        path + ":" + (i + 1) + " declares non-private static member: " + line.trim());
            }
        }
    }

    @Test
    void blockEntityTickCallbacksGuardClientSide() throws IOException {
        String stripped = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(BLOCK_ENTITY_MIXIN));
        for (String method : List.of("dimblend$onTickHead", "dimblend$onTickReturn")) {
            String body = methodBody(stripped, method);
            String compact = body.replaceAll("\\s+", " ");
            assertTrue(compact.contains("if (level.isClientSide) { return; }"),
                    method + " must return early on the client side: " + compact);
        }
        String source = MixinSourceContractSupport.readSource(BLOCK_ENTITY_MIXIN);
        assertEquals(3, countOccurrences(
                MixinSourceContractSupport.stripComments(source), "ordinal = "),
                "tick must redirect exactly the three canBurn() calls (ordinals 0, 1, 2)");
        for (int ordinal = 0; ordinal <= 2; ordinal++) {
            assertTrue(source.contains("ordinal = " + ordinal), "missing canBurn redirect ordinal " + ordinal);
        }
    }

    @Test
    void screenMixinInjectsBeforeEsRenderTooltipAndOverridesTitleSafely() throws IOException {
        String stripped = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(SCREEN_MIXIN));
        assertTrue(stripped.contains("AlloyFurnaceScreen;renderTooltip(Lnet/minecraft/client/gui/GuiGraphics;II)V"),
                "ghost tooltip injection must target ES renderTooltip before vanilla tooltips");
        assertTrue(stripped.contains("shift = At.Shift.BEFORE"), "ghost tooltip must render before ES tooltips");
        assertTrue(stripped.contains("implements AlloyFurnaceAutoScreenAccess"));
        // B1: title 字段声明在祖父类 Screen 上，@Shadow 只解析目标类自身成员会触发 InvalidMixinException；
        // 必须改成覆写 getTitle() / renderLabels() 的安全写法，并彻底禁止再 @Shadow/@Mutable 它。
        assertFalse(stripped.contains("@Shadow"), "screen mixin must not @Shadow superclass members (title lives on Screen)");
        assertFalse(stripped.contains("@Mutable"), "screen mixin must not @Mutable shadow title");
        assertFalse(stripped.contains("dimblend$baseTitle"), "screen mixin must not cache a mutable base title");
        assertFalse(Pattern.compile("\\bComponent\\s+title\\s*;").matcher(stripped).find(),
                "screen mixin must not redeclare a title field");
        assertTrue(stripped.contains("public Component getTitle()"), "must override getTitle()");
        assertTrue(stripped.contains("return super.getTitle();"), "getTitle() must fall back to super.getTitle()");
        assertTrue(stripped.contains("Component.translatable(AlloyFurnaceAutoRules.TITLE_KEY)"),
                "getTitle() must switch to the auto title when auto mode is synced");
        assertTrue(stripped.contains("protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY)"),
                "must override renderLabels(GuiGraphics, int, int)");
        assertTrue(stripped.contains(
                        "guiGraphics.drawString(this.font, this.getTitle(), this.titleLabelX, this.titleLabelY, 0x404040, false)"),
                "renderLabels must draw this.getTitle() at the title label position");
        assertTrue(stripped.contains(
                        "guiGraphics.drawString(this.font, this.playerInventoryTitle, this.inventoryLabelX, this.inventoryLabelY,"),
                "renderLabels must draw playerInventoryTitle at the inventory label position");
    }

    @Test
    void canPlaceItemThroughFaceInjectorAllowsAllThreeReturns() throws IOException {
        String stripped = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(BLOCK_ENTITY_MIXIN));
        int method = stripped.indexOf(
                "canPlaceItemThroughFace(ILnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Direction;)Z\"");
        assertTrue(method > 0, "canPlaceItemThroughFace injector not found");
        int annotationStart = stripped.lastIndexOf("@Inject", method);
        assertTrue(annotationStart >= 0, "missing @Inject annotation for canPlaceItemThroughFace");
        int paren = stripped.indexOf('(', annotationStart);
        int annotationEnd = MixinSourceContractSupport.matching(stripped, paren, '(', ')');
        String annotation = stripped.substring(annotationStart, annotationEnd + 1);
        assertTrue(annotation.contains("at = @At(\"RETURN\")"), annotation);
        assertTrue(annotation.contains("cancellable = true"), annotation);
        // B2: ES canPlaceItemThroughFace 有 3 个 ireturn，require/allow 必须钉死 3/3。
        assertTrue(annotation.contains("require = 3"), "B2: require must be 3 for the 3-return canPlaceItemThroughFace: " + annotation);
        assertTrue(annotation.contains("allow = 3"), "B2: allow must be 3 for the 3-return canPlaceItemThroughFace: " + annotation);
        assertFalse(annotation.contains("require = 1"), annotation);
        assertFalse(annotation.contains("allow = 1"), annotation);
    }

    @Test
    void commonFacingLookupsTolerateMissingFacingProperty() throws IOException {
        String blockEntity = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(BLOCK_ENTITY_MIXIN));
        String itemHandler = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/starlight/alloyfurnace/AlloyFurnaceItemHandler.java");
        for (String source : List.of(blockEntity, itemHandler)) {
            assertFalse(source.contains("getValue(AlloyFurnaceBlock.FACING)"),
                    "NB-4: FACING must be read with getOptionalValue");
            assertFalse(source.contains("getValue(cn.leolezury.eternalstarlight.common.block.AlloyFurnaceBlock.FACING)"),
                    "NB-4: FACING must be read with getOptionalValue");
            assertTrue(source.contains("getOptionalValue("), "NB-4: missing getOptionalValue lookup");
            assertTrue(source.contains(".orElse(null)"), "NB-4: missing orElse(null) fallback");
        }
    }

    @Test
    void menuQuickMoveAndClientHooksUseSharedAutoModeResolver() throws IOException {
        String menu = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(MENU_MIXIN));
        assertTrue(menu.contains("AlloyFurnaceAutoService.shouldBlockQuickMove(this.containerId, furnace, index)"),
                "B4: quickMoveStack must resolve auto mode through the shared client-aware service helper");
        assertFalse(menu.contains("furnace != null && furnace.dimblend$isAutoMode()"),
                "B4: quickMoveStack must not gate on a non-null server furnace only");

        String client = MixinSourceContractSupport.stripComments(MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/client/DimBlendClient.java"));
        int clientGate = client.indexOf("if (net.neoforged.fml.ModList.get().isLoaded(\"eternal_starlight\"))");
        int install = client.indexOf("AlloyFurnaceAutoService.installClientHooks(");
        assertTrue(clientGate >= 0 && install > clientGate && install - clientGate < 1200,
                "B4: client hooks must be installed inside the eternal_starlight gate");
        assertTrue(client.contains("AlloyFurnaceAutoClient::autoMode"));
        assertTrue(client.contains("AlloyFurnaceAutoClient::setFilterLocal"));
    }

    // ------------------------------------------------------------------ entry points / resources

    @Test
    void commonAndClientEntrypointsGateOnEternalStarlight() throws IOException {
        String common = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/DimBlend.java");
        assertTrue(common.contains("if (ModList.get().isLoaded(\"eternal_starlight\"))"));
        assertTrue(common.contains("AlloyFurnaceAutoPayloads.register(modEventBus)"));
        int gate = common.indexOf("isLoaded(\"eternal_starlight\")");
        int call = common.indexOf("AlloyFurnaceAutoPayloads.register(modEventBus)");
        assertTrue(gate >= 0 && call > gate && call - gate < 600,
                "payload/capability registration must live inside the ES gate");

        String client = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/client/DimBlendClient.java");
        assertTrue(client.contains("AlloyFurnaceAutoPayloads.SYNC_RECEIVER"));
        assertTrue(client.contains("AlloyFurnaceAutoClient::accept"));
        assertTrue(client.contains("AlloyFurnaceAutoOverlay::register"));
        assertTrue(client.contains("AlloyFurnaceAutoClient.reset()"));
        int clientGate = client.indexOf("if (net.neoforged.fml.ModList.get().isLoaded(\"eternal_starlight\"))");
        assertTrue(clientGate >= 0, "client hook must be gated on eternal_starlight");
        assertTrue(client.indexOf("AlloyFurnaceAutoPayloads.SYNC_RECEIVER") > clientGate);
    }

    @Test
    void langKeysExistInAllThreeLocalesWithCleanEnglish() throws IOException {
        List<String> keys = List.of(
                AlloyFurnaceAutoRules.TITLE_KEY,
                AlloyFurnaceAutoRules.GUI_BUTTON_LINE1_KEY,
                AlloyFurnaceAutoRules.GUI_BUTTON_LINE2_KEY,
                AlloyFurnaceAutoRules.GUI_BUTTON_TOOLTIP_KEY,
                AlloyFurnaceAutoRules.GUI_GHOST_TOOLTIP_KEY);
        JsonObject zhCn = lang("zh_cn");
        JsonObject zhTw = lang("zh_tw");
        JsonObject enUs = lang("en_us");
        for (String key : keys) {
            for (JsonObject locale : List.of(zhCn, zhTw, enUs)) {
                assertTrue(locale.has(key), "missing lang key " + key);
                assertNotNull(locale.get(key).getAsString(), "null lang value for " + key);
            }
        }
        assertEquals("合金炉（仅设置配方）", zhCn.get(AlloyFurnaceAutoRules.TITLE_KEY).getAsString());
        assertEquals("自动", zhCn.get(AlloyFurnaceAutoRules.GUI_BUTTON_LINE1_KEY).getAsString());
        assertEquals("模式", zhCn.get(AlloyFurnaceAutoRules.GUI_BUTTON_LINE2_KEY).getAsString());
        assertEquals("合金爐（僅設定配方）", zhTw.get(AlloyFurnaceAutoRules.TITLE_KEY).getAsString());
        assertEquals("Alloy Furnace (Recipe Setup Only)", enUs.get(AlloyFurnaceAutoRules.TITLE_KEY).getAsString());
        assertEquals("AUTO", enUs.get(AlloyFurnaceAutoRules.GUI_BUTTON_LINE1_KEY).getAsString());
        assertEquals("", enUs.get(AlloyFurnaceAutoRules.GUI_BUTTON_LINE2_KEY).getAsString());
        assertTrue(enUs.get(AlloyFurnaceAutoRules.GUI_BUTTON_TOOLTIP_KEY).getAsString().contains("auto mode"));
        assertTrue(enUs.get(AlloyFurnaceAutoRules.GUI_GHOST_TOOLTIP_KEY).getAsString().contains("%s"));
        for (String name : List.of("zh_cn", "zh_tw", "en_us")) {
            String raw = MixinSourceContractSupport.readSource(
                    "src/main/resources/assets/dimblend_experience/lang/" + name + ".json");
            String value = name.equals("en_us") ? enUs.get(AlloyFurnaceAutoRules.TITLE_KEY).getAsString() : "";
            if (name.equals("en_us")) {
                assertFalse(CJK.matcher(enUs.toString()).find(), "en_us.json must contain zero CJK characters");
            }
        }
        String enRaw = MixinSourceContractSupport.readSource(
                "src/main/resources/assets/dimblend_experience/lang/en_us.json");
        assertFalse(CJK.matcher(enRaw).find(), "en_us.json must contain zero CJK characters anywhere");
    }

    @Test
    void modVersionIsBumpedTo190WithChangelogLine() throws IOException {
        String properties = MixinSourceContractSupport.readSource("gradle.properties");
        Matcher matcher = VERSION.matcher(properties);
        assertTrue(matcher.find(), "gradle.properties must declare mod_version");
        assertEquals("1.9.0", matcher.group(1));
        assertTrue(properties.contains("1.9.0:"), "gradle.properties should document the 1.9.0 change");
    }

    @Test
    void payloadProtocolVersionIsFreshAndUnique() throws IOException {
        String payloads = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/starlight/alloyfurnace/network/AlloyFurnaceAutoPayloads.java");
        assertTrue(payloads.contains("PROTOCOL_VERSION = \"7\""));
        Path root = moduleRoot().resolve("src/main/java");
        Pattern seven = Pattern.compile("registrar\\(\"7\"\\)|PROTOCOL_VERSION\\s*=\\s*\"7\"");
        List<String> hits = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(root)) {
            for (Path file : stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java")).toList()) {
                String source = Files.readString(file, StandardCharsets.UTF_8);
                if (seven.matcher(source).find()) {
                    hits.add(root.relativize(file).toString().replace('\\', '/'));
                }
            }
        }
        assertEquals(List.of("dimblend/experience/compat/starlight/alloyfurnace/network/AlloyFurnaceAutoPayloads.java"),
                hits, "protocol version 7 must only be claimed by the alloy furnace payloads");
    }

    // ------------------------------------------------------------------ helpers

    private static JsonObject mixinsJson() {
        try {
            return JsonParser.parseString(
                    MixinSourceContractSupport.readSource("src/main/resources/dimblend_experience.mixins.json"))
                    .getAsJsonObject();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static List<String> strings(com.google.gson.JsonArray array) {
        List<String> out = new ArrayList<>();
        for (JsonElement element : array) {
            out.add(element.getAsString());
        }
        return out;
    }

    private static JsonObject lang(String name) throws IOException {
        return JsonParser.parseString(MixinSourceContractSupport.readSource(
                "src/main/resources/assets/dimblend_experience/lang/" + name + ".json")).getAsJsonObject();
    }

    private static Path moduleRoot() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("src/main/java/dimblend/experience/DimBlend.java"))) {
                return dir;
            }
            Path nested = dir.resolve("dimblend-experience/src/main/java/dimblend/experience/DimBlend.java");
            if (Files.isRegularFile(nested)) {
                return dir.resolve("dimblend-experience");
            }
        }
        throw new IllegalStateException("cannot locate dimblend-experience module root");
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }

    private static void assertMixinTarget(String path, String expectedTarget) throws IOException {
        String stripped = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(path));
        int at = stripped.indexOf("@Mixin");
        assertTrue(at >= 0, path + ": missing @Mixin");
        int paren = stripped.indexOf('(', at);
        assertTrue(paren > 0, path + ": @Mixin must declare arguments");
        int end = MixinSourceContractSupport.matching(stripped, paren, '(', ')');
        String annotation = stripped.substring(at, end + 1);
        assertTrue(annotation.contains("value = " + expectedTarget), path + ": wrong @Mixin target: " + annotation);
        assertTrue(annotation.contains("remap = false"), path + ": @Mixin must set remap = false: " + annotation);
    }

    /** Returns the full text of every occurrence of the given annotations (including arguments). */
    private static List<String> annotationBlocks(String code, List<String> annotations) {
        List<String> blocks = new ArrayList<>();
        for (String annotationName : annotations) {
            int cursor = 0;
            while (true) {
                int start = code.indexOf(annotationName, cursor);
                if (start < 0) {
                    break;
                }
                int after = start + annotationName.length();
                if (after < code.length() && Character.isJavaIdentifierPart(code.charAt(after))) {
                    cursor = after;
                    continue;
                }
                int paren = code.indexOf('(', after);
                if (paren < 0) {
                    break;
                }
                int end = MixinSourceContractSupport.matching(code, paren, '(', ')');
                blocks.add(code.substring(start, end + 1));
                cursor = end + 1;
            }
        }
        return blocks;
    }

    /** Returns each injector handler declaration's text (from after the annotation to the parameter list). */
    private static List<String> handlerDeclarations(String code) {
        List<String> out = new ArrayList<>();
        for (String annotationName : List.of("@Inject", "@Redirect")) {
            int cursor = 0;
            while (true) {
                int start = code.indexOf(annotationName, cursor);
                if (start < 0) {
                    break;
                }
                int after = start + annotationName.length();
                if (after < code.length() && Character.isJavaIdentifierPart(code.charAt(after))) {
                    cursor = after;
                    continue;
                }
                int paren = code.indexOf('(', after);
                if (paren < 0) {
                    break;
                }
                int end = MixinSourceContractSupport.matching(code, paren, '(', ')');
                int methodParen = code.indexOf('(', end + 1);
                if (methodParen < 0) {
                    break;
                }
                out.add(code.substring(end + 1, methodParen));
                cursor = end + 1;
            }
        }
        return out;
    }

    private static String methodBody(String strippedCode, String methodName) {
        int idx = strippedCode.indexOf(methodName + "(");
        assertTrue(idx >= 0, "missing method " + methodName);
        int open = strippedCode.indexOf('{', idx);
        assertTrue(open >= 0, "missing body for " + methodName);
        int close = MixinSourceContractSupport.matching(strippedCode, open, '{', '}');
        return strippedCode.substring(open, close + 1);
    }
}