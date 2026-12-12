package dimblend.experience.advancement;

import dimblend.blocks.api.FragileStoneFormedEvent;
import dimblend.blocks.api.LavaSourceQuenchedEvent;
import dimblend.blocks.api.PullRingPulledEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.NeoForge;

public final class DblBlockEventListeners {
    /** 只有易碎<b>圆石</b>点亮「nope」；易碎石头（水+岩浆、浇岩浆流）不算。 */
    private static final ResourceLocation FRAGILE_COBBLESTONE =
            ResourceLocation.fromNamespaceAndPath("dimblend_blocks", "fragile_cobblestone");

    private DblBlockEventListeners() {
    }

    public static void register() {
        Listeners.register();
    }

    private static final class Listeners {
        private static void register() {
            NeoForge.EVENT_BUS.addListener(Listeners::onFragileStoneFormed);
            NeoForge.EVENT_BUS.addListener(Listeners::onPullRingPulled);
            NeoForge.EVENT_BUS.addListener(Listeners::onLavaSourceQuenched);
        }

        private static void onFragileStoneFormed(FragileStoneFormedEvent event) {
            // 事件对圆石与石头都发（FragileFluidResults / WaterBucketLavaQuench）；
            // 成就文案是「没有圆石生万物」，只认 fragile_cobblestone。
            if (!FRAGILE_COBBLESTONE.equals(BuiltInRegistries.BLOCK.getKey(event.getState().getBlock()))) {
                return;
            }
            DblNearbyPlayers.forEachWithin(event.getLevel(), event.getPos(), 4.0,
                    player -> DblAdvancements.award(player, DblAdvancements.NOPE_COBBLE,
                            DblAdvancements.CRITERION_FRAGILE_STONE_FORMED));
        }

        private static void onPullRingPulled(PullRingPulledEvent event) {
            var player = event.getPlayer();
            PullRingHornTracker.forServer(event.getLevel().getServer()).recordPull(
                    player.getUUID(), event.getLevel().getServer().getTickCount());
        }

        /** 蓝冰 / 水桶把岩浆源头固化成黑曜石：只从带玩家的两处源头固化点发布。 */
        private static void onLavaSourceQuenched(LavaSourceQuenchedEvent event) {
            DblAdvancements.award(event.getPlayer(), DblAdvancements.NOT_COOL_MAN,
                    DblAdvancements.CRITERION_QUENCHED_LAVA_SOURCE);
        }
    }
}
