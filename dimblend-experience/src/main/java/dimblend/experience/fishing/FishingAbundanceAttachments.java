package dimblend.experience.fishing;

import com.mojang.serialization.Codec;
import dimblend.experience.DimBlend;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Persistent per-chunk fishing abundance (0-4); zero chunks are omitted from chunk NBT. */
public final class FishingAbundanceAttachments {
    public static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, DimBlend.MODID);
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Integer>> ABUNDANCE =
            TYPES.register("fishing_abundance", () -> AttachmentType.builder(() -> 0)
                    .serialize(Codec.INT, value -> value != null && value > 0)
                    .build());

    private FishingAbundanceAttachments() {
    }
}
