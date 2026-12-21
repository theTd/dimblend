package dimblend.experience.advancement.guide;

import com.mojang.serialization.Codec;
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

    /**
     * 地表威胁「矿物贫瘠」的累计铜矿石挖掘数（{@code GuideTriggerRules.COPPER_ORE_TARGET}）；只在
     * surface lane 计数，死亡不清零，0 不落盘。
     */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Integer>> COPPER_MINED =
            TYPES.register("guide_copper_mined", () -> AttachmentType.builder(() -> 0)
                    .serialize(Codec.INT, mined -> mined > 0)
                    .copyOnDeath()
                    .build());

    /**
     * 列车「车辆装甲」的累计伪装方块放置数（{@code GuideTriggerRules.COPYCAT_PLACE_TARGET}）；
     * 死亡不清零，0 不落盘。
     */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Integer>> COPYCAT_PLACED =
            TYPES.register("guide_copycat_placed", () -> AttachmentType.builder(() -> 0)
                    .serialize(Codec.INT, placed -> placed > 0)
                    .copyOnDeath()
                    .build());

    private GuideUnreadAttachments() {
    }
}
