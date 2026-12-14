package dimblend.experience.gametest;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.compat.dirtywater.DirtyWaterCompat;
import dimblend.experience.compat.water.WaterItems;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.animal.Bucketable;
import net.minecraft.world.entity.animal.Cod;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 「生存 / 自动化模式下水桶不再制造含水方块、生物桶只出鱼不出水」的运行时织入检查
 * （mixin 行为，纯单测覆盖不到）。2026-12-14 用户口径。
 *
 * <p>语义变了，断言也跟着变：旧版是「整手 pass，桶不消耗」，新版是「桶照常换成空桶/脏水桶，
 * 但世界里一滴水都不写」。所以每个用例都同时检查三件事：<b>结果消费</b>、<b>方块保持干燥</b>、
 * <b>零文字提示</b>，再按用例追加 {@code nope_water} / 鱼 / 发射器槽位。</p>
 *
 * <p>用例全部同步执行：玩家替身不入 {@code ServerLevel#players()}、不被 tick，用完即弃；
 * 每个用例自己摆方块，结构模板是 3×3×3 的 {@code dimblend_experience:empty}，
 * 因此方块只放 {@code (1,1,1)}、{@code (1,1,2)}、{@code (1,2,1)} 三格。</p>
 *
 * <p>两种瞄准口径：</p>
 * <ul>
 *   <li><b>俯视</b>：眼在目标格正上方 0.75 处（即目标格上一格的空气里），{@code setXRot(90)}，
 *       命中面 {@code UP}，相邻格是目标格上方（{@code ABOVE}）。</li>
 *   <li><b>平视</b>：眼在 {@code (1,1,1)} 块内 {@code y+0.75} 处（高于同层下半台阶的 0.5 上限，
 *       所以射线从台阶上方掠过）、{@code z+2.5}（在 {@code (1,1,2)} 块内），{@code setYRot(180)}
 *       朝 {@code -Z}，命中石头/双台阶的 {@code +Z} 面（{@code SOUTH}），相邻格 {@code SIDE}。
 *       眼必须留在 3×3×3 模板内：GameTest 会用 {@code Blocks.BARRIER} 把模板围一圈
 *       （{@code StructureUtils#encaseStructure}，{@code StructureUtils.java:131-147}），
 *       {@code z = 3} 那面墙正好贴在本结构的 {@code +Z} 外侧，眼一旦越到 {@code z >= 3}
 *       就被墙挡在自己身上，射线根本到不了 {@code MID}。</li>
 * </ul>
 *
 * <p>发射器用例走 {@code DispenserBlock#dispenseFrom}（{@code protected}，反射调用）而不是红石延时：
 * 被验证的是 {@code DispenseItemBehavior} 里那次 {@code emptyContents(null, ...)}，红石只是扳机，
 * 用 tick 计时代替只会引入时序抖动。</p>
 *
 * <p><b>客户端那一半（{@code SableCropClientPredictMixin} / 单槽回同步）不在 GameTest 覆盖范围内</b>：
 * 前者只在 {@code Dist.CLIENT} 应用，后者要真的连接与网络包；两者都靠实机跑图验收。</p>
 */
@GameTestHolder("dimblend_experience")
@PrefixGameTestTemplate(false)
public final class SurvivalWaterlogGameTests {

    private static final String TEMPLATE = "empty";
    private static final String NS = "dimblend_experience";
    /** 3×3×3 空结构正中那格。 */
    private static final BlockPos MID = new BlockPos(1, 1, 1);
    /** {@code MID} 的 {@code +Z} 邻格，平视用例的相邻落水格。 */
    private static final BlockPos SIDE = MID.relative(Direction.SOUTH);
    /** {@code MID} 的上一格，俯视用例的相邻落水格。 */
    private static final BlockPos ABOVE = MID.above();

    private static final BlockState DRY_SLAB = Blocks.OAK_SLAB.defaultBlockState()
            .setValue(SlabBlock.TYPE, SlabType.BOTTOM)
            .setValue(SlabBlock.WATERLOGGED, Boolean.FALSE);
    private static final BlockState DOUBLE_SLAB = Blocks.OAK_SLAB.defaultBlockState()
            .setValue(SlabBlock.TYPE, SlabType.DOUBLE)
            .setValue(SlabBlock.WATERLOGGED, Boolean.FALSE);

    // —— 玩家替身 ——

    /**
     * 会记录 hotbar 提示的 {@link ServerPlayer} 替身。{@code GameTestPlayers} 的替身不覆写
     * {@code displayClientMessage}，直接发会因为没有连接而 NPE，所以这里自带一份。
     *
     * <p>新口径下所有用例都断言「一条提示都没有」，这份记录表就是那个断言的唯一证据。</p>
     */
    private static ServerPlayer newPlayer(GameTestHelper helper, GameType mode, List<String> prompts) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), "swb-" + mode.getName()), ClientInformation.createDefault()) {
            @Override
            public boolean isCreative() {
                return mode.isCreative();
            }

            @Override
            public boolean isSpectator() {
                return mode == GameType.SPECTATOR;
            }

            @Override
            public void displayClientMessage(Component message, boolean overlay) {
                prompts.add((overlay ? "actionbar:" : "chat:") + message.getString());
            }
        };
        // hasInfiniteMaterials() 读的是 abilities.instabuild，创造豁免全靠这一句。
        mode.updatePlayerAbilities(player.getAbilities());
        return player;
    }

    /** 把玩家眼睛摆到 {@code eye}，并按给定朝向瞄准。 */
    private static void aim(ServerPlayer player, Vec3 eye, float xRot, float yRot) {
        player.setPos(eye.x, eye.y - player.getEyeHeight(), eye.z);
        player.setXRot(xRot);
        player.setYRot(yRot);
    }

    /** 俯视：眼在目标格上方那格空气里，向正下方看。 */
    private static void aimDown(GameTestHelper helper, ServerPlayer player, BlockPos target) {
        Vec3 below = Vec3.atLowerCornerOf(helper.absolutePos(target));
        aim(player, below.add(0.5, 1.75, 0.5), 90.0F, 0.0F);
    }

    /**
     * 平视：眼在 {@code SIDE} 块内 {@code (0.5, 0.75, 0.5)} 处，朝 {@code -Z} 直视 {@code MID} 的 {@code +Z} 面。
     *
     * <p>落点是相对 {@code (1.5, 1.75, 2.5)}：{@code z = 2.5} 仍在 {@code SIDE}（{@code z∈[2,3]}）里，
     * 且离模板 {@code +Z} 那面 {@code Blocks.BARRIER} 墙（{@code z = 3}）还差半格；
     * {@code y = 1.75} 高过 {@code SIDE} 里下半台阶的碰撞盒顶 {@code 1.5}，射线从台阶上方掠过；
     * 到 {@code MID} 的 {@code +Z} 面（{@code z = 2.0}）只有 0.5 格，中间没有任何方块挡路。</p>
     */
    private static void aimSouth(GameTestHelper helper, ServerPlayer player) {
        Vec3 mid = Vec3.atLowerCornerOf(helper.absolutePos(MID));
        aim(player, mid.add(0.5, 0.75, 1.5), 0.0F, 180.0F);
    }

    /**
     * 复刻 {@code ServerPlayerGameMode#useItem} 的两步：调 {@code use}，再把返回的剩余物换进手里
     * （那条链里是 {@code if (itemstack != player.getItemInHand(hand)) player.setItemInHand(hand, itemstack);}）。
     */
    private static InteractionResultHolder<ItemStack> useBucket(GameTestHelper helper, ServerPlayer player,
            Item item) {
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        InteractionResultHolder<ItemStack> result = held.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        if (result.getObject() != held) {
            player.setItemInHand(InteractionHand.MAIN_HAND, result.getObject());
        }
        return result;
    }

    // —— 断言 ——

    private static void assertPoured(GameTestHelper helper, InteractionResultHolder<ItemStack> result,
            Item expectedRemainder, List<String> prompts, String why) {
        helper.assertTrue(result.getResult().consumesAction(),
                why + ": the pour must go through, the bucket is spent (got " + result.getResult() + ")");
        helper.assertTrue(result.getObject().is(expectedRemainder),
                why + ": remainder must be " + expectedRemainder + " (got " + result.getObject() + ")");
        helper.assertTrue(prompts.isEmpty(), why + ": no notice may be sent, got " + prompts);
    }

    private static void assertDrySlab(GameTestHelper helper, BlockPos pos, String why) {
        BlockState state = helper.getBlockState(pos);
        helper.assertTrue(state.is(Blocks.OAK_SLAB), why + ": the slab itself must survive (got " + state + ")");
        helper.assertFalse(state.getValue(BlockStateProperties.WATERLOGGED), why + ": the slab must stay dry");
    }

    private static void assertNoWater(GameTestHelper helper, BlockPos pos, String why) {
        helper.assertFalse(helper.getBlockState(pos).is(Blocks.WATER),
                why + ": no water may appear at " + pos + " (got " + helper.getBlockState(pos) + ")");
    }

    private static void assertWaterPlaced(GameTestHelper helper, BlockPos pos, String why) {
        BlockState state = helper.getBlockState(pos);
        helper.assertTrue(state.is(Blocks.WATER), why + ": water must be placed (got " + state + ")");
    }

    /** {@code nope_water}（{@code minecraft:placed_block} + {@code match_tool.items = minecraft:water_bucket}）是否已达成。 */
    private static boolean nopeWaterDone(GameTestHelper helper, ServerPlayer player) {
        ServerLevel level = helper.getLevel();
        AdvancementHolder holder = level.getServer().getAdvancements().get(DblAdvancements.NOPE_WATER);
        helper.assertTrue(holder != null, "missing advancement " + DblAdvancements.NOPE_WATER);
        return player.getAdvancements().getOrStartProgress(holder).isDone();
    }

    private static List<Cod> cods(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // inflate(1)：鱼是「向上偏移一格」生成的（y = 3.0 正好压在结构上界上），框架自己清场
        // 也是用 getBounds().inflate(1.0)（GameTestInfo#clearSpaceForStructure），口径一致。
        AABB bounds = helper.getBounds().inflate(1.0);
        return level.getEntitiesOfClass(Cod.class, bounds);
    }

    /** 倒鱼后手里必须是一桶水：YAT 在场时还得是脏水（否则倒鱼等于白送一桶干净水）。 */
    private static void assertMobRemainder(GameTestHelper helper, InteractionResultHolder<ItemStack> result,
            String why) {
        assertDirtyWaterBucket(helper, result.getObject(), why);
    }

    private static void assertDirtyWaterBucket(GameTestHelper helper, ItemStack remainder, String why) {
        helper.assertTrue(remainder.is(Items.WATER_BUCKET),
                why + ": the fish bucket must come back as a water bucket (got " + remainder + ")");
        CustomData data = remainder.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        if (DirtyWaterCompat.purityAvailable()) {
            helper.assertTrue(WaterItems.dirty(remainder), why + ": the returned bucket must read as dirty water");
            helper.assertTrue(data.getUnsafe().getInt("Purity") == 0,
                    why + ": dirty purity must be 0 (got tag " + data.copyTag() + ")");
        } else {
            helper.assertTrue(data.isEmpty(),
                    why + ": without YAT no purity tag may be written (got " + data.copyTag() + ")");
        }
    }

    /**
     * 脏水桶右键鱼：鱼被收回、手里变回鳕鱼桶（{@code Bucketable#bucketMobPickup} 只比物品值）。
     *
     * <p>{@code AbstractFish#mobInteract} 是 {@code protected}，所以直接打它转调的那个静态入口
     * {@link Bucketable#bucketMobPickup}——那正是本次口径依赖的那段逻辑。</p>
     */
    private static void recatchCod(GameTestHelper helper, ServerPlayer player, ItemStack dirtyBucket, String why) {
        List<Cod> flopping = cods(helper);
        helper.assertTrue(flopping.size() == 1, why + ": exactly one cod must be flopping, got " + flopping.size());
        Cod cod = flopping.getFirst();
        player.setItemInHand(InteractionHand.MAIN_HAND, dirtyBucket);
        Optional<InteractionResult> picked = Bucketable.bucketMobPickup(player, InteractionHand.MAIN_HAND, cod);
        helper.assertTrue(picked.isPresent(),
                why + ": the dirty water bucket must be accepted as a fish bucket");
        helper.assertTrue(player.getMainHandItem().is(Items.COD_BUCKET),
                why + ": right-clicking the cod with the dirty bucket must give a cod bucket back (got "
                        + player.getMainHandItem() + ")");
        helper.assertFalse(cod.isAlive(), why + ": the cod must be scooped back out of the world");
    }

    // —— 1. 生存直接右键干燥台阶：桶空、台阶干、无提示、不给 nope_water ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void survivalWaterBucketOnDrySlabEmptiesBucketAndStaysDry(GameTestHelper helper) {
        helper.setBlock(MID, DRY_SLAB);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.SURVIVAL, prompts);
        aimDown(helper, player, MID);

        InteractionResultHolder<ItemStack> result = useBucket(helper, player, Items.WATER_BUCKET);

        assertPoured(helper, result, Items.BUCKET, prompts, "survival water bucket on a dry slab");
        assertDrySlab(helper, MID, "survival water bucket on a dry slab");
        assertNoWater(helper, ABOVE, "survival water bucket on a dry slab");
        helper.assertTrue(player.getMainHandItem().is(Items.BUCKET),
                "the held bucket must be spent into an empty bucket (got " + player.getMainHandItem() + ")");
        helper.assertFalse(nopeWaterDone(helper, player),
                "a suppressed pour must not award nope_water");
        helper.succeed();
    }

    // —— 2. 生存点实心石头、相邻面是干燥台阶：同一个结果 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void survivalWaterBucketBesideDrySlabEmptiesBucketAndStaysDry(GameTestHelper helper) {
        helper.setBlock(MID, Blocks.STONE);
        helper.setBlock(SIDE, DRY_SLAB);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.SURVIVAL, prompts);
        aimSouth(helper, player);

        InteractionResultHolder<ItemStack> result = useBucket(helper, player, Items.WATER_BUCKET);

        assertPoured(helper, result, Items.BUCKET, prompts, "survival water bucket beside a dry slab");
        assertDrySlab(helper, SIDE, "the adjacent slab");
        helper.assertTrue(helper.getBlockState(MID).is(Blocks.STONE), "the clicked stone must stay");
        helper.assertFalse(nopeWaterDone(helper, player),
                "a suppressed pour must not award nope_water");
        helper.succeed();
    }

    // —— 3. 生存点双台阶（canPlaceLiquid 恒 false）、相邻面是空气：放行，且照常给 nope_water ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void survivalWaterBucketOnDoubleSlabPoursIntoAirAndAwardsAdvancement(GameTestHelper helper) {
        helper.setBlock(MID, DOUBLE_SLAB);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.SURVIVAL, prompts);
        aimSouth(helper, player);

        InteractionResultHolder<ItemStack> result = useBucket(helper, player, Items.WATER_BUCKET);

        assertPoured(helper, result, Items.BUCKET, prompts, "double slab + air neighbour");
        assertWaterPlaced(helper, SIDE, "double slab + air neighbour");
        helper.assertTrue(helper.getBlockState(MID).is(Blocks.OAK_SLAB)
                        && helper.getBlockState(MID).getValue(SlabBlock.TYPE) == SlabType.DOUBLE,
                "the double slab itself must not be touched");
        helper.assertTrue(nopeWaterDone(helper, player),
                "a real pour must still award nope_water (otherwise the advancement is dead code)");
        helper.succeed();
    }

    // —— 4. 生存生物桶倒干燥台阶：不出水、鱼在地上、手里是脏水桶、右键能收回 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void survivalCodBucketOnDrySlabSpillsFishOntoTheGround(GameTestHelper helper) {
        helper.setBlock(MID, DRY_SLAB);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.SURVIVAL, prompts);
        aimDown(helper, player, MID);

        InteractionResultHolder<ItemStack> result = useBucket(helper, player, Items.COD_BUCKET);

        String why = "cod bucket on a dry slab";
        helper.assertTrue(result.getResult().consumesAction(),
                why + ": the fish must leave the bucket (got " + result.getResult() + ")");
        assertMobRemainder(helper, result, why);
        assertDrySlab(helper, MID, why);
        // 落点被挪到台阶上方那一格空气：鱼不许生成在台阶方块里（否则几秒就闷死）
        assertNoWater(helper, ABOVE, why);
        helper.assertTrue(cods(helper).size() == 1, why + ": exactly one cod must be released, got "
                + cods(helper).size());
        helper.assertTrue(prompts.isEmpty(), why + ": no notice may be sent, got " + prompts);
        helper.assertFalse(nopeWaterDone(helper, player), why + ": a fish spill must not award nope_water");
        recatchCod(helper, player, result.getObject(), why);
        helper.succeed();
    }

    // —— 5. 生存生物桶倒普通地面（相邻格是空气）：同样只出鱼不出水 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void survivalCodBucketOnStoneSpillsFishOntoTheGround(GameTestHelper helper) {
        helper.setBlock(MID, Blocks.STONE);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.SURVIVAL, prompts);
        aimDown(helper, player, MID);

        InteractionResultHolder<ItemStack> result = useBucket(helper, player, Items.COD_BUCKET);

        String why = "cod bucket on stone";
        helper.assertTrue(result.getResult().consumesAction(),
                why + ": the fish must leave the bucket (got " + result.getResult() + ")");
        assertMobRemainder(helper, result, why);
        assertNoWater(helper, ABOVE, why);
        helper.assertTrue(cods(helper).size() == 1, why + ": exactly one cod must be released, got "
                + cods(helper).size());
        helper.assertFalse(nopeWaterDone(helper, player), why + ": a fish spill must not award nope_water");
        recatchCod(helper, player, result.getObject(), why);
        helper.succeed();
    }

    // —— 6. 发射器（player == null）朝干燥台阶：台阶干、槽位变空桶、零掉落 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void dispenserWaterBucketFacingDrySlabBecomesEmptyBucket(GameTestHelper helper)
            throws ReflectiveOperationException {
        ServerLevel level = helper.getLevel();
        helper.setBlock(MID, Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.UP));
        helper.setBlock(ABOVE, DRY_SLAB);
        DispenserBlockEntity dispenser = (DispenserBlockEntity) helper.getBlockEntity(MID);
        dispenser.setItem(0, new ItemStack(Items.WATER_BUCKET));

        BlockPos dispenserPos = helper.absolutePos(MID);
        BlockState dispenserState = helper.getBlockState(MID);
        // protected void dispenseFrom(ServerLevel, BlockState, BlockPos)
        Method dispenseFrom = DispenserBlock.class
                .getDeclaredMethod("dispenseFrom", ServerLevel.class, BlockState.class, BlockPos.class);
        dispenseFrom.setAccessible(true);
        dispenseFrom.invoke(Blocks.DISPENSER, level, dispenserState, dispenserPos);

        assertDrySlab(helper, ABOVE, "dispenser facing a dry slab");
        assertNoWater(helper, ABOVE, "dispenser facing a dry slab");
        helper.assertTrue(dispenser.getItem(0).is(Items.BUCKET),
                "the dispensed water bucket must leave an empty bucket in the slot (got "
                        + dispenser.getItem(0) + ")");
        helper.assertTrue(emptyBucketDrops(helper) == 0, "the empty bucket must stay in the dispenser");
        helper.assertTrue(waterBucketDrops(helper) == 0, "nothing may be ejected: the pour went through");
        helper.succeed();
    }

    private static long waterBucketDrops(GameTestHelper helper) {
        AABB bounds = helper.getBounds().inflate(1.0);
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, bounds,
                drop -> drop.isAlive() && drop.getItem().is(Items.WATER_BUCKET)).size();
    }

    private static long emptyBucketDrops(GameTestHelper helper) {
        AABB bounds = helper.getBounds().inflate(1.0);
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, bounds,
                drop -> drop.isAlive() && drop.getItem().is(Items.BUCKET)).size();
    }

    // —— 7. 创造模式：两种几何都照常含水 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void creativeWaterBucketStillWaterlogs(GameTestHelper helper) {
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.CREATIVE, prompts);

        helper.setBlock(MID, DRY_SLAB);
        aimDown(helper, player, MID);
        InteractionResultHolder<ItemStack> direct = useBucket(helper, player, Items.WATER_BUCKET);
        helper.assertTrue(direct.getResult().consumesAction(),
                "creative must be able to waterlog a slab (got " + direct.getResult() + ")");
        helper.assertTrue(helper.getBlockState(MID).getValue(BlockStateProperties.WATERLOGGED),
                "the clicked slab must become waterlogged");

        helper.setBlock(MID, Blocks.STONE);
        helper.setBlock(SIDE, DRY_SLAB);
        aimSouth(helper, player);
        InteractionResultHolder<ItemStack> adjacent = useBucket(helper, player, Items.WATER_BUCKET);
        helper.assertTrue(adjacent.getResult().consumesAction(),
                "creative must be able to waterlog the adjacent slab (got " + adjacent.getResult() + ")");
        helper.assertTrue(helper.getBlockState(SIDE).getValue(BlockStateProperties.WATERLOGGED),
                "the adjacent slab must become waterlogged");
        helper.assertTrue(player.getMainHandItem().is(Items.WATER_BUCKET),
                "creative keeps its bucket (got " + player.getMainHandItem() + ")");
        helper.assertTrue(prompts.isEmpty(), "creative must never see a notice, got " + prompts);
        helper.succeed();
    }

    // —— 8. 创造生物桶：照旧放水放鱼，桶原样留着 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void creativeCodBucketStillPoursWaterWithFish(GameTestHelper helper) {
        helper.setBlock(MID, Blocks.STONE);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.CREATIVE, prompts);
        aimDown(helper, player, MID);

        InteractionResultHolder<ItemStack> result = useBucket(helper, player, Items.COD_BUCKET);

        String why = "creative cod bucket";
        helper.assertTrue(result.getResult().consumesAction(),
                why + ": the pour must go through (got " + result.getResult() + ")");
        assertWaterPlaced(helper, ABOVE, why);
        helper.assertTrue(result.getObject().is(Items.COD_BUCKET),
                why + ": creative keeps the cod bucket (got " + result.getObject() + ")");
        helper.assertTrue(cods(helper).size() == 1, why + ": exactly one cod must be released, got "
                + cods(helper).size());
        helper.succeed();
    }

    // —— 9. 生存生物桶点石头、相邻面是干燥台阶：同样不出水、鱼放出、手里脏水桶 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void survivalCodBucketBesideDrySlabSpillsFishWithoutWater(GameTestHelper helper) {
        helper.setBlock(MID, Blocks.STONE);
        helper.setBlock(SIDE, DRY_SLAB);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.SURVIVAL, prompts);
        aimSouth(helper, player);

        InteractionResultHolder<ItemStack> result = useBucket(helper, player, Items.COD_BUCKET);

        String why = "cod bucket beside dry slab";
        helper.assertTrue(result.getResult().consumesAction(),
                why + ": the fish must leave the bucket (got " + result.getResult() + ")");
        assertMobRemainder(helper, result, why);
        assertDrySlab(helper, SIDE, why);
        assertNoWater(helper, SIDE, why);
        helper.assertTrue(cods(helper).size() == 1, why + ": exactly one cod must be released, got "
                + cods(helper).size());
        helper.assertFalse(nopeWaterDone(helper, player), why + ": a fish spill must not award nope_water");
        recatchCod(helper, player, result.getObject(), why);
        helper.succeed();
    }

    // —— 10. 发射器倒生物桶（player == null）：台阶保持干燥、鱼放出、槽位保留肮脏水桶 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void dispenserCodBucketFacingDrySlabLeavesDirtyWaterBucket(GameTestHelper helper)
            throws ReflectiveOperationException {
        ServerLevel level = helper.getLevel();
        helper.setBlock(MID, Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.UP));
        helper.setBlock(ABOVE, DRY_SLAB);
        DispenserBlockEntity dispenser = (DispenserBlockEntity) helper.getBlockEntity(MID);
        dispenser.setItem(0, new ItemStack(Items.COD_BUCKET));

        BlockPos dispenserPos = helper.absolutePos(MID);
        BlockState dispenserState = helper.getBlockState(MID);
        Method dispenseFrom = DispenserBlock.class
                .getDeclaredMethod("dispenseFrom", ServerLevel.class, BlockState.class, BlockPos.class);
        dispenseFrom.setAccessible(true);
        dispenseFrom.invoke(Blocks.DISPENSER, level, dispenserState, dispenserPos);

        String why = "dispenser cod bucket facing dry slab";
        assertDrySlab(helper, ABOVE, why);
        assertNoWater(helper, ABOVE, why);
        helper.assertTrue(cods(helper).size() == 1, why + ": exactly one cod must be released, got "
                + cods(helper).size());
        ItemStack remainder = dispenser.getItem(0);
        assertDirtyWaterBucket(helper, remainder, why);
        helper.assertTrue(emptyBucketDrops(helper) == 0, why + ": no empty bucket should drop");
        helper.assertTrue(waterBucketDrops(helper) == 0, why + ": water bucket stays inside dispenser");
        helper.succeed();
    }

    private SurvivalWaterlogGameTests() {
    }
}
