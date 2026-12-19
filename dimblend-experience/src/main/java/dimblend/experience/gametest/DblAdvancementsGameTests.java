package dimblend.experience.gametest;

import com.mojang.authlib.GameProfile;
import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.advancement.DblRootJsonFallback;
import dimblend.experience.mixin.PlayerListProbeDataAccessor;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.ServerAdvancementManager;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@PrefixGameTestTemplate(false)
public final class DblAdvancementsGameTests {
    private DblAdvancementsGameTests() {
    }

    @GameTest(template = "empty", templateNamespace = DblAdvancements.MOD_ID, batch = "dbl_advancements")
    public static void dblTabLoadsBeforeAnyAdvancementsAreEarned(GameTestHelper helper) {
        ServerAdvancementManager manager = helper.getLevel().getServer().getAdvancements();
        AdvancementHolder root = requireAdvancement(helper, manager, DblAdvancements.ROOT_ID);
        helper.assertTrue(root.value().parent().isEmpty(), "DBL root must be a root advancement");
        var display = root.value().display().orElseThrow();
        var railwaysIcon = DblRootJsonFallback.RAILWAYS_ROOT_ICON;
        if (BuiltInRegistries.ITEM.containsKey(railwaysIcon)) {
            helper.assertTrue(display.getIcon().is(BuiltInRegistries.ITEM.get(railwaysIcon)),
                    "DBL root must keep its Railways icon when installed");
        } else {
            helper.assertTrue(display.getIcon().is(Items.RAIL), "DBL root must fall back to a vanilla rail");
        }

        Set<ResourceLocation> visible = firstSyncedAdvancements(helper.getLevel());
        helper.assertTrue(visible.contains(root.id()), "an unearned DBL root must still be visible");

        for (ResourceLocation id : DblAdvancements.ALL_CHILDREN) {
            AdvancementHolder holder = requireAdvancement(helper, manager, id);
            helper.assertTrue(holder.value().parent().filter(root.id()::equals).isPresent(),
                    id + " must be a direct child of the DBL root");
            DisplayInfo childDisplay = holder.value().display().orElseThrow();
            helper.assertTrue(childDisplay.isHidden(), id + " must have hidden=true (解锁前隐藏)");
            helper.assertTrue(childDisplay.getType() == AdvancementType.CHALLENGE, id + " must be a challenge");
            helper.assertTrue(!visible.contains(id), id + " must stay hidden until it is earned");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = DblAdvancements.MOD_ID, batch = "dbl_advancements")
    public static void awardGrantsCriteriaToPlayersAndSkipsSpectators(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerAdvancementManager manager = level.getServer().getAdvancements();
        ServerPlayer player = probe(level, false);
        ServerPlayer spectator = probe(level, true);
        try {
            assertAward(helper, manager, player, spectator, DblAdvancements.NOPE_COBBLE,
                    DblAdvancements.CRITERION_FRAGILE_STONE_FORMED);
            assertAward(helper, manager, player, spectator, DblAdvancements.LIGHTSABER_COLLECTION,
                    DblAdvancements.CRITERION_COLLECTED_FIVE_LIGHTSABERS);
        } finally {
            dropProbe(player);
            dropProbe(spectator);
        }
        helper.succeed();
    }

    private static void assertAward(GameTestHelper helper, ServerAdvancementManager manager, ServerPlayer player,
                                    ServerPlayer spectator, ResourceLocation id, String criterion) {
        AdvancementHolder holder = requireAdvancement(helper, manager, id);
        helper.assertTrue(!DblAdvancements.award(spectator, id, criterion), id + " must skip spectators");
        helper.assertTrue(!spectator.getAdvancements().getOrStartProgress(holder).isDone(),
                id + " must stay locked for the spectator");
        helper.assertTrue(DblAdvancements.award(player, id, criterion), id + " must accept its custom criterion");
        helper.assertTrue(player.getAdvancements().getOrStartProgress(holder).isDone(), id + " must complete");
        helper.assertTrue(!DblAdvancements.award(player, id, criterion), id + " must award only once");
    }

    private static AdvancementHolder requireAdvancement(GameTestHelper helper, ServerAdvancementManager manager,
                                                        ResourceLocation id) {
        AdvancementHolder holder = manager.get(id);
        helper.assertTrue(holder != null, "missing advancement " + id);
        return holder;
    }

    private static Set<ResourceLocation> firstSyncedAdvancements(ServerLevel level) {
        ServerPlayer player = probe(level, false);
        Set<ResourceLocation> visible = new HashSet<>();
        var cookie = CommonListenerCookie.createInitial(player.getGameProfile(), false);
        player.connection = new ServerGamePacketListenerImpl(level.getServer(),
                new Connection(PacketFlow.SERVERBOUND), player, cookie) {
            @Override
            public void send(Packet<?> packet) {
                if (packet instanceof ClientboundUpdateAdvancementsPacket update) {
                    for (AdvancementHolder holder : update.getAdded()) {
                        visible.add(holder.id());
                    }
                }
            }
        };
        try {
            player.getAdvancements().flushDirty(player);
        } finally {
            dropProbe(player);
        }
        return visible;
    }

    /**
     * 探针不经过 {@code PlayerList#add}，{@code PlayerList#remove} 也就清不到它的进度/统计条目；
     * 这里手动收回两张表并断开假连接，重复跑 GameTest 不会越攒越多。
     */
    private static void dropProbe(ServerPlayer player) {
        if (player == null) {
            return;
        }
        player.getAdvancements().stopListening();
        player.connection = null;
        PlayerListProbeDataAccessor playerList = (PlayerListProbeDataAccessor) player.server.getPlayerList();
        UUID id = player.getUUID();
        playerList.dimblend$advancements().remove(id);
        playerList.dimblend$stats().remove(id);
    }

    private static ServerPlayer probe(ServerLevel level, boolean spectator) {
        String name = spectator ? "dbl_spectator" : "dbl_player";
        return new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), name),
                ClientInformation.createDefault()) {
            @Override
            public boolean isSpectator() {
                return spectator;
            }
        };
    }
}
