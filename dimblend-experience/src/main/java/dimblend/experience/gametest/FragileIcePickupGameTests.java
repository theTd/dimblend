package dimblend.experience.gametest;

import dimblend.experience.loot.FragileIceLootRules;
import dimblend.experience.loot.FragileIcePickupConversion;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 脆冰拾取/背包转换（{@link FragileIcePickupConversion}）的 GameTest。
 *
 * <p>夹具要求 {@code dimblend_blocks:fragile_ice} 已在物品注册表：该类在
 * {@code DimBlend#onRegisterGameTests} 里与 {@code Batch1207LootAndIceGameTests} 同一
 * {@code ModList.isLoaded("dimblend_blocks")} 门控注册，只装 experience 的服务器不会跑，
 * 也就不会因为缺脆冰而假红。</p>
 *
 * <p>直接调 {@code ItemEntity#playerTouch} 走的是原版服务端拾取块（{@code Player#aiStep}
 * 的碰撞只是它的入口），不需要真跑实体物理；tick 兜底按 {@code MultimeterGameTests} 的既有
 * 写法直接喂一个 {@link PlayerTickEvent} 给公开的 handler，避免把没进世界的替身玩家丢进
 * 全局总线、连带跑别的模组的 PlayerTick 监听。</p>
 */
@PrefixGameTestTemplate(false)
public final class FragileIcePickupGameTests {

    private static final String CUSTOM_NAME = "fragile-ice-pickup-fixture";

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "batch_1207")
    public static void pickedUpNaturalIceBecomesFragileIceInTheSameTick(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Item fragileIce = requireFragileIce(helper);
        ServerPlayer player = survivalPlayer(helper);
        // 避开 onPlayerTick 的周期兜底（tickCount % 10 == 0），让本用例只证明
        // “Pre 登记 → 同一 tick 的 Post 立刻换掉”这条路径。
        player.tickCount = 7;
        ItemStack ice = new ItemStack(Items.ICE, 5);
        ice.set(DataComponents.CUSTOM_NAME, Component.literal(CUSTOM_NAME));
        ItemEntity entity = new ItemEntity(level, player.getX(), player.getY(), player.getZ(), ice);
        entity.setNoPickUpDelay();
        try {
            entity.playerTouch(player);
            helper.assertTrue(entity.isRemoved(), "the whole stack must be picked up");
            helper.assertTrue(countInInventory(player, Items.ICE) == 5,
                    "vanilla adds the stack captured before the event: natural ice lands in the inventory first");
            helper.assertTrue(countInInventory(player, fragileIce) == 0,
                    "the pickup hook must not produce fragile ice by touching the item entity");

            FragileIcePickupConversion.onPlayerTick(new PlayerTickEvent.Post(player));

            helper.assertTrue(countInInventory(player, Items.ICE) == 0,
                    "the same-tick fallback must remove the ice that just landed");
            helper.assertTrue(countInInventory(player, fragileIce) == 5,
                    "the landed ice must become five fragile ice");
            ItemStack landed = firstStackOf(player, fragileIce);
            helper.assertTrue(CUSTOM_NAME.equals(landed.getHoverName().getString()),
                    "the conversion must keep custom data components");
        } finally {
            entity.discard();
            player.getInventory().clearContent();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "batch_1207")
    public static void creativePlayersKeepNaturalIceOnPickupAndInInventory(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Item fragileIce = requireFragileIce(helper);
        ServerPlayer player = GameTestPlayers.create(helper, GameType.CREATIVE, anchor(helper));
        ItemEntity entity = new ItemEntity(level, player.getX(), player.getY(), player.getZ(),
                new ItemStack(Items.ICE, 3));
        entity.setNoPickUpDelay();
        try {
            entity.playerTouch(player);
            helper.assertTrue(countInInventory(player, Items.ICE) == 3,
                    "a creative player must receive the natural ice stack");
            helper.assertTrue(countInInventory(player, fragileIce) == 0,
                    "a creative pickup must never produce fragile ice");

            player.getInventory().setItem(0, new ItemStack(Items.ICE, 2));
            helper.assertFalse(FragileIcePickupConversion.convertPlayerInventory(player),
                    "the inventory fallback must skip creative players");
            FragileIcePickupConversion.onPlayerTick(new PlayerTickEvent.Post(player));
            helper.assertTrue(player.getInventory().getItem(0).is(Items.ICE)
                            && player.getInventory().getItem(0).getCount() == 2,
                    "creative inventories must keep natural ice untouched");
        } finally {
            entity.discard();
            player.getInventory().clearContent();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "batch_1207")
    public static void inventoryAndCarriedIceConvertInPlaceAndNeverTouchPackedOrBlueIce(GameTestHelper helper) {
        Item fragileIce = requireFragileIce(helper);
        ServerPlayer player = survivalPlayer(helper);
        try {
            helper.assertFalse(FragileIcePickupConversion.convertPlayerInventory(player),
                    "an empty inventory must be a no-op");

            player.getInventory().setItem(0, new ItemStack(Items.ICE, 7));
            player.getInventory().setItem(20, new ItemStack(Items.PACKED_ICE, 2));
            player.containerMenu.setCarried(new ItemStack(Items.ICE, 3));
            helper.assertTrue(FragileIcePickupConversion.convertPlayerInventory(player),
                    "the inventory fallback must report the conversion");

            ItemStack converted = player.getInventory().getItem(0);
            helper.assertTrue(converted.is(fragileIce) && converted.getCount() == 7,
                    "slot 0 must hold seven fragile ice in the same slot");
            helper.assertTrue(player.getInventory().getItem(20).is(Items.PACKED_ICE)
                            && player.getInventory().getItem(20).getCount() == 2,
                    "packed ice must never be converted");
            ItemStack carried = player.containerMenu.getCarried();
            helper.assertTrue(carried.is(fragileIce) && carried.getCount() == 3,
                    "the cursor stack must be converted too");
            helper.assertTrue(countInInventory(player, Items.ICE) == 0,
                    "no natural ice may remain in the inventory");
            helper.assertFalse(FragileIcePickupConversion.convertPlayerInventory(player),
                    "a second pass must find nothing left to convert");

            player.getInventory().setItem(21, new ItemStack(Items.BLUE_ICE, 4));
            helper.assertFalse(FragileIcePickupConversion.convertPlayerInventory(player),
                    "blue ice alone must not trigger a change");
            helper.assertTrue(player.getInventory().getItem(21).is(Items.BLUE_ICE),
                    "blue ice must never be converted");
        } finally {
            player.getInventory().clearContent();
            player.containerMenu.setCarried(ItemStack.EMPTY);
        }
        helper.succeed();
    }

    private static Item requireFragileIce(GameTestHelper helper) {
        ResourceLocation fragileIceId = ResourceLocation.parse(FragileIceLootRules.FRAGILE_ICE_ID);
        helper.assertTrue(BuiltInRegistries.ITEM.containsKey(fragileIceId),
                "fixture requires dimblend_blocks:fragile_ice in the dev runtime");
        Item fragileIce = BuiltInRegistries.ITEM.get(fragileIceId);
        helper.assertTrue(fragileIce != null, "dimblend_blocks:fragile_ice must resolve to an item");
        return fragileIce;
    }

    private static ServerPlayer survivalPlayer(GameTestHelper helper) {
        return GameTestPlayers.create(helper, GameType.SURVIVAL, anchor(helper));
    }

    private static Vec3 anchor(GameTestHelper helper) {
        return Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
    }

    private static int countInInventory(ServerPlayer player, Item item) {
        int total = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static ItemStack firstStackOf(ServerPlayer player, Item item) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(item)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private FragileIcePickupGameTests() {
    }
}
