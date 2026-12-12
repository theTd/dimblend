package dimblend.experience.gametest;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.water.SurvivalWaterlogRules;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.animal.Cod;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
 * 生存禁含水的运行时织入检查（mixin 行为，纯单测覆盖不到）。
 *
 * <p>用例全部同步执行：玩家替身不入 {@code ServerLevel#players()}、不被 tick，用完即弃；
 * 每个用例自己摆方块，结构模板是 3×3×3 的 {@code dimblend_experience:empty}，
 * 因此方块只放 {@code (1,1,1)}、{@code (1,1,2)}、{@code (1,2,1)} 三格。</p>
 *
 * <p>两种瞄准口径：</p>
 * <ul>
 *   <li><b>俯视</b>：眼在目标格正上方 0.75 处（即目标格上一格的空气里），{@code setXRot(90)}，
 *       命中面 {@code UP}，相邻格是目标格上方。</li>
 *   <li><b>平视</b>：眼在 {@code (1,1,1)} 块内 {@code y+0.75} 处（高于同层下半台阶的 0.5 上限，
 *       所以射线从台阶上方掠过）、{@code z+2.5}（在 {@code (1,1,2)} 块内），{@code setYRot(180)}
 *       朝 {@code -Z}，命中石头/双台阶的 {@code +Z} 面（{@code SOUTH}），相邻格 {@code (1,1,2)}。
 *       眼必须留在 3×3×3 模板内：GameTest 会用 {@code Blocks.BARRIER} 把模板围一圈
 *       （{@code StructureUtils#encaseStructure}，{@code StructureUtils.java:131-147}），
 *       {@code z = 3} 那面墙正好贴在本结构的 {@code +Z} 外侧，眼一旦越到 {@code z >= 3}
 *       就被墙挡在自己身上，射线根本到不了 {@code MID}。</li>
 * </ul>
 *
 * <p>发射器用例走 {@code DispenserBlock#dispenseFrom}（{@code protected}，反射调用）而不是红石延时：
 * 被验证的是 {@code DispenseItemBehavior} 里那次 {@code emptyContents(null, ...)}，红石只是扳机，
 * 用 tick 计时代替只会引入时序抖动。</p>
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
                String key = message.getContents() instanceof TranslatableContents text
                        ? text.getKey()
                        : message.getString();
                prompts.add((overlay ? "actionbar:" : "chat:") + key);
            }
        };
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

    private static InteractionResultHolder<ItemStack> useBucket(GameTestHelper helper, ServerPlayer player,
            Item item) {
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        ServerLevel level = helper.getLevel();
        return item.use(level, player, InteractionHand.MAIN_HAND);
    }

    private static void assertDrySlab(GameTestHelper helper, BlockPos pos, String why) {
        BlockState state = helper.getBlockState(pos);
        helper.assertTrue(state.is(Blocks.OAK_SLAB), why + ": the slab itself must survive (got " + state + ")");
        helper.assertFalse(state.getValue(BlockStateProperties.WATERLOGGED), why + ": the slab must stay dry");
    }

    private static void assertWaterPlaced(GameTestHelper helper, BlockPos pos, String why) {
        BlockState state = helper.getBlockState(pos);
        helper.assertTrue(state.is(Blocks.WATER), why + ": water must be placed (got " + state + ")");
    }

    private static void assertBlocked(GameTestHelper helper, InteractionResultHolder<ItemStack> result,
            List<String> prompts, String why) {
        helper.assertFalse(result.getResult().consumesAction(),
                why + ": the pour must be rejected (result=" + result.getResult() + ")");
        helper.assertTrue(result.getObject().is(Items.WATER_BUCKET) || result.getObject().is(Items.COD_BUCKET),
                why + ": the bucket must be untouched (got " + result.getObject() + ")");
        helper.assertTrue(prompts.size() == 1,
                why + ": exactly one hotbar notice must be sent, got " + prompts);
        String expected = "actionbar:" + SurvivalWaterlogRules.MESSAGE_KEY;
        helper.assertTrue(expected.equals(prompts.getFirst()),
                why + ": expected " + expected + " but got " + prompts);
    }

    private static void assertAllowed(GameTestHelper helper, InteractionResultHolder<ItemStack> result,
            Item expectedRemainder, List<String> prompts, String why) {
        helper.assertTrue(result.getResult().consumesAction(),
                why + ": the pour must go through (got " + result.getResult() + ")");
        helper.assertTrue(result.getObject().is(expectedRemainder),
                why + ": the bucket must turn into " + expectedRemainder + " (got " + result.getObject() + ")");
        helper.assertTrue(prompts.isEmpty(), why + ": no notice may be sent, got " + prompts);
    }

    // —— 1. 生存直接右键干燥台阶 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void survivalWaterBucketOnDrySlabIsBlocked(GameTestHelper helper) {
        helper.setBlock(MID, DRY_SLAB);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.SURVIVAL, prompts);
        aimDown(helper, player, MID);

        InteractionResultHolder<ItemStack> result = useBucket(helper, player, Items.WATER_BUCKET);

        assertBlocked(helper, result, prompts, "survival water bucket on a dry slab");
        assertDrySlab(helper, MID, "survival water bucket on a dry slab");
        helper.assertFalse(helper.getBlockState(ABOVE).is(Blocks.WATER), "no water may appear above the slab");
        helper.assertTrue(player.getMainHandItem().is(Items.WATER_BUCKET), "the held bucket must stay full");

        // nope_water（minecraft:placed_block）只在 emptyContents 真的放水之后才触发
        ServerLevel level = helper.getLevel();
        AdvancementHolder holder = level.getServer().getAdvancements().get(DblAdvancements.NOPE_WATER);
        helper.assertTrue(holder != null, "missing advancement " + DblAdvancements.NOPE_WATER);
        helper.assertFalse(player.getAdvancements().getOrStartProgress(holder).isDone(),
                "a blocked pour must not award nope_water");
        helper.succeed();
    }

    // —— 2. 生存点实心石头、相邻面是干燥台阶 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void survivalWaterBucketBesideDrySlabIsBlocked(GameTestHelper helper) {
        helper.setBlock(MID, Blocks.STONE);
        helper.setBlock(SIDE, DRY_SLAB);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.SURVIVAL, prompts);
        aimSouth(helper, player);

        InteractionResultHolder<ItemStack> result = useBucket(helper, player, Items.WATER_BUCKET);

        assertBlocked(helper, result, prompts, "survival water bucket against a stone whose +Z neighbour is a dry slab");
        assertDrySlab(helper, SIDE, "the adjacent slab");
        helper.assertTrue(helper.getBlockState(MID).is(Blocks.STONE), "the clicked stone must stay");
        helper.succeed();
    }

    // —— 3. 生存点双台阶、相邻面是空气：放行（水落进相邻空气） ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void survivalWaterBucketOnDoubleSlabPoursIntoAir(GameTestHelper helper) {
        helper.setBlock(MID, DOUBLE_SLAB);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.SURVIVAL, prompts);
        aimSouth(helper, player);

        InteractionResultHolder<ItemStack> result = useBucket(helper, player, Items.WATER_BUCKET);

        assertAllowed(helper, result, Items.BUCKET, prompts, "double slab + air neighbour");
        assertWaterPlaced(helper, SIDE, "double slab + air neighbour");
        helper.assertTrue(helper.getBlockState(MID).is(Blocks.OAK_SLAB)
                        && helper.getBlockState(MID).getValue(SlabBlock.TYPE) == SlabType.DOUBLE,
                "the double slab itself must not be touched");
        helper.succeed();
    }

    // —— 4. 生存点实心石头、相邻面是空气：放行 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void survivalWaterBucketOnStonePoursIntoAir(GameTestHelper helper) {
        helper.setBlock(MID, Blocks.STONE);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.SURVIVAL, prompts);
        aimDown(helper, player, MID);

        InteractionResultHolder<ItemStack> result = useBucket(helper, player, Items.WATER_BUCKET);

        assertAllowed(helper, result, Items.BUCKET, prompts, "stone + air above");
        assertWaterPlaced(helper, ABOVE, "stone + air above");
        helper.succeed();
    }

    // —— 5/6. 生物桶（COD_BUCKET）不再豁免 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void survivalCodBucketOnDrySlabIsBlocked(GameTestHelper helper) {
        helper.setBlock(MID, DRY_SLAB);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.SURVIVAL, prompts);
        aimDown(helper, player, MID);

        InteractionResultHolder<ItemStack> result = useBucket(helper, player, Items.COD_BUCKET);

        assertBlocked(helper, result, prompts, "cod bucket on a dry slab");
        assertDrySlab(helper, MID, "cod bucket on a dry slab");
        helper.assertTrue(cods(helper).isEmpty(), "no cod may be released when the pour is blocked");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void survivalCodBucketBesideDrySlabIsBlocked(GameTestHelper helper) {
        helper.setBlock(MID, Blocks.STONE);
        helper.setBlock(SIDE, DRY_SLAB);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.SURVIVAL, prompts);
        aimSouth(helper, player);

        InteractionResultHolder<ItemStack> result = useBucket(helper, player, Items.COD_BUCKET);

        assertBlocked(helper, result, prompts, "cod bucket against a stone whose +Z neighbour is a dry slab");
        assertDrySlab(helper, SIDE, "the adjacent slab");
        helper.assertTrue(cods(helper).isEmpty(), "no cod may be released when the pour is blocked");
        helper.succeed();
    }

    // —— 7. 生物桶朝空气：照常放水放鱼 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void survivalCodBucketOnStoneReleasesTheFish(GameTestHelper helper) {
        helper.setBlock(MID, Blocks.STONE);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.SURVIVAL, prompts);
        aimDown(helper, player, MID);

        InteractionResultHolder<ItemStack> result = useBucket(helper, player, Items.COD_BUCKET);

        assertAllowed(helper, result, Items.BUCKET, prompts, "cod bucket + air above stone");
        assertWaterPlaced(helper, ABOVE, "cod bucket + air above stone");
        helper.assertTrue(!cods(helper).isEmpty(), "the cod must be released into the new water");
        helper.succeed();
    }

    private static List<Cod> cods(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        AABB bounds = helper.getBounds();
        return level.getEntitiesOfClass(Cod.class, bounds);
    }

    // —— 8. 发射器（player == null）朝干燥台阶 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void dispenserWaterBucketFacingDrySlabIsBlocked(GameTestHelper helper)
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
        helper.assertFalse(dispenser.getItem(0).is(Items.BUCKET),
                "a blocked dispense must not consume the water bucket into an empty bucket");
        helper.assertTrue(waterBucketDrops(helper) == 1,
                "the ejected water bucket must stay a full water bucket (found " + waterBucketDrops(helper) + ")");
        helper.assertTrue(emptyBucketDrops(helper) == 0, "no empty bucket may be produced");
        helper.succeed();
    }

    private static long waterBucketDrops(GameTestHelper helper) {
        AABB bounds = helper.getBounds();
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, bounds,
                drop -> drop.isAlive() && drop.getItem().is(Items.WATER_BUCKET)).size();
    }

    private static long emptyBucketDrops(GameTestHelper helper) {
        AABB bounds = helper.getBounds();
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, bounds,
                drop -> drop.isAlive() && drop.getItem().is(Items.BUCKET)).size();
    }

    // —— 9. 创造模式：两种几何都照常含水 ——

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
        helper.assertTrue(prompts.isEmpty(), "creative must never see the survival notice, got " + prompts);
        helper.succeed();
    }

    // —— 10. 双手各一桶水、同一 tick 先后点同一格：两次都拦、只发一条提示 ——

    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void survivalDualWieldWaterBucketsSendSingleNotice(GameTestHelper helper) {
        helper.setBlock(MID, DRY_SLAB);
        List<String> prompts = new ArrayList<>();
        ServerPlayer player = newPlayer(helper, GameType.SURVIVAL, prompts);
        aimDown(helper, player, MID);

        ServerLevel level = helper.getLevel();
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.WATER_BUCKET));
        // 同一个 tick、同一格：先主手后副手，两次 use 各走一次 notifyBlocked
        InteractionResultHolder<ItemStack> main = Items.WATER_BUCKET.use(level, player, InteractionHand.MAIN_HAND);
        InteractionResultHolder<ItemStack> off = Items.WATER_BUCKET.use(level, player, InteractionHand.OFF_HAND);

        String why = "dual-wield water buckets";
        helper.assertFalse(main.getResult().consumesAction(), why + ": the main-hand pour must be rejected");
        helper.assertFalse(off.getResult().consumesAction(), why + ": the off-hand pour must be rejected");
        helper.assertTrue(main.getObject().is(Items.WATER_BUCKET), why + ": the main-hand bucket must stay full");
        helper.assertTrue(off.getObject().is(Items.WATER_BUCKET), why + ": the off-hand bucket must stay full");
        assertDrySlab(helper, MID, why);
        helper.assertFalse(helper.getBlockState(ABOVE).is(Blocks.WATER), "no water may appear above the slab");
        helper.assertTrue(player.getMainHandItem().is(Items.WATER_BUCKET),
                why + ": the held main-hand bucket must stay full");
        helper.assertTrue(player.getOffhandItem().is(Items.WATER_BUCKET),
                why + ": the held off-hand bucket must stay full");
        helper.assertTrue(prompts.size() == 1,
                why + ": both hands blocked in one tick must send exactly one hotbar notice, got " + prompts);
        String expected = "actionbar:" + SurvivalWaterlogRules.MESSAGE_KEY;
        helper.assertTrue(expected.equals(prompts.getFirst()),
                why + ": expected " + expected + " but got " + prompts);
        helper.succeed();
    }

    private SurvivalWaterlogGameTests() {
    }
}
