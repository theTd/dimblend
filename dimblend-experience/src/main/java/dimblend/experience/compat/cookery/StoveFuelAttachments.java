package dimblend.experience.compat.cookery;

import dimblend.experience.DimBlend;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Always registered so worlds stay clean even if Kaleidoscope mods are toggled. */
public final class StoveFuelAttachments {

    public static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, DimBlend.MODID);

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<StoveFuelChunkData>> STOVE_FUEL =
            TYPES.register("stove_fuel", () -> AttachmentType.builder(StoveFuelChunkData::new)
                    .serialize(StoveFuelChunkData.CODEC, data -> !data.isEmpty())
                    .build());

    private StoveFuelAttachments() {
    }
}
