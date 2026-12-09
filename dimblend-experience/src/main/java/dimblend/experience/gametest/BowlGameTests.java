package dimblend.experience.gametest;

import dimblend.experience.compat.bowls.CeramicBowls;
import dimblend.experience.compat.bowls.PlacedBowlData;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SuspiciousStewRecipe;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

@PrefixGameTestTemplate(false)
public final class BowlGameTests {
    private static final String NS = "dimblend_experience";
    private static final BlockPos TEST_POS = new BlockPos(1, 2, 1);

    private BowlGameTests() {}

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void ceramicSuspiciousStew(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SuspiciousStewRecipe recipe = (SuspiciousStewRecipe) level.getRecipeManager()
                .byKey(ResourceLocation.parse("minecraft:suspicious_stew")).orElseThrow().value();
        CraftingInput input = CraftingInput.of(2, 2, List.of(Items.BROWN_MUSHROOM.getDefaultInstance(),
                Items.RED_MUSHROOM.getDefaultInstance(), Items.POPPY.getDefaultInstance(), CeramicBowls.emptyBowl(1)));
        helper.assertTrue(recipe.matches(input, level), "迷之炖菜接受陶碗");
        ItemStack stew = recipe.assemble(input, level.registryAccess());
        helper.assertTrue(CeramicBowls.isMarked(stew), "新成品带陶碗标记");
        helper.assertTrue(stew.has(DataComponents.SUSPICIOUS_STEW_EFFECTS), "保留迷之炖菜的花朵效果");
        helper.assertTrue(recipe.getRemainingItems(input).stream().allMatch(ItemStack::isEmpty), "单只陶碗进入成品");
        var registries = level.registryAccess();
        ItemStack saved = ItemStack.parse(registries, stew.saveOptional(registries)).orElseThrow();
        helper.assertTrue(ItemStack.isSameItemSameComponents(stew, saved), "存档保留陶碗和炖菜效果");
        RegistryFriendlyByteBuf network = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        try {
            ItemStack.STREAM_CODEC.encode(network, stew);
            helper.assertTrue(ItemStack.isSameItemSameComponents(stew, ItemStack.STREAM_CODEC.decode(network)),
                    "网络同步保留陶碗和炖菜效果");
        } finally {
            network.release();
        }
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)
    public static final class Cookery {
        @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
        public static void riceBowlReturnsTheExtraCeramic(GameTestHelper helper) {
            ServerLevel level = helper.getLevel();
            var recipe = level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING).stream()
                    .map(RecipeHolder::value)
                    .filter(value -> value.getClass().getSimpleName().equals("RiceBowlRecipe"))
                    .findFirst().orElseThrow();
            List<ItemStack> ingredients = recipe.getIngredients().stream()
                    .map(ingredient -> CeramicBowls.mark(ingredient.getItems()[0])).toList();
            CraftingInput input = CraftingInput.of(2, 1, ingredients);
            helper.assertTrue(recipe.matches(input, level), "配方接受标记米饭与菜");
            helper.assertTrue(CeramicBowls.isMarked(recipe.assemble(input, level.registryAccess())), "成品保留一只陶碗");
            int returned = recipe.getRemainingItems(input).stream().filter(CeramicBowls::isEmptyCeramic)
                    .mapToInt(ItemStack::getCount).sum();
            helper.assertTrue(returned == 1, "双陶碗输入退回一只陶碗");
            helper.succeed();
        }

        @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
        public static void placedPlatterPreservesAndClearsMarker(GameTestHelper helper) {
            ServerLevel level = helper.getLevel();
            BlockPos pos = helper.absolutePos(TEST_POS);
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            Block platter = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kaleidoscope_cookery:apple_platter"));
            ItemStack stack = CeramicBowls.mark(new ItemStack(platter));
            ServerPlayer player = GameTestPlayers.create(helper, GameType.SURVIVAL, Vec3.atCenterOf(pos.above()));
            List<ServerPlayer> players = new ArrayList<>(List.of(player));
            try {
                player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                BlockPlaceContext context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, stack,
                        new BlockHitResult(Vec3.atCenterOf(pos.below()), Direction.UP, pos.below(), false));
                helper.assertTrue(((BlockItem) stack.getItem()).place(context).consumesAction(), "摆出果盘");
                BlockState placed = level.getBlockState(pos);
                helper.assertTrue(PlacedBowlData.ceramic(level, pos, placed), "放置记录陶碗");
                helper.assertTrue(CeramicBowls.isMarked(platter.getCloneItemStack(level, pos, placed)),
                        "选取方块保留陶碗");
                List<ItemStack> drops = Block.getDrops(placed, level, pos, null);
                helper.assertTrue(drops.size() == 1 && CeramicBowls.isMarked(drops.getFirst()),
                        "完整果盘掉落一份带标记的果盘");
                level.removeBlock(pos, false);
                helper.assertTrue(!PlacedBowlData.get(level).contains(pos, PlacedBowlData.id(placed)),
                        "移除后清理记录");
                level.setBlockAndUpdate(pos, placed);
                helper.assertTrue(!PlacedBowlData.ceramic(level, pos, placed), "同位置重新放置没有旧碗标记");
                helper.succeed();
            } finally {
                GameTestPlayers.removeAll(helper, players);
            }
        }
    }

    @PrefixGameTestTemplate(false)
    public static final class Rack {
        @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
        public static void legacyRackAndAutomation(GameTestHelper helper) {
            ServerLevel level = helper.getLevel();
            BlockPos pos = helper.absolutePos(TEST_POS);
            Block rack = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kaleidoscope_chinesefood:bowl_stack"));
            level.setBlockAndUpdate(pos, rack.defaultBlockState());
            BlockEntity entity = level.getBlockEntity(pos);
            ItemStackHandler legacy = new ItemStackHandler(1);
            legacy.setStackInSlot(0, new ItemStack(Items.BOWL, 2));
            CompoundTag tag = new CompoundTag();
            tag.put("Inventory", legacy.serializeNBT(level.registryAccess()));
            entity.loadWithComponents(tag, level.registryAccess());

            IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, Direction.UP);
            helper.assertTrue(!handler.isItemValid(0, Items.BOWL.getDefaultInstance()), "盘架拒收木碗");
            helper.assertTrue(handler.isItemValid(0, CeramicBowls.emptyBowl(1)), "盘架接受陶碗");
            ItemStack extracted = handler.extractItem(0, 2, false);
            helper.assertTrue(CeramicBowls.isEmptyCeramic(extracted) && extracted.getCount() == 2,
                    "旧库存全部转成陶碗并通过原能力取出");
            helper.assertTrue(handler.extractItem(0, 1, false).isEmpty(), "旧库存只取出一次");
            helper.succeed();
        }
    }
}
