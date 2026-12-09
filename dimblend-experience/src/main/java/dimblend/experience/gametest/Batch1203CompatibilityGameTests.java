package dimblend.experience.gametest;

import java.util.ArrayList;
import java.util.List;

import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 1203 批次三个兼容修正的实装 GameTest（namespace {@code dimblend_compat_batch}）。
 *
 * <p>两个入口按目标模组是否在场分别注册（见 {@code DimBlend#onRegisterGameTests}）：
 * 缺模组时连类都不注册，不会留下 SKIP 假绿。</p>
 */
public final class Batch1203CompatibilityGameTests {

    private static final String NS = "dimblend_compat_batch";
    private static final BlockPos MID = new BlockPos(1, 1, 1);

    /** 粗深银块：石镐档（需要 eternal_starlight 在场）。 */
    @PrefixGameTestTemplate(false)
    public static final class RawDeepsilver {

        private static final ResourceLocation RAW_DEEPSILVER_BLOCK =
                ResourceLocation.parse("eternal_starlight:raw_deepsilver_block");

        /** 五种深银矿与粗深银块同档的对照 id（成品块 deepsilver_block 属铁镐档，不在此列）。 */
        private static final List<String> STONE_TIER_ORES = List.of(
                "grimstone_deepsilver_ore",
                "voidstone_deepsilver_ore",
                "eternal_ice_deepsilver_ore",
                "haze_ice_deepsilver_ore",
                "packed_nightfall_mud_deepsilver_ore");

        /**
         * 标签归属 + 工具档位。
         *
         * <p>{@code isCorrectToolForDrops} 就是 {@code requiresCorrectToolForDrops} 的战利品条件
         * （{@code HasCorrectToolForDrops}）判定的同一个方法，所以它等价于"这种镐能不能挖出东西"。</p>
         */
        @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
        public static void rawDeepsilverIsStoneTier(GameTestHelper helper) {
            Block raw = BuiltInRegistries.BLOCK.get(RAW_DEEPSILVER_BLOCK);
            helper.assertTrue(raw != Blocks.AIR, "eternal_starlight:raw_deepsilver_block 必须存在");
            BlockState state = raw.defaultBlockState();
            helper.assertTrue(state.is(BlockTags.MINEABLE_WITH_PICKAXE), "粗深银块必须在 mineable/pickaxe 里");
            helper.assertTrue(state.is(BlockTags.NEEDS_STONE_TOOL), "粗深银块必须在 needs_stone_tool 里");
            helper.assertTrue(!Items.WOODEN_PICKAXE.getDefaultInstance().isCorrectToolForDrops(state),
                    "木镐不该能挖粗深银块");
            helper.assertTrue(Items.STONE_PICKAXE.getDefaultInstance().isCorrectToolForDrops(state),
                    "石镐必须能挖粗深银块");
            helper.assertTrue(Items.IRON_PICKAXE.getDefaultInstance().isCorrectToolForDrops(state),
                    "铁镐必须能挖粗深银块");

            for (String ore : STONE_TIER_ORES) {
                BlockState oreState = BuiltInRegistries.BLOCK.get(
                        ResourceLocation.parse("eternal_starlight:" + ore)).defaultBlockState();
                helper.assertTrue(oreState.is(BlockTags.MINEABLE_WITH_PICKAXE) && oreState.is(BlockTags.NEEDS_STONE_TOOL),
                        ore + " 是石镐档对照，必须同在这两个标签里");
            }
            helper.succeed();
        }

        /**
         * 真实战利品表判定：木镐无掉落，石镐掉一块粗深银块，空手同样无掉落。
         *
         * <p>必须走真实的挖掘路径：工具档位不是战利品表给的，而是
         * {@code ServerPlayerGameMode#destroyBlock} 先用 {@code Player#hasCorrectToolForDrops}
         * （读<b>选中槽</b>那件工具）判一次，够了才调 {@code Block#playerDestroy} 掉东西。
         * 所以这里把工具塞进选中槽再真挖：空手 / 木镐零掉落，石镐恰好一块。
         * （{@code Block#getDrops} 本身不看工具，直接喂它区分不了档位；{@code Level#destroyBlock}
         * 又把 {@code ItemStack.EMPTY} 写死成 {@code LootContextParams.TOOL}，同样不能用。）</p>
         */
        @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
        public static void rawDeepsilverDropsFollowTier(GameTestHelper helper) {
            Block raw = BuiltInRegistries.BLOCK.get(RAW_DEEPSILVER_BLOCK);
            helper.assertTrue(raw != Blocks.AIR, "eternal_starlight:raw_deepsilver_block 必须存在");
            ServerPlayer player = GameTestPlayers.create(helper, GameType.SURVIVAL,
                    Vec3.atCenterOf(helper.absolutePos(MID)));
            // removeAll 末尾会 clear()，必须给可变列表（List.of 是不可变的）。
            List<ServerPlayer> players = new ArrayList<>();
            players.add(player);
            try {
                helper.assertTrue(minedRawDrops(helper, raw, player, ItemStack.EMPTY) == 0,
                        "空手不该挖出粗深银块");
                helper.assertTrue(minedRawDrops(helper, raw, player, new ItemStack(Items.WOODEN_PICKAXE)) == 0,
                        "木镐不该挖出粗深银块");
                int stone = minedRawDrops(helper, raw, player, new ItemStack(Items.STONE_PICKAXE));
                helper.assertTrue(stone == 1, "石镐必须掉一块粗深银块，实际 " + stone);
                helper.succeed();
            } finally {
                GameTestPlayers.removeAll(helper, players);
            }
        }

        /**
         * 摆一块粗深银块、把工具放进选中槽、走玩家挖掘路径，数掉落在地的粗深银块总数。
         * 掉落以 {@code ItemEntity} 落地，所以按实体数而不是背包数。
         */
        private static int minedRawDrops(GameTestHelper helper, Block raw, ServerPlayer player, ItemStack tool) {
            helper.setBlock(MID, raw);
            player.getInventory().setItem(0, tool.copy());
            player.getInventory().selected = 0;
            BlockPos pos = helper.absolutePos(MID);
            player.gameMode.destroyBlock(pos);
            int total = 0;
            for (ItemEntity entity : helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2.0D))) {
                ItemStack stack = entity.getItem();
                if (stack.is(raw.asItem())) {
                    total += stack.getCount();
                }
            }
            return total;
        }

        private RawDeepsilver() {
        }
    }

    /** 森罗厨房米饭按碗型返还容器。 */
    @PrefixGameTestTemplate(false)
    public static final class CookedRice {

        private static final ResourceLocation COOKED_RICE =
                ResourceLocation.parse("kaleidoscope_cookery:cooked_rice");

        /** 默认米饭沿用原有营养值。 */
        @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
        public static void cookedRiceDefaultFood(GameTestHelper helper) {
            Item rice = BuiltInRegistries.ITEM.get(COOKED_RICE);
            helper.assertTrue(rice != Items.AIR, "kaleidoscope_cookery:cooked_rice 必须存在");
            FoodProperties food = rice.getDefaultInstance().get(DataComponents.FOOD);
            helper.assertTrue(food != null, "米饭必须还带 FOOD 组件");
            helper.assertTrue(food.usingConvertsTo().isEmpty(), "默认米饭不返木碗");
            helper.assertTrue(food.nutrition() == 6, "营养值必须保持 6，实际 " + food.nutrition());
            helper.assertTrue(Math.abs(food.saturation() - 12.0F) < 1.0E-4F,
                    "饱和度必须保持 12.0，实际 " + food.saturation());
            helper.succeed();
        }

        /** 生存玩家吃完：最后一格手里变成一只碗，余栈时碗进背包，两种情况都只有一只。 */
        @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
        public static void cookedRiceReturnsExactlyOneBowl(GameTestHelper helper) {
            Item rice = BuiltInRegistries.ITEM.get(COOKED_RICE);
            helper.assertTrue(rice != Items.AIR, "kaleidoscope_cookery:cooked_rice 必须存在");
            ServerPlayer player = GameTestPlayers.create(helper, GameType.SURVIVAL,
                    Vec3.atCenterOf(helper.absolutePos(MID)));
            // removeAll 末尾会 clear()，必须给可变列表（List.of 是不可变的）。
            List<ServerPlayer> players = new ArrayList<>();
            players.add(player);
            try {
                player.getInventory().clearContent();
                ItemStack unmarked = new ItemStack(rice);
                helper.assertTrue(unmarked.finishUsingItem(helper.getLevel(), player).isEmpty(),
                        "未标记米饭吃完后手中不留碗");
                helper.assertTrue(bowlCount(player) == 0, "未标记米饭不返碗");
                if (CeramicBowls.emptyBowl(1).isEmpty()) {
                    helper.succeed();
                    return;
                }
                ItemStack single = CeramicBowls.mark(new ItemStack(rice));
                ItemStack afterSingle = single.finishUsingItem(helper.getLevel(), player);
                helper.assertTrue(CeramicBowls.isEmptyCeramic(afterSingle) && afterSingle.getCount() == 1,
                        "最后一份陶碗米饭吃完后返回一只陶碗，实际 " + afterSingle);
                helper.assertTrue(bowlCount(player) == 0, "不该额外塞一只碗进背包");

                ItemStack three = CeramicBowls.mark(new ItemStack(rice, 3));
                ItemStack afterThree = three.finishUsingItem(helper.getLevel(), player);
                helper.assertTrue(afterThree.is(rice) && afterThree.getCount() == 2,
                        "余栈必须只剩 2 个米饭，实际 " + afterThree);
                helper.assertTrue(bowlCount(player) == 1, "余栈那次也只补一只碗，实际 " + bowlCount(player));
                helper.succeed();
            } finally {
                GameTestPlayers.removeAll(helper, players);
            }
        }

        private static int bowlCount(ServerPlayer player) {
            int total = 0;
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                ItemStack stack = player.getInventory().getItem(slot);
                if (stack.is(Items.BOWL) || CeramicBowls.isEmptyCeramic(stack)) {
                    total += stack.getCount();
                }
            }
            return total;
        }

        private CookedRice() {
        }
    }

    private Batch1203CompatibilityGameTests() {
    }
}
