package dimblend.experience.compat.create;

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
 * 安山漏斗（Create {@code create:andesite_funnel}）去红石贴图内置资源包（Batch 1217 #9）：
 * {@code resourcepacks/andesite_funnel_overrides} 重写 Create 的
 * {@code andesite_funnel_unpowered.png} / {@code andesite_funnel_powered.png}，把贴图里 80 个
 * 深红「红石灯带」像素换成邻近安山岩金属灰，通电/断电两态统一成同一种干净灰色（不能再靠贴图读出
 * 通电状态——这是用户的有意要求）。
 *
 * <p>注册口径与 {@code StoveSmolderingResourcePack} 完全一致：{@link Pack.Position#TOP} +
 * {@code required=true, fixedPosition=true}，脱离 mod 加载顺序压过 Create 自带贴图；
 * Create 不在场时不注册（目标贴图不存在，注册了也只是空壳）。</p>
 */
public final class AndesiteFunnelTexturePack {

    private static final String MOD_ID = "dimblend_experience";
    public static final String PACK_DIR = "resourcepacks";
    public static final String PACK_NAME = "andesite_funnel_overrides";
    public static final String TITLE_KEY = "pack.dimblend_experience.andesite_funnel_overrides";

    public static void onAddPackFinders(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) {
            return;
        }
        if (!ModList.get().isLoaded("create")) {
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

    private AndesiteFunnelTexturePack() {
    }
}