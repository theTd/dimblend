package dimblend.experience.compat.cookery;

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
 * Registers the high-priority built-in client resource pack {@code resourcepacks/stove_smoldering_overrides}
 * at {@link Pack.Position#TOP} with {@code required=true, fixedPosition=true} so all five Kaleidoscope
 * stove blockstate JSONs deterministically override their upstream mod jars regardless of mod load order.
 */
public final class StoveSmolderingResourcePack {

    private static final String MOD_ID = "dimblend_experience";
    public static final String PACK_DIR = "resourcepacks";
    public static final String PACK_NAME = "stove_smoldering_overrides";
    public static final String TITLE_KEY = "pack.dimblend_experience.stove_smoldering_overrides";

    public static void onAddPackFinders(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) {
            return;
        }
        if (!ModList.get().isLoaded("kaleidoscope_cookery") && !ModList.get().isLoaded("kaleidoscope_sculk")) {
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

    private StoveSmolderingResourcePack() {
    }
}
