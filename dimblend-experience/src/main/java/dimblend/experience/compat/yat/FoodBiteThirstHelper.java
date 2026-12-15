package dimblend.experience.compat.yat;

import dev.minhnh.yetanotherthirst.compat.ThirstCompat;
import dev.minhnh.yetanotherthirst.core.item.DrinkableItem;
import dev.minhnh.yetanotherthirst.core.purity.WaterPurity;
import dev.minhnh.yetanotherthirst.core.thirst.ThirstState;
import dev.minhnh.yetanotherthirst.core.thirst.ThirstStorage;
import dev.minhnh.yetanotherthirst.core.thirst.ThirstValue;
import dev.minhnh.yetanotherthirst.core.thirst.ThirstValues;
import java.util.Optional;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.fml.ModList;

/**
 * YAT 口渴补算入口：可放置的多口菜品方块（森罗厨房 / 幽匿 / 动态结构）直接调用
 * {@code Player#getFoodData().eat(IF)V}，从不触发 {@code LivingEntityUseItemEvent.Finish}，
 * 因此 YAT 的 {@code ThirstEvents.onItemFinished} 不会执行，菜品吃下去只回饥饿不回口渴。
 *
 * <p>本类按与 YAT {@code onItemFinished} 相同的运行期路径补发一口口渴：</p>
 * <ol>
 *   <li>{@code ThirstCompat.usesExternalThirst(player)}（Tough As Nails 接管时 YAT 自己也不生效）；</li>
 *   <li>{@code ThirstValues.get(new ItemStack(item))} 查规则表合并后的 DRINKS/FOODS；</li>
 *   <li>{@code WaterPurity.givePurityEffects(player, stack)} 通过后
 *       {@code ThirstStorage.get(player).drink(thirst, quenched)}；</li>
 *   <li>{@code ThirstStorage.sync(serverPlayer)} 同步客户端。</li>
 * </ol>
 *
 * <p>目标菜品方块的 {@code eat} 字节码里没有 {@code LivingEntityUseItemEvent.Finish} 的任何调用，
 * 不存在与 YAT 事件路径重复加口渴的问题（仅当目标版本自行改动并触发该事件时才会重复）。</p>
 */
public final class FoodBiteThirstHelper {

    private static final String YAT_MOD_ID = "yet_another_thirst";
    private static final String BITES_PROPERTY = "bites";
    private static final int DEFAULT_MAX_BITES = 1;

    /**
     * DECISION_PENDING(c5c6_foodbite_per_bite): default full Rule A per bite.
     *
     * <p>{@code false}：每一口都按整道菜的规则值给（4/5）。{@code true}：把整道菜的规则值
     * 按 {@code maxBites} 均摊到每一口（向下取整，余数舍弃，见 {@link #computeBiteHydration}）。
     * 改这里即可切换，无需改 mixin 或调用点。</p>
     */
    public static final boolean SPLIT_ACROSS_BITES = false;

    /** Result of {@link #computeBiteHydration}: the thirst/quenched granted by one bite. */
    public record Hydration(int thirst, int quenched) {
    }

    /**
     * Pure hydration arithmetic for one bite of a multi-bite dish.
     *
     * <p>Negative base values are clamped to {@code 0}. A non-positive {@code maxBites} is treated
     * as {@code 1} (whole dish in one bite). When {@code splitAcrossBites} is {@code true} and
     * {@code maxBites > 1}, each value is divided by the bite count with floor division; the
     * remainder is dropped so a dish never over-hydrates across its bites.</p>
     */
    public static Hydration computeBiteHydration(int baseThirst, int baseQuenched, int maxBites,
                                                 boolean splitAcrossBites) {
        int thirst = Math.max(0, baseThirst);
        int quenched = Math.max(0, baseQuenched);
        if (!splitAcrossBites) {
            return new Hydration(thirst, quenched);
        }
        int bites = Math.max(1, maxBites);
        if (bites == 1) {
            return new Hydration(thirst, quenched);
        }
        return new Hydration(thirst / bites, quenched / bites);
    }

    /**
     * Max bite count derived from the block's {@code bites} integer property (cookery's property is
     * created with range {@code 0..maxBites}; sculk shares a {@code 0..7} property). Falls back to
     * {@code 1} when the block has no {@code bites} property.
     */
    public static int resolveMaxBites(BlockState state) {
        if (state == null) {
            return DEFAULT_MAX_BITES;
        }
        for (Property<?> property : state.getProperties()) {
            if (!BITES_PROPERTY.equals(property.getName()) || !(property instanceof IntegerProperty bites)) {
                continue;
            }
            int max = DEFAULT_MAX_BITES;
            for (int possible : bites.getPossibleValues()) {
                if (possible > max) {
                    max = possible;
                }
            }
            return max;
        }
        return DEFAULT_MAX_BITES;
    }

    /**
     * Called after a {@code FoodData#eat(IF)V} on a placeable food bite block. Safe on both sides:
     * only server players get hydration applied. Deliberately keeps YAT types inside the nested
     * {@link YatBridge} so this class can be loaded by pure unit tests without YAT on the classpath.
     */
    public static void onFoodBite(Player player, BlockState state) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        if (player.level().isClientSide()) {
            return;
        }
        if (state == null || !ModList.get().isLoaded(YAT_MOD_ID)) {
            return;
        }
        Item item = state.getBlock().asItem();
        if (item == null || item == Items.AIR) {
            return;
        }
        YatBridge.apply(serverPlayer, item, resolveMaxBites(state));
    }

    private FoodBiteThirstHelper() {
    }

    /** Isolated holder for YAT classes so the outer helper loads without YAT on the classpath. */
    private static final class YatBridge {

        private static void apply(ServerPlayer player, Item item, int maxBites) {
            if (item instanceof DrinkableItem) {
                return;
            }
            if (ThirstCompat.usesExternalThirst(player)) {
                return;
            }
            ItemStack stack = new ItemStack(item);
            Optional<ThirstValue> value = ThirstValues.get(stack);
            if (value.isEmpty()) {
                return;
            }
            if (WaterPurity.givePurityEffects(player, stack)) {
                Hydration hydration = computeBiteHydration(
                        value.get().thirst(), value.get().quenched(), maxBites, SPLIT_ACROSS_BITES);
                if (hydration.thirst() > 0 || hydration.quenched() > 0) {
                    ThirstState state = ThirstStorage.get(player);
                    state.drink(hydration.thirst(), hydration.quenched());
                }
            }
            ThirstStorage.sync(player);
        }

        private YatBridge() {
        }
    }
}
