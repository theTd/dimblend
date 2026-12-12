package dimblend.experience.food;

import dimblend.experience.DimBlend;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.BitSet;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 受限食物集合（S2C）：按物品注册表 id 索引的 {@link BitSet} 的原始 {@code long[]}。
 *
 * <p>整个候选集只有几百个物品，位图约 1 KB；每次重载/登录整包发送，不增量。解码端对
 * 长度做上界（{@link #MAX_WORDS}）校验，坏包只会断开，不会按攻击者给的长度分配。</p>
 */
public record SolFoodPolicyPayload(long[] words) implements CustomPacketPayload {

    /** 8192 words = 512 Kib 位，远超任何整合包的物品数；用来挡住畸形长度。 */
    public static final int MAX_WORDS = 8192;

    public static final Type<SolFoodPolicyPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "sol_food_policy"));

    public static final StreamCodec<ByteBuf, SolFoodPolicyPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public SolFoodPolicyPayload decode(ByteBuf buffer) {
            int length = ByteBufCodecs.VAR_INT.decode(buffer);
            if (length < 0 || length > MAX_WORDS) {
                throw new DecoderException("sol_food_policy: invalid word count " + length);
            }
            long[] words = new long[length];
            for (int i = 0; i < length; i++) {
                words[i] = buffer.readLong();
            }
            return new SolFoodPolicyPayload(words);
        }

        @Override
        public void encode(ByteBuf buffer, SolFoodPolicyPayload payload) {
            ByteBufCodecs.VAR_INT.encode(buffer, payload.words().length);
            for (long word : payload.words()) {
                buffer.writeLong(word);
            }
        }
    };

    public SolFoodPolicyPayload {
        words = words == null ? new long[0] : words.clone();
    }

    public BitSet toBitSet() {
        return BitSet.valueOf(words);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
