package dimblend.experience.compat.starlight.alloyfurnace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.audit.MixinSourceContractSupport;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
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
    private static final String RENDERER_MIXIN =
            "src/main/java/dimblend/experience/mixin/compat/starlight/alloyfurnace/AlloyFurnaceRendererMixin.java";
    private static final String PLUGIN_SOURCE =
            "src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java";
    private static final List<String> ALL_MIXINS =
            List.of(BLOCK_ENTITY_MIXIN, MENU_MIXIN, SCREEN_MIXIN, RENDERER_MIXIN);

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
        assertFalse(common.contains("compat.starlight.alloyfurnace.AlloyFurnaceRendererMixin"),
                "renderer mixin must stay in the client-only list");
        assertTrue(client.contains("compat.starlight.alloyfurnace.AlloyFurnaceRendererMixin"));
        assertEquals(1, client.stream()
                .filter(e -> e.equals("compat.starlight.alloyfurnace.AlloyFurnaceRendererMixin")).count());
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
                "AlloyFurnaceScreenMixin", "AlloyFurnaceRendererMixin")) {
            assertTrue(region.contains("." + name + "\")"), "gate missing " + name);
        }
        for (String target : List.of(
                "cn.leolezury.eternalstarlight.common.block.entity.AlloyFurnaceBlockEntity",
                "cn.leolezury.eternalstarlight.common.block.AlloyFurnaceBlock",
                "cn.leolezury.eternalstarlight.common.item.menu.AlloyFurnaceMenu",
                "cn.leolezury.eternalstarlight.common.client.gui.screen.AlloyFurnaceScreen",
                "cn.leolezury.eternalstarlight.common.client.renderer.blockentity.AlloyFurnaceRenderer",
                "cn.leolezury.eternalstarlight.common.client.renderer.blockentity.AlloyFurnaceRenderer$AlloyFurnaceModel")) {
            assertTrue(region.contains("classPresent(\"" + target + "\")"), "gate missing classPresent " + target);
        }
        assertEquals(4, countOccurrences(region, "isLoaded(\"eternal_starlight\")"),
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
        assertMixinTarget(RENDERER_MIXIN, "AlloyFurnaceRenderer.class");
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
        assertEquals("合金炉（自动模式-设置配方）", zhCn.get(AlloyFurnaceAutoRules.TITLE_KEY).getAsString());
        assertEquals("自动", zhCn.get(AlloyFurnaceAutoRules.GUI_BUTTON_LINE1_KEY).getAsString());
        assertEquals("模式", zhCn.get(AlloyFurnaceAutoRules.GUI_BUTTON_LINE2_KEY).getAsString());
        assertEquals("合金爐（自動模式-設定配方）", zhTw.get(AlloyFurnaceAutoRules.TITLE_KEY).getAsString());
        assertEquals("Alloy Furnace (Auto Mode - Recipe Setup)", enUs.get(AlloyFurnaceAutoRules.TITLE_KEY).getAsString());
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
    void modVersionIsBumpedTo1290WithChangelogLine() throws IOException {
        String properties = MixinSourceContractSupport.readSource("gradle.properties");
        Matcher matcher = VERSION.matcher(properties);
        assertTrue(matcher.find(), "gradle.properties must declare mod_version");
        assertEquals("1.29.0", matcher.group(1));
        assertTrue(properties.contains("1.16.0:"), "gradle.properties should document the 1.16.0 change");
        assertTrue(properties.contains("1.17.0:"), "gradle.properties should document the 1.17.0 change");
        assertTrue(properties.contains("1.17.1:"), "gradle.properties should document the 1.17.1 change");
        assertTrue(properties.contains("1.18.0:"), "gradle.properties should document the 1.18.0 change");
        assertTrue(properties.contains("1.19.0:"), "gradle.properties should document the 1.19.0 change");
        assertTrue(properties.contains("1.20.0:"), "gradle.properties should document the 1.20.0 change");
        assertTrue(properties.contains("1.21.0:"), "gradle.properties should document the 1.21.0 change");
        assertTrue(properties.contains("1.22.0:"), "gradle.properties should document the 1.22.0 change");
        assertTrue(properties.contains("1.23.0:"), "gradle.properties should document the 1.23.0 change");
        assertTrue(properties.contains("1.24.0:"), "gradle.properties should document the 1.24.0 change");
        assertTrue(properties.contains("1.25.0:"), "gradle.properties should document the 1.25.0 change");
        assertTrue(properties.contains("1.26.0:"), "gradle.properties should document the 1.26.0 change");
        assertTrue(properties.contains("1.26.1:"), "gradle.properties should document the 1.26.1 change");
        assertTrue(properties.contains("1.27.0:"), "gradle.properties should document the 1.27.0 change");
        assertTrue(properties.contains("1.28.0:"), "gradle.properties should document the 1.28.0 change");
        assertTrue(properties.contains("1.29.0:"), "gradle.properties should document the 1.29.0 change");
    }

    @Test
    void payloadProtocolVersionIsFreshAndUnique() throws IOException {
        String payloads = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/starlight/alloyfurnace/network/AlloyFurnaceAutoPayloads.java");
        assertTrue(payloads.contains("PROTOCOL_VERSION = \"8\""), "batch 1220 bumps the alloy furnace payload protocol to 8");
        Path root = moduleRoot().resolve("src/main/java");
        Pattern eight = Pattern.compile("registrar\\(\"8\"\\)|PROTOCOL_VERSION\\s*=\\s*\"8\"");
        List<String> hits = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(root)) {
            for (Path file : stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java")).toList()) {
                String source = Files.readString(file, StandardCharsets.UTF_8);
                if (eight.matcher(source).find()) {
                    hits.add(root.relativize(file).toString().replace('\\', '/'));
                }
            }
        }
        assertEquals(List.of("dimblend/experience/compat/starlight/alloyfurnace/network/AlloyFurnaceAutoPayloads.java"),
                hits, "protocol version 8 must only be claimed by the alloy furnace payloads");
    }

    // ------------------------------------------------------------------ batch 1220: cooling blue flame / bar

    @Test
    void rendererMixinDrawsBlueFlameBeforePopPoseOnlyWhenAutoStoppedAndUnlit() throws IOException {
        String stripped = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(RENDERER_MIXIN));
        int method = stripped.indexOf("render(Lcn/leolezury/eternalstarlight/common/block/entity/AlloyFurnaceBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V");
        assertTrue(method > 0, "renderer mixin must target ES render(AlloyFurnaceBlockEntity, float, PoseStack, MultiBufferSource, int, int)");
        int annotationStart = stripped.lastIndexOf("@Inject", method);
        assertTrue(annotationStart >= 0, "missing @Inject for render");
        int paren = stripped.indexOf('(', annotationStart);
        int annotationEnd = MixinSourceContractSupport.matching(stripped, paren, '(', ')');
        String annotation = stripped.substring(annotationStart, annotationEnd + 1);
        // ES render 里只有 1 个 popPose（在主部件 X/Y/Z_OFFSET 分支末尾），RETURN 会在多部件结构上误画。
        assertTrue(annotation.contains("target = \"Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V\""), annotation);
        assertTrue(annotation.contains("shift = At.Shift.BEFORE"), annotation);
        assertTrue(annotation.contains("require = 1"), annotation);
        assertTrue(annotation.contains("allow = 1"), annotation);
        assertTrue(annotation.contains("remap = false"), annotation);
        int bodyOpen = stripped.indexOf('{', annotationEnd);
        int bodyClose = MixinSourceContractSupport.matching(stripped, bodyOpen, '{', '}');
        String body = stripped.substring(bodyOpen, bodyClose + 1);
        assertTrue(body.contains("auto.dimblend$isAutoMode() && auto.dimblend$isStopped() && !blockEntity.isLit()"),
                "blue flame only when auto mode is on, stopped cooling and not lit");
        assertTrue(body.contains("AlloyFurnaceAutoClientVisuals.blueLitTexture(blockEntity.clientAnimationTicks)"),
                "blue flame must reuse ES's clientAnimationTicks frame selection");
        assertTrue(body.contains("LightTexture.FULL_BRIGHT"), "blue flame layer must be full-bright like ES lit layer");
        assertTrue(body.contains("RenderType.entityCutoutNoCull("), "blue flame must use entityCutoutNoCull");
        assertTrue(body.contains("this.furnaceModel.renderToBuffer(stack,"), "must reuse the shadowed furnaceModel");
        assertTrue(stripped.contains("@Shadow") && stripped.contains("private AlloyFurnaceRenderer.AlloyFurnaceModel furnaceModel;"),
                "must @Shadow the target-class furnaceModel field");
    }

    @Test
    void screenMixinDrawsBlueFuelBarAtRenderBgTail() throws IOException {
        String stripped = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(SCREEN_MIXIN));
        int method = stripped.indexOf("renderBg(Lnet/minecraft/client/gui/GuiGraphics;FII)V");
        assertTrue(method > 0, "screen mixin must inject AlloyFurnaceScreen.renderBg");
        int annotationStart = stripped.lastIndexOf("@Inject", method);
        int paren = stripped.indexOf('(', annotationStart);
        int annotationEnd = MixinSourceContractSupport.matching(stripped, paren, '(', ')');
        String annotation = stripped.substring(annotationStart, annotationEnd + 1);
        assertTrue(annotation.contains("at = @At(\"TAIL\")"), annotation);
        assertTrue(annotation.contains("remap = false"), annotation);
        assertTrue(annotation.contains("require = 1"), annotation);
        assertTrue(annotation.contains("allow = 1"), annotation);
        int bodyOpen = stripped.indexOf('{', annotationEnd);
        int bodyClose = MixinSourceContractSupport.matching(stripped, bodyOpen, '{', '}');
        String body = stripped.substring(bodyOpen, bodyClose + 1);
        assertTrue(body.contains("AlloyFurnaceAutoClient.coolingBlueFuelProgress(this.menu.containerId)"), body);
        assertTrue(body.contains("AlloyFurnaceAutoClientVisuals.BLUE_LIT_PROGRESS_SPRITE"), body);
        assertTrue(body.contains("Mth.ceil(progress * 13.0F) + 1"), "same percentage formula as ES lit progress");
        assertTrue(body.contains("this.leftPos + 10, this.topPos + 50 - litProgress, 14, litProgress"),
                "must draw at ES's left-bottom fuel indicator position/size");
    }

    @Test
    void syncPayloadCarriesPausedFuelAndServerPushesOnStateChange() throws IOException {
        String payload = MixinSourceContractSupport.stripComments(MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/starlight/alloyfurnace/network/AlloyFurnaceAutoSyncPayload.java"));
        assertTrue(payload.contains("public record FuelPause(boolean stopped, int litTicks, int totalLitTicks)"),
                "payload must carry stopped + paused lit/total ticks");
        assertTrue(payload.contains("public boolean stopped()") && payload.contains("public int pausedLitTicks()")
                && payload.contains("public int pausedTotalLitTicks()"), "payload convenience accessors");
        String service = MixinSourceContractSupport.stripComments(MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/starlight/alloyfurnace/AlloyFurnaceAutoService.java"));
        assertTrue(service.contains("access.dimblend$isStopped(), access.dimblend$getPausedLitTicks()"),
                "server sync payload must be filled with stopped + paused fuel");
        assertTrue(service.contains("public static void broadcastStateChange(Level level, AlloyFurnaceBlockEntity be)"),
                "server must re-push the sync packet when stopped/paused changes");
        String blockEntity = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(BLOCK_ENTITY_MIXIN));
        assertTrue(blockEntity.contains("AlloyFurnaceAutoService.broadcastStateChange(level, entity)"),
                "BE tick must broadcast state changes so the open UI turns blue / orange in real time");
        assertTrue(blockEntity.contains("public boolean dimblend$isStopped()"), "BE mixin must expose stopped state");
        assertTrue(blockEntity.contains("public int dimblend$getPausedLitTicks()"), "BE mixin must expose paused lit ticks");
        assertTrue(blockEntity.contains("public int dimblend$getPausedTotalLitTicks()"), "BE mixin must expose paused total");
    }

    @Test
    void blueTexturesExistAndOnlyRecolorWarmPixels() throws IOException {
        Path assets = moduleRoot().resolve("src/main/resources/assets/dimblend_experience/textures");
        Path sprite = assets.resolve("gui/sprites/screen/alloy_furnace/lit_progress_blue.png");
        assertTrue(Files.isRegularFile(sprite), "missing blue fuel bar sprite: " + sprite);
        BufferedImage spriteImage = ImageIO.read(sprite.toFile());
        assertEquals(14, spriteImage.getWidth());
        assertEquals(14, spriteImage.getHeight());
        int spriteWarm = 0;
        for (int y = 0; y < spriteImage.getHeight(); y++) {
            for (int x = 0; x < spriteImage.getWidth(); x++) {
                int argb = spriteImage.getRGB(x, y);
                int a = argb >>> 24;
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                assertEquals(255, a, "sprite keeps opaque gray background");
                assertFalse(r > b, "no warm pixel may remain in the blue sprite at " + x + "," + y);
                if (b > r) {
                    spriteWarm++;
                }
                if (x == 0 && y == 0) {
                    assertEquals(0xC6C6C6, argb & 0xFFFFFF, "gray background must stay C6C6C6");
                }
            }
        }
        assertTrue(spriteWarm > 0, "blue sprite must contain recolored ice-blue pixels");

        int[] expectedTransparent = {36799, 36799, 36807};
        int[] expectedBlue = {65, 65, 57};
        for (int frame = 0; frame < 3; frame++) {
            Path path = assets.resolve("entity/alloy_furnace/alloy_furnace_lit_blue_" + frame + ".png");
            assertTrue(Files.isRegularFile(path), "missing blue flame texture: " + path);
            BufferedImage image = ImageIO.read(path.toFile());
            assertEquals(192, image.getWidth(), "blue flame frame must match ES 192x192 layout");
            assertEquals(192, image.getHeight());
            int transparent = 0;
            int blue = 0;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int argb = image.getRGB(x, y);
                    int a = argb >>> 24;
                    int r = (argb >> 16) & 0xFF;
                    int b = argb & 0xFF;
                    if (a == 0) {
                        transparent++;
                        continue;
                    }
                    assertFalse(r > b, "warm pixel survived in blue flame frame " + frame + " at " + x + "," + y);
                    if (b > r) {
                        blue++;
                    }
                }
            }
            assertEquals(expectedTransparent[frame], transparent, "transparency layout must be preserved");
            assertEquals(expectedBlue[frame], blue, "exactly the warm flame pixels become ice-blue");
        }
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
