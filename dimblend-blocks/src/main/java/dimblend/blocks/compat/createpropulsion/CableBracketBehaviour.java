package dimblend.blocks.compat.createpropulsion;

import com.simibubi.create.content.decoration.bracket.BracketedBlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/**
 * cable 的 Create 支架行为：沿用 {@code BracketedBlockEntityBehaviour} 的 {@code TYPE}、{@code Bracket}
 * NBT 与 {@code Redraw} 重烘焙标记，只补两处 cable 专属口径。
 *
 * <p><b>一、谓词。</b>构造传 {@link CableBracketRules#canHaveBracket}，于是
 * {@code behaviour.canHaveBracket()} / {@code BracketBlockItem} 的既有判定都认 cable 的直通形状。</p>
 *
 * <p><b>二、客户端残留支架。</b>Create 原版 {@code read}（6.0.10 字节码）：tag 含 {@code Bracket} 时
 * 先清字段再按 blockstate 回填；<b>不含</b>时字段原样保留。服务端拆支架走
 * {@code removeBracket(true)} → {@code sendData()}，同步包里自然没有 {@code Bracket}——于是
 * 第二个客户端会一直看到已拆掉的支架。本覆写在消费原包之前先清本地缓存：</p>
 * <ul>
 *   <li>只在 {@code clientPacket == true}（{@code SmartBlockEntity#readClient} 路径）生效；
 *       服务端读档 / 新客户端首建 BE（本来就没有支架）都不受影响；</li>
 *   <li>只在"包里没有 {@code Bracket} 且当前确实有支架"时才动；有支架的正常同步包会在
 *       {@code super.read} 里回填，不需要预清；</li>
 *   <li>{@code removeBracket(true)} 内部会对 ServerLevel 调 {@code sendData()}，客户端不是
 *       ServerLevel（{@code SyncedBlockEntity#sendData} 的 {@code instanceof} 守卫）因此不会回发；
 *       同理 {@code levelEvent} 也被 {@code isClientSide} 短路。</li>
 * </ul>
 *
 * <p>清完再调 {@code super.read}：原包若带 {@code Redraw} 标记，仍会照常
 * {@code sendBlockUpdated(..., 16)} 重烘焙，支架 quad 当帧消失。</p>
 */
public class CableBracketBehaviour extends BracketedBlockEntityBehaviour {

    /** 与 Create {@code BracketedBlockEntityBehaviour#write/read} 使用的 NBT 键一致。 */
    private static final String BRACKET_TAG = "Bracket";

    public CableBracketBehaviour(SmartBlockEntity blockEntity) {
        super(blockEntity, CableBracketRules::canHaveBracket);
    }

    @Override
    public void read(CompoundTag tag, HolderLookup.Provider provider, boolean clientPacket) {
        if (clientPacket && !tag.contains(BRACKET_TAG) && isBracketPresent() && blockEntity.getLevel() != null) {
            removeBracket(true);
        }
        super.read(tag, provider, clientPacket);
    }
}
