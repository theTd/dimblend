package dimblend.experience.compat.connected;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Create: Connected 物品桥 / 物品存取口免疫红石（Batch 1217 #8）的静态源码契约。
 *
 * <p>目标字节码（create_connected 1.2.2）已核对：两个方块实体各有且只有一处
 * {@code updateConnectedInventory} 里的 {@code Level#hasNeighborSignal(BlockPos)} 调用
 * （紧接 {@code putfield powered}），以及 {@code read} 里的 {@code Powered} 读回。
 * 单测不应用 mixin，这里钉注入点、require/allow、门控与注册。</p>
 */
class ConnectedRedstoneContractTest {

    private static final String HAS_NEIGHBOR_SIGNAL =
            "Lnet/minecraft/world/level/Level;hasNeighborSignal(Lnet/minecraft/core/BlockPos;)Z";
    private static final String READ_DESCRIPTOR =
            "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V";

    private static final String BRIDGE_MIXIN =
            "src/main/java/dimblend/experience/mixin/compat/connected/InventoryBridgeRedstoneMixin.java";
    private static final String PORT_MIXIN =
            "src/main/java/dimblend/experience/mixin/compat/connected/InventoryAccessPortRedstoneMixin.java";

    @Test
    void inventoryBridgeMixinNeutralisesRedstoneAndClearsLegacyPoweredNbt() throws IOException {
        String source = read(BRIDGE_MIXIN);
        assertTrue(source.contains("@Mixin(value = InventoryBridgeBlockEntity.class, remap = false)"),
                "target must be create_connected's InventoryBridgeBlockEntity, unmapped");
        assertTrue(source.contains("private boolean powered;"),
                "must shadow the target's own powered field");
        assertTrue(source.contains("method = \"updateConnectedInventory\""),
                "redirect must sit on updateConnectedInventory");
        assertTrue(source.contains(HAS_NEIGHBOR_SIGNAL), "pin the exact hasNeighborSignal descriptor");
        assertTrue(source.contains("return false;"), "redstone power must be ignored");
        assertTrue(source.contains("method = \"" + READ_DESCRIPTOR + "\""),
                "legacy NBT heal must sit on read(CompoundTag, HolderLookup.Provider, boolean)");
        assertTrue(source.contains("at = @At(\"TAIL\")"), "read heal must run after the NBT is read");
        assertTrue(source.contains("this.powered = false;"), "legacy Powered:1b must be cleared");
        assertTrue(count(source, "require = 1") == 2 && count(source, "allow = 1") == 2,
                "both injections must pin require = 1, allow = 1");
        assertFalse(hasPublicMember(stripComments(source)), "mixin handlers must stay non-public");
    }

    @Test
    void inventoryAccessPortMixinNeutralisesRedstoneAndClearsLegacyPoweredNbt() throws IOException {
        String source = read(PORT_MIXIN);
        assertTrue(source.contains("@Mixin(value = InventoryAccessPortBlockEntity.class, remap = false)"),
                "target must be create_connected's InventoryAccessPortBlockEntity, unmapped");
        assertTrue(source.contains("private boolean powered;"),
                "must shadow the target's own powered field");
        assertTrue(source.contains("method = \"updateConnectedInventory\""),
                "redirect must sit on updateConnectedInventory");
        assertTrue(source.contains(HAS_NEIGHBOR_SIGNAL), "pin the exact hasNeighborSignal descriptor");
        assertTrue(source.contains("return false;"), "redstone power must be ignored");
        assertTrue(source.contains("method = \"" + READ_DESCRIPTOR + "\""),
                "legacy NBT heal must sit on read(CompoundTag, HolderLookup.Provider, boolean)");
        assertTrue(source.contains("at = @At(\"TAIL\")"), "read heal must run after the NBT is read");
        assertTrue(source.contains("this.powered = false;"), "legacy Powered:1b must be cleared");
        assertTrue(count(source, "require = 1") == 2 && count(source, "allow = 1") == 2,
                "both injections must pin require = 1, allow = 1");
        assertFalse(hasPublicMember(stripComments(source)), "mixin handlers must stay non-public");
    }

    @Test
    void mixinsAreRegisteredCommonAndGatedOnCreateConnected() throws IOException {
        String json = read("src/main/resources/dimblend_experience.mixins.json");
        int client = json.indexOf("\"client\"");
        assertTrue(client > 0, "mixins json must have a client array");
        for (String name : new String[] {
                "compat.connected.InventoryBridgeRedstoneMixin",
                "compat.connected.InventoryAccessPortRedstoneMixin"}) {
            int at = json.indexOf("\"" + name + "\"");
            assertTrue(at > 0, name + " must be registered in dimblend_experience.mixins.json");
            assertTrue(at < client, name + " must stay in the common (mixins) array");
        }

        String plugin = read("src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java");
        assertTrue(plugin.contains("mixinClassName.endsWith(\".compat.connected.InventoryBridgeRedstoneMixin\")"),
                "plugin must gate InventoryBridgeRedstoneMixin");
        assertTrue(plugin.contains("mixinClassName.endsWith(\".compat.connected.InventoryAccessPortRedstoneMixin\")"),
                "plugin must gate InventoryAccessPortRedstoneMixin");
        int gate = plugin.indexOf("mixinClassName.endsWith(\".compat.connected.InventoryBridgeRedstoneMixin\")");
        int loaded = plugin.indexOf("isLoaded(\"create_connected\")", gate);
        assertTrue(loaded > gate && loaded - gate < 600,
                "both connected redstone mixins must share the create_connected presence gate");
    }

    /** 去掉块注释与行注释后再做「不许出现 public」之类的负向断言（类声明本身是 public abstract）。 */
    private static String stripComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }

    private static boolean hasPublicMember(String code) {
        String membersOnly = code.replaceAll("public\\s+abstract\\s+class\\s+\\w+", "");
        return membersOnly.contains("public ");
    }

    private static int count(String text, String needle) {
        int n = 0;
        int i = 0;
        while ((i = text.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    private static Path moduleRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        Path direct = cwd.resolve("src/main/java/dimblend/experience/mixin");
        if (Files.isDirectory(direct)) {
            return cwd;
        }
        Path nested = cwd.resolve("dimblend-experience");
        if (Files.isDirectory(nested.resolve("src/main/java"))) {
            return nested;
        }
        return cwd;
    }

    private static String read(String relative) throws IOException {
        Path path = moduleRoot().resolve(relative);
        assertTrue(Files.isRegularFile(path), "missing " + path);
        return Files.readString(path, StandardCharsets.UTF_8);
    }
}