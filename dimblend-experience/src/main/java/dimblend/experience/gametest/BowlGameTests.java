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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SuspiciousStewRecipe;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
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

import java.lang.reflect.Method;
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

        @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
        public static void potSingleIngredientReturnsBowlByType(GameTestHelper helper) {
            ServerLevel level = helper.getLevel();
            BlockPos pos = helper.absolutePos(TEST_POS);
            Block potBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kaleidoscope_cookery:pot"));
            Item rice = BuiltInRegistries.ITEM.get(ResourceLocation.parse("kaleidoscope_cookery:cooked_rice"));
            helper.assertTrue(potBlock != Blocks.AIR && rice != Items.AIR, "森罗厨房的锅与米饭应已注册");
            Item terracotta = CeramicBowls.emptyBowl(1).getItem();
            helper.assertTrue(terracotta != Items.AIR, "陶碗物品应已注册");
            ServerPlayer survival = GameTestPlayers.create(helper, GameType.SURVIVAL, Vec3.atCenterOf(pos.above()));
            ServerPlayer creative = GameTestPlayers.create(helper, GameType.CREATIVE, Vec3.atCenterOf(pos.above()));
            List<ServerPlayer> players = new ArrayList<>(List.of(survival, creative));
            try {
                // 1) 生存玩家 + 陶碗标记米饭：锅的 getContainerItem 对米饭报 AIR，修复后应返一只陶碗并去掉锅中标记
                Object pot = placePot(helper, level, pos, potBlock);
                ItemStack marked = CeramicBowls.mark(new ItemStack(rice, 2));
                helper.assertTrue(addIngredient(pot, level, survival, marked), "生存玩家放入陶碗米饭应成功");
                helper.assertTrue(countItem(survival, terracotta) == 1,
                        "陶碗米饭应返还一只陶碗，实际 " + countItem(survival, terracotta));
                helper.assertTrue(marked.getCount() == 1, "手里只消耗一件米饭");
                ItemStack stored = potInputs(pot).get(0);
                helper.assertTrue(stored.is(rice) && stored.getCount() == 1, "锅里存入 1 件米饭");
                helper.assertTrue(!CeramicBowls.isMarked(stored), "锅里存的米饭不得带陶碗标记");

                // 2) 创造玩家 + 陶碗标记米饭：不返碗，但同样去标记
                pot = placePot(helper, level, pos, potBlock);
                helper.assertTrue(addIngredient(pot, level, creative, CeramicBowls.mark(new ItemStack(rice))),
                        "创造玩家放入陶碗米饭应成功");
                helper.assertTrue(countItem(creative, terracotta) == 0, "创造模式不返还陶碗");
                helper.assertTrue(!CeramicBowls.isMarked(potInputs(pot).get(0)), "创造放入后锅里也不带标记");

                // 3) 生存玩家 + 无标记米饭（木碗）：不返任何碗
                pot = placePot(helper, level, pos, potBlock);
                helper.assertTrue(addIngredient(pot, level, survival, new ItemStack(rice)), "生存玩家放入无标记米饭应成功");
                helper.assertTrue(countItem(survival, terracotta) == 1, "无标记米饭不返还陶碗");
                ItemStack woodenStored = potInputs(pot).get(0);
                helper.assertTrue(woodenStored.is(rice) && !CeramicBowls.isMarked(woodenStored), "无标记米饭原样存入锅里");

                // 4) 非碗容器照旧：牛奶桶仍返铁桶
                pot = placePot(helper, level, pos, potBlock);
                helper.assertTrue(addIngredient(pot, level, survival, new ItemStack(Items.MILK_BUCKET)), "牛奶桶可放入锅");
                helper.assertTrue(countItem(survival, Items.BUCKET) == 1, "牛奶桶照常返还铁桶");
                helper.succeed();
            } finally {
                GameTestPlayers.removeAll(helper, players);
            }
        }

        @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
        public static void potBulkIngredientsReturnBowlsOnlyForCeramicServings(GameTestHelper helper) {
            ServerLevel level = helper.getLevel();
            BlockPos pos = helper.absolutePos(TEST_POS);
            Block potBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kaleidoscope_cookery:pot"));
            Item rice = BuiltInRegistries.ITEM.get(ResourceLocation.parse("kaleidoscope_cookery:cooked_rice"));
            helper.assertTrue(potBlock != Blocks.AIR && rice != Items.AIR, "森罗厨房的锅与米饭应已注册");
            Item terracotta = CeramicBowls.emptyBowl(1).getItem();
            helper.assertTrue(terracotta != Items.AIR, "陶碗物品应已注册");
            ServerPlayer survival = GameTestPlayers.create(helper, GameType.SURVIVAL, Vec3.atCenterOf(pos.above()));
            ServerPlayer creative = GameTestPlayers.create(helper, GameType.CREATIVE, Vec3.atCenterOf(pos.above()));
            List<ServerPlayer> players = new ArrayList<>(List.of(survival, creative));
            try {
                Object pot = placePot(helper, level, pos, potBlock);
                List<ItemStack> bulk = new ArrayList<>(List.of(
                        CeramicBowls.mark(new ItemStack(rice)),
                        new ItemStack(rice),
                        CeramicBowls.mark(new ItemStack(rice))));
                addAllIngredients(pot, bulk, survival);
                helper.assertTrue(countItem(survival, terracotta) == 2,
                        "三份里两份陶碗米饭应返还两只陶碗，实际 " + countItem(survival, terracotta));
                List<ItemStack> stored = potInputs(pot);
                for (int slot = 0; slot < bulk.size(); slot++) {
                    helper.assertTrue(stored.get(slot).is(rice) && stored.get(slot).getCount() == 1,
                            "第 " + slot + " 槽应存入 1 件米饭");
                    helper.assertTrue(!CeramicBowls.isMarked(stored.get(slot)), "第 " + slot + " 槽米饭不得带陶碗标记");
                }
                helper.assertTrue(CeramicBowls.isMarked(bulk.get(0)) && CeramicBowls.isMarked(bulk.get(2)),
                        "批量添加不改调用方原堆");

                pot = placePot(helper, level, pos, potBlock);
                addAllIngredients(pot, new ArrayList<>(List.of(CeramicBowls.mark(new ItemStack(rice)))), creative);
                helper.assertTrue(countItem(creative, terracotta) == 0, "创造模式批量添加不返碗");
                helper.assertTrue(!CeramicBowls.isMarked(potInputs(pot).get(0)), "创造批量添加同样去标记");
                helper.succeed();
            } finally {
                GameTestPlayers.removeAll(helper, players);
            }
        }

        private static Object placePot(GameTestHelper helper, ServerLevel level, BlockPos pos, Block potBlock) {
            level.removeBlock(pos, false);
            helper.assertTrue(level.setBlockAndUpdate(pos, potBlock.defaultBlockState()), "测试位应能放置锅");
            BlockEntity entity = level.getBlockEntity(pos);
            helper.assertTrue(entity != null && entity.getClass().getName().endsWith(".PotBlockEntity"),
                    "锅方块实体应已创建");
            return entity;
        }

        private static boolean addIngredient(Object pot, ServerLevel level, LivingEntity user, ItemStack stack) {
            try {
                Method method = pot.getClass().getMethod(
                        "addIngredient", Level.class, LivingEntity.class, ItemStack.class);
                return (Boolean) method.invoke(pot, level, user, stack);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("反射调用 PotBlockEntity#addIngredient 失败", e);
            }
        }

        private static void addAllIngredients(Object pot, List<ItemStack> stacks, LivingEntity user) {
            try {
                Method method = pot.getClass().getMethod("addAllIngredients", List.class, LivingEntity.class);
                method.invoke(pot, stacks, user);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("反射调用 PotBlockEntity#addAllIngredients 失败", e);
            }
        }

        @SuppressWarnings("unchecked")
        private static List<ItemStack> potInputs(Object pot) {
            try {
                Method method = pot.getClass().getMethod("getInputs");
                return (List<ItemStack>) method.invoke(pot);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("反射调用 PotBlockEntity#getInputs 失败", e);
            }
        }

        private static int countItem(ServerPlayer player, Item item) {
            int total = 0;
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                ItemStack stack = player.getInventory().getItem(slot);
                if (stack.is(item)) {
                    total += stack.getCount();
                }
            }
            return total;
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
