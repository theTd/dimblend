package dimblend.experience.loot;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * 玩家手里的自然冰（{@code minecraft:ice}）统一换成脆冰 {@code dimblend_blocks:fragile_ice}。
 *
 * <p>1207 的掉落侧（空 loot table + {@code NaturalIceDropGuardMixin} +
 * {@link FragileIceInsteadOfIceLootModifier}）已经保证“世界里掉出来的冰”都是脆冰；本类补的是
 * 最后一段：玩家从任何别的来源（结构箱、模组机器、旧存档、{@code /give}、别人丢在地上的堆）
 * 拿到的 {@code minecraft:ice}，一旦进入拾取流程或停留背包就换掉。浮冰/蓝冰/脆冰本身一律不动。</p>
 *
 * <h2>两条入口的分工</h2>
 * <ol>
 *   <li>{@link ItemEntityPickupEvent.Pre}：只登记“这个玩家本 tick 刚捡了冰”，不改
 *       {@code ItemEntity}（为什么不能改见下节）。</li>
 *   <li>{@link PlayerTickEvent.Post}：拾取登记过的玩家当 tick 立刻兜底换掉刚进包的冰；其余来源
 *       （合成、交易、容器转移、旧存档）每 {@link #SWEEP_INTERVAL} tick 扫一遍背包 41 槽 + 光标。</li>
 * </ol>
 *
 * <h2>为什么 Pre 不能直接把实体堆换成脆冰（NeoForge 21.1.249 实证）</h2>
 * <p>{@code ItemEntity#playerTouch} 在派发 Pre 事件**之前**就把 {@code ItemStack itemstack = this.getItem()}
 * 抓进局部变量，事件之后执行的是 {@code entity.getInventory().add(itemstack)}——用的是那份旧引用。
 * {@code ItemEntityPickupEvent#getItemEntity()} 的 javadoc 因此明确写着 “consumers of this event must
 * not call {@code ItemEntity#setItem(ItemStack)}, as it will incur undefined behavior”。按字面照做
 * （Pre 里 {@code setItem(脆冰堆)}）会留下一条真实的刷物品路径：背包只收得下 k 个时，原版把旧堆
 * 减到 N-k 后并不写回实体，实体上仍是我们换上去的脆冰 N 个，世界里凭空多 k 个。所以这里只登记，
 * 实际替换放在“物品确实进包之后”。</p>
 *
 * <p>登记与兜底在同一 tick 内完成：{@code Player#tick()} 先 {@code super.tick()}（{@code aiStep}
 * 里触发拾取），末尾才 fire {@link PlayerTickEvent.Post}，所以玩家看到的是“捡起来就是脆冰”，
 * 不存在背包里先摆一 tick 原版冰的窗口。</p>
 *
 * <h2>边界</h2>
 * <ul>
 *   <li>只在服务端改（Pre 本身只发服务端；tick 只认 {@link ServerPlayer}）。</li>
 *   <li>创造模式整条跳过：建造者/管理员仍可持有并放置自然冰。</li>
 *   <li>脆冰未注册（只装 experience 的服务器）时一律空转，不把冰变成空气。</li>
 *   <li>热路径零分配：先 {@code stack.isEmpty() || !stack.is(Items.ICE)} 早退，只有命中候选才做
 *       注册表查找与 {@link FragileIcePickupRules} 判定；背包兜底就地 {@code setItem} 保槽位下标，
 *       不搬动任何格，菜单/载具容器绑定都不受影响。</li>
 *   <li>背包里已有一堆脆冰时，新捡的冰不会并进去（它进包时还是原版冰，和脆冰不同物品），
 *       转换后就地成为第二堆脆冰，等后续拾取/整理的正常合并逻辑收拢——换成合并会移动槽位，
 *       代价远大于收益。</li>
 * </ul>
 */
public final class FragileIcePickupConversion {

    private static final ResourceLocation FRAGILE_ICE_ID =
            ResourceLocation.parse(FragileIceLootRules.FRAGILE_ICE_ID);

    /** 非拾取来源（合成、交易、容器转移、旧存档）的周期兜底间隔（tick）。 */
    private static final int SWEEP_INTERVAL = 10;

    /** 本 tick 刚发生冰拾取的玩家；由 Pre 登记、同一 tick 的 Post 消费，规模受在线人数约束。 */
    private static final Set<UUID> PENDING_PICKUP = new HashSet<>();

    private FragileIcePickupConversion() {
    }

    /** 由 {@code DimBlend} 构造期挂到游戏总线；注册表/创造模式检查留在每次调用里（加载顺序无关）。 */
    public static void register(IEventBus bus) {
        bus.addListener((ItemEntityPickupEvent.Pre event) -> onItemEntityPickup(event));
        bus.addListener((PlayerTickEvent.Post event) -> onPlayerTick(event));
    }

    private static void onItemEntityPickup(ItemEntityPickupEvent.Pre event) {
        Player player = event.getPlayer();
        if (player.level().isClientSide() || player.hasInfiniteMaterials()) {
            return;
        }
        ItemEntity entity = event.getItemEntity();
        ItemStack stack = entity.getItem();
        if (stack.isEmpty() || !stack.is(Items.ICE) || registeredFragileIce() == null) {
            return;
        }
        PENDING_PICKUP.add(player.getUUID());
    }

    /**
     * 每 tick 兜底：拾取路径当 tick 立刻换，其它来源每 {@code SWEEP_INTERVAL} tick 扫一次。
     *
     * <p>公开是为了让 GameTest 能像 {@code MultimeterSeasonSync#onPlayerTick} 那样直接喂一个
     * {@code PlayerTickEvent.Post}，不必把没进世界的替身玩家丢进全局总线。</p>
     */
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        boolean justPickedUp = PENDING_PICKUP.remove(player.getUUID());
        if (justPickedUp || player.tickCount % SWEEP_INTERVAL == 0) {
            convertPlayerInventory(player);
        }
    }

    /**
     * 把该玩家背包 41 槽与光标上的 {@code minecraft:ice} 就地换成脆冰；返回是否真的改过东西。
     *
     * <p>就地 {@code setItem} 不移动任何格：槽位下标、菜单绑定、Sable 载具里的容器都保持不变；
     * 改完统一 {@code inventory.setChanged()} + {@code containerMenu#broadcastChanges()} 同步客户端。</p>
     */
    public static boolean convertPlayerInventory(ServerPlayer player) {
        if (player.hasInfiniteMaterials()) {
            return false;
        }
        boolean changed = false;
        Inventory inventory = player.getInventory();
        int size = inventory.getContainerSize();
        for (int slot = 0; slot < size; slot++) {
            ItemStack stack = inventory.getItem(slot);
            Item fragileIce = fragileIceFor(player, stack);
            if (fragileIce == null) {
                continue;
            }
            inventory.setItem(slot, stack.transmuteCopy(fragileIce, stack.getCount()));
            changed = true;
        }
        ItemStack carried = player.containerMenu.getCarried();
        Item carriedFragileIce = fragileIceFor(player, carried);
        if (carriedFragileIce != null) {
            player.containerMenu.setCarried(carried.transmuteCopy(carriedFragileIce, carried.getCount()));
            changed = true;
        }
        if (changed) {
            inventory.setChanged();
            player.containerMenu.broadcastChanges();
        }
        return changed;
    }

    /** 这堆物品的脆冰目标；不需要换时返回 {@code null}（热路径只做两次引用/类型比较）。 */
    @Nullable
    private static Item fragileIceFor(Player player, ItemStack stack) {
        if (stack.isEmpty() || !stack.is(Items.ICE)) {
            return null;
        }
        Item fragileIce = registeredFragileIce();
        if (fragileIce == null) {
            return null;
        }
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (itemId == null
                || !FragileIcePickupRules.shouldConvert(itemId.toString(), true, player.hasInfiniteMaterials())) {
            return null;
        }
        return fragileIce;
    }

    /** {@code BuiltInRegistries.ITEM} 是 DefaultedRegistry：缺 key 时 {@code get} 会回 AIR，必须先判 containsKey。 */
    @Nullable
    private static Item registeredFragileIce() {
        if (!BuiltInRegistries.ITEM.containsKey(FRAGILE_ICE_ID)) {
            return null;
        }
        return BuiltInRegistries.ITEM.get(FRAGILE_ICE_ID);
    }
}
