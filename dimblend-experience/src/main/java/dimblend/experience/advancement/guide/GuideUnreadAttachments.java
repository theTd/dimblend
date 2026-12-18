package dimblend.experience.advancement.guide;

import dimblend.experience.DimBlend;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Player attachment holding unread page-1 guide advancement cards; survives death and relog. */
public final class GuideUnreadAttachments {
    public static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, DimBlend.MODID);
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<GuideUnreadData>> UNREAD =
            TYPES.register("guide_unread", () -> AttachmentType.builder(() -> GuideUnreadData.EMPTY)
                    .serialize(GuideUnreadData.CODEC, data -> !data.isEmpty())
                    .copyOnDeath()
                    .build());

    private GuideUnreadAttachments() {
    }
}
