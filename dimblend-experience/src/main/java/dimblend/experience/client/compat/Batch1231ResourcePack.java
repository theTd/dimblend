package dimblend.experience.client.compat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforgespi.language.IModFileInfo;

/**
 * Batch 1231 客户端高优先级内置资源包（{@link Pack.Position#TOP}，{@code required=true, fixedPosition=true}）：
 * <ul>
 *   <li>Cold Sweat 状态效果 {@code effect.cold_sweat.frigidness} 中文改名为「凉爽」/「涼爽」；</li>
 *   <li>Serene Seasons 日历完整中文化（子季、热带季与天数计数）；</li>
 *   <li>Create 动力泵（{@code mechanical_pump}）与消防附属高压水泵（{@code high_pressure_pump}）
 *       齿轮径向 0.865× 微缩防穿模模型（方块动态件 + 物品模型同步）。</li>
 * </ul>
 *
 * <p>各可选模组缺席时，对应命名空间资源会被原版资源管理器自然忽略，不产生错误或额外依赖。</p>
 */
public final class Batch1231ResourcePack {

    private static final String MOD_ID = "dimblend_experience";
    public static final String PACK_DIR = "resourcepacks";
    public static final String PACK_NAME = "batch1231_overrides";
    public static final String TITLE_KEY = "pack.dimblend_experience.batch1231_overrides";

    public static void onAddPackFinders(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) {
            return;
        }
        IModFileInfo modFile = ModList.get().getModFileById(MOD_ID);
        if (modFile == null) {
            return;
        }
        Path root;
        try {
            root = modFile.getFile().findResource(PACK_DIR, PACK_NAME);
        } catch (RuntimeException missing) {
            return;
        }
        if (root == null || !Files.isDirectory(root)) {
            return;
        }
        PackLocationInfo location = new PackLocationInfo(
                MOD_ID + ":" + PACK_NAME,
                Component.translatable(TITLE_KEY),
                PackSource.BUILT_IN,
                Optional.empty());
        Pack pack = Pack.readMetaAndCreate(
                location,
                new PathPackResources.PathResourcesSupplier(root),
                PackType.CLIENT_RESOURCES,
                new PackSelectionConfig(true, Pack.Position.TOP, true));
        if (pack == null) {
            return;
        }
        event.addRepositorySource(packConsumer -> packConsumer.accept(pack));
    }

    private Batch1231ResourcePack() {
    }
}
