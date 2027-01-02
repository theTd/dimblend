package dimblend.experience.exploration;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * 暮色森林 3 级保管符咒自动拆解：玩家在任意槽位（主背包 36 格、副手、盔甲栏、Curios
 * {@code charm} 槽）持有 {@code twilightforest:charm_of_keeping_3} 时，立即按 1 → 4
 * 自动替换为 {@code twilightforest:charm_of_keeping_2}，装不下的部分安全掉落在脚下不吞物品。
 *
 * <p>零暮色森林编译依赖：按注册名惰性查表，缺模组时整条监听自动空转。</p>
 */
public final class CharmOfKeepingEvents {

    private static final ResourceLocation CHARM_2_KEY = ResourceLocation.parse(CharmOfKeepingRules.CHARM_2_ID);
    private static final ResourceLocation CHARM_3_KEY = ResourceLocation.parse(CharmOfKeepingRules.CHARM_3_ID);

    public static void register() {
        NeoForge.EVENT_BUS.addListener(CharmOfKeepingEvents::onPlayerTick);
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isRemoved()) {
            return;
        }
        if (!BuiltInRegistries.ITEM.containsKey(CHARM_3_KEY) || !BuiltInRegistries.ITEM.containsKey(CHARM_2_KEY)) {
            return;
        }
        Item charm3 = BuiltInRegistries.ITEM.get(CHARM_3_KEY);
        Item charm2 = BuiltInRegistries.ITEM.get(CHARM_2_KEY);

        Inventory inv = player.getInventory();
        int convertedSourceCount = 0;
        int preferredMainSlot = -1;
        boolean freedOffhand = false;

        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack stack = inv.items.get(i);
            if (!stack.isEmpty() && stack.is(charm3)) {
                convertedSourceCount += stack.getCount();
                inv.items.set(i, ItemStack.EMPTY);
                if (preferredMainSlot < 0) {
                    preferredMainSlot = i;
                }
            }
        }
        for (int i = 0; i < inv.offhand.size(); i++) {
            ItemStack stack = inv.offhand.get(i);
            if (!stack.isEmpty() && stack.is(charm3)) {
                convertedSourceCount += stack.getCount();
                inv.offhand.set(i, ItemStack.EMPTY);
                freedOffhand = true;
            }
        }
        for (int i = 0; i < inv.armor.size(); i++) {
            ItemStack stack = inv.armor.get(i);
            if (!stack.isEmpty() && stack.is(charm3)) {
                convertedSourceCount += stack.getCount();
                inv.armor.set(i, ItemStack.EMPTY);
            }
        }
        convertedSourceCount += CuriosCharmSlot.extractAll(player, charm3);

        if (convertedSourceCount <= 0) {
            return;
        }

        int remaining = CharmOfKeepingRules.convertCharm3Count(convertedSourceCount);
        int maxStack = Math.max(1, new ItemStack(charm2).getMaxStackSize());

        if (preferredMainSlot >= 0 && remaining > 0 && inv.items.get(preferredMainSlot).isEmpty()) {
            int put = Math.min(remaining, maxStack);
            inv.items.set(preferredMainSlot, new ItemStack(charm2, put));
            remaining -= put;
        } else if (freedOffhand && remaining > 0 && inv.offhand.get(0).isEmpty()) {
            int put = Math.min(remaining, maxStack);
            inv.offhand.set(0, new ItemStack(charm2, put));
            remaining -= put;
        }

        while (remaining > 0) {
            int batch = Math.min(remaining, maxStack);
            ItemStack grant = new ItemStack(charm2, batch);
            if (!inv.add(grant) && !grant.isEmpty()) {
                player.drop(grant, false);
            }
            remaining -= batch;
        }

        inv.setChanged();
        player.containerMenu.broadcastChanges();
    }

    private CharmOfKeepingEvents() {
    }
}
