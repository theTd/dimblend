package dimblend.experience.food;

import java.util.BitSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * 客户端持有的受限食物位图。整包替换、断线清空；读侧与服务器使用同一个
 * {@link SolFoodPolicy#isRestricted(net.minecraft.world.level.Level, Item)} 口径。
 *
 * <p>本类只用原版类型，没有客户端专属 import：专用服务器即使因为分支解析加载它，
 * 也只是一份空 {@link BitSet}。</p>
 */
public final class SolFoodClientState {
    private static volatile BitSet restricted = new BitSet();

    public static void accept(SolFoodPolicyPayload payload) {
        restricted = payload.toBitSet();
    }

    public static void clear() {
        restricted = new BitSet();
    }

    public static boolean isRestricted(Item item) {
        if (item == null || item == Items.AIR) {
            return false;
        }
        BitSet bits = restricted;
        if (bits.isEmpty()) {
            return false;
        }
        int registryId = BuiltInRegistries.ITEM.getId(item);
        return registryId >= 0 && registryId < bits.size() && bits.get(registryId);
    }

    private SolFoodClientState() {
    }
}
