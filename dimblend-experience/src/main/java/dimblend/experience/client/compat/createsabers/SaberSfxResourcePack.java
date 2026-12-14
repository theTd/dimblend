package dimblend.experience.client.compat.createsabers;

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
 * 把 {@code saber_sfx_pack} 作为内置资源包塞到最高优先级：我们的
 * {@code assets/create_sabers/sounds.json} 只重写 {@code swing1/2/3} 三个事件，
 * 让 Create Sabers 的命中挥砍声换成母带过的 TeensySF 素材（q4_hit_sfx = NEW）。
 *
 * <p><b>为什么必须是独立资源包而不是直接往 {@code assets/create_sabers/} 里放文件</b>：
 * 同一个命名空间/路径在多个包之间只取优先级最高的那一份，而模组自带资源包（NeoForge 的
 * "mod resources"）的优先级由 mod 加载顺序决定。用 {@link PackSelectionConfig#fixedPosition()}
 * = true 的内置包钉在 {@link Pack.Position#TOP}，才能与加载顺序无关地稳定压过
 * {@code create_sabers} 自己的 jar。</p>
 *
 * <p><b>q3_toggle_fix = KEEP_ORIGINAL</b>：这个包里<b>故意不含</b> {@code saber_on}/{@code saber_off}
 * 两个事件，也没有 {@code on.ogg}/{@code off.ogg}。Create Sabers 的点火与收刀音效因此
 * 100% 保持原样——我们只换命中挥砍声，不碰开关剑。</p>
 *
 * <p>NeoForge 21.1 的 {@code AddPackFindersEvent#addPackFinders(ResourceLocation, ...)} 内部
 * 也做同样的事，但它把 {@code fixedPosition} 写死为 false（玩家可在资源包界面拖动），
 * 所以这里自己构造 {@link Pack}。</p>
 */
public final class SaberSfxResourcePack {

    private static final String MOD_ID = "dimblend_experience";
    /** jar 内子目录名。 */
    public static final String PACK_PATH = "saber_sfx_pack";
    /** 资源包界面的名字（lang 文件提供）。 */
    public static final String TITLE_KEY = "pack.dimblend_experience.saber_sfx";

    /** 由客户端初始化（{@code DimBlendClient} 构造期）挂到 mod 事件总线上。 */
    public static void onAddPackFinders(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) {
            return;
        }
        if (!ModList.get().isLoaded("create_sabers")) {
            return;
        }

        IModFileInfo modFile = ModList.get().getModFileById(MOD_ID);
        if (modFile == null) {
            return;
        }

        Path root;
        try {
            root = modFile.getFile().findResource(PACK_PATH);
        } catch (RuntimeException missing) {
            // 旧 jar 里没有这个目录：静默跳过（挥砍声退回 create_sabers 自带的 swing1/2/3）。
            return;
        }
        if (root == null || !Files.isDirectory(root)) {
            return;
        }

        PackLocationInfo location = new PackLocationInfo(
                MOD_ID + ":" + PACK_PATH,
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

    private SaberSfxResourcePack() {
    }
}
