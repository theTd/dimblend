package dimblend.experience.compat.create.stockkeeperrequest;

import dimblend.experience.DimBlend;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * 仓库管理员订货草稿的玩家附件注册（单槽位：一个玩家只记一份草稿）。
 *
 * <p>为什么用附件而不是 SavedData / 静态 Map：
 * <ul>
 *   <li>附件跟着玩家存档走，下线/重启/切维度都不丢，也不需要自己写外层的玩家表容器；</li>
 *   <li>服务端权威：草稿只在服务端读写，客户端要显示时由 {@link StockKeeperDraftNetwork} 发一份副本，
 *       避免两端各存一份各自漂移；</li>
 *   <li>玩家实体在所有维度共享同一份 attachment，维度隔离交给草稿主键里的
 *       {@code ResourceKey<Level>} 自己判定（{@link StockKeeperDraftRules#sameKeeper}）。</li>
 * </ul>
 *
 * <p>序列化只在有条目时才写盘：{@code serialize(codec, predicate)} 的谓词挡住了空草稿，
 * 正常玩家存档里不会多出一个空 tag。注册必须先于任何 {@code getData} 调用——由
 * {@code DimBlend} 构造器在 Create 门控块里调 {@link StockKeeperDraftNetwork#register} 完成。
 */
public final class StockKeeperOrderDraftAttachments {

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, DimBlend.MODID);

    /** 每玩家单槽位订货草稿；空草稿不落盘。 */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<StockKeeperOrderDraft>> ORDER_DRAFT =
            ATTACHMENTS.register("stock_keeper_order_draft", () -> AttachmentType
                    .builder(() -> StockKeeperOrderDraft.EMPTY)
                    .serialize(StockKeeperOrderDraft.CODEC, StockKeeperOrderDraft::hasEntries)
                    .build());

    private StockKeeperOrderDraftAttachments() {
    }
}
