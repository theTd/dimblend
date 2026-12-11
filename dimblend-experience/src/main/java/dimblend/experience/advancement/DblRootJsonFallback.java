package dimblend.experience.advancement;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/**
 * {@code dbl/root} 图标的最小夹具兼容：正式整合包一定带 Create: Railways，图标直接用
 * {@code railways:track_create_andesite_wide}；但最小 GameTest / dev 运行里 Railways 可能缺席，
 * 那样 root 的 {@code item} 解析会失败，整棵成就树（含 tab）都不会加载。
 *
 * <p>所以在 {@code ServerAdvancementManager.apply} 入口处检查一次注册表：物品在场则零操作，
 * 缺席才把 JSON 里的 icon id 改成原版铁轨，保证 root 永远能干净解析。</p>
 */
public final class DblRootJsonFallback {
    public static final ResourceLocation RAILWAYS_ROOT_ICON =
            ResourceLocation.fromNamespaceAndPath("railways", "track_create_andesite_wide");
    public static final String FALLBACK_ICON_ID = "minecraft:rail";

    private DblRootJsonFallback() {
    }

    public static void patchRootIconIfMissing(@Nullable ResourceLocation id, @Nullable JsonElement json) {
        if (!DblAdvancements.ROOT_ID.equals(id) || json == null || !json.isJsonObject()) {
            return;
        }
        JsonObject root = json.getAsJsonObject();
        JsonElement displayElement = root.get("display");
        if (displayElement == null || !displayElement.isJsonObject()) {
            return;
        }
        JsonElement iconElement = displayElement.getAsJsonObject().get("icon");
        if (iconElement == null || !iconElement.isJsonObject()) {
            return;
        }
        JsonObject icon = iconElement.getAsJsonObject();
        JsonElement itemId = icon.get("id");
        if (itemId != null && itemId.isJsonPrimitive()
                && RAILWAYS_ROOT_ICON.toString().equals(itemId.getAsString())
                && !BuiltInRegistries.ITEM.containsKey(RAILWAYS_ROOT_ICON)) {
            icon.addProperty("id", FALLBACK_ICON_ID);
        }
    }
}
