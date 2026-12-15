package dimblend.experience.compat.yat;

import dimblend.experience.DimBlend;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.attachment.AttachmentSyncHandler;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Always registered, including when YAT is temporarily absent. */
public final class WaterSourceAttachments {
    public static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, DimBlend.MODID);
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<WaterSourceOverrides>> SOURCES =
            TYPES.register("water_source_purity", () -> AttachmentType.builder(() -> WaterSourceOverrides.EMPTY)
                    .serialize(WaterSourceOverrides.CODEC, data -> !data.isEmpty())
                    .sync(new Sync()).build());

    static volatile long clientGeneration;

    private static final class Sync implements AttachmentSyncHandler<WaterSourceOverrides> {
        @Override
        public void write(RegistryFriendlyByteBuf buf, WaterSourceOverrides data, boolean initialSync) {
            if (!initialSync || !data.isEmpty()) WaterSourceOverrides.STREAM_CODEC.encode(buf, data);
        }

        @Override
        public WaterSourceOverrides read(IAttachmentHolder holder, RegistryFriendlyByteBuf buf,
                                         WaterSourceOverrides previous) {
            WaterSourceOverrides data = WaterSourceOverrides.STREAM_CODEC.decode(buf);
            clientGeneration++;
            return data.isEmpty() ? null : data;
        }
    }

    private WaterSourceAttachments() {}
}
