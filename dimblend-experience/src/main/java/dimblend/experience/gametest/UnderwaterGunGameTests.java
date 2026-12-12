package dimblend.experience.gametest;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import dimblend.experience.compat.tacz.UnderwaterGunHands;

/**
 * E5a 水下持枪=空手：真实枪 fixture 的 GameTest。
 *
 * <p>只在 TaCZ 在场时由 {@code DimBlend#onRegisterGameTests} 注册。用例覆盖：
 * 真实枪仍留在快捷栏且组件不变；水下读手/采掘/攻击按空手；服务端开火/瞄准/拉栓/装弹被拒；
 * 岸上开始的装弹在入水后的 reload tick 入口被取消；水下用枪打开箱子仍按空手交互。</p>
 */
@GameTestHolder("dimblend_experience")
@PrefixGameTestTemplate(false)
public final class UnderwaterGunGameTests {

    private static final ResourceLocation GUN_ITEM_ID =
            ResourceLocation.fromNamespaceAndPath("tacz", "modern_kinetic_gun");
    private static final ResourceLocation GUN_ID =
            ResourceLocation.fromNamespaceAndPath("tacz", "vector45");
    private static final ResourceLocation ATTACK_MODIFIER_ID =
            ResourceLocation.fromNamespaceAndPath("dimblend_experience", "e5a_test_attack");
    private static final ResourceLocation MINING_MODIFIER_ID =
            ResourceLocation.fromNamespaceAndPath("dimblend_experience", "e5a_test_mining");

    private static final AttributeModifier ATTACK_MODIFIER =
            new AttributeModifier(ATTACK_MODIFIER_ID, 10.0, AttributeModifier.Operation.ADD_VALUE);
    private static final AttributeModifier MINING_MODIFIER =
            new AttributeModifier(MINING_MODIFIER_ID, 4.0,
                    AttributeModifier.Operation.ADD_MULTIPLIED_BASE);

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void underwaterGunKeepsRealStackButUsesEmptyHand(GameTestHelper helper) {
        if (skipWithoutTacz(helper)) {
            return;
        }
        List<ServerPlayer> players = new ArrayList<>();
        try {
            ServerPlayer player = GameTestPlayers.create(helper, GameType.SURVIVAL,
                    Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))));
            players.add(player);
            ItemStack gun = gunFixture(helper);
            player.getInventory().selected = 0;
            player.getInventory().setItem(0, gun);
            addEquippedModifiers(player);

            Zombie landTarget = helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 1, 2));
            float landHealth = landTarget.getHealth();
            player.attack(landTarget);
            float landDamage = landHealth - landTarget.getHealth();
            landTarget.discard();
            // 新造的 ServerPlayer 不在实体管理器里被 tick，onGround 停在 false；而
            // Player#getDestroySpeed 在 !onGround() 时会 /= 5（NeoForge 补的 getDigSpeed），
            // 不显式落地读数就只是"空中读数"的 1/5。这里按真实站地上的玩家取值。
            player.setOnGround(true);
            float landSpeed = player.getDestroySpeed(Blocks.STONE.defaultBlockState());
            // 空手 1.0 × (1 + 4.0) ADD_MULTIPLIED_BASE = 5.0，站地上不再除以 5。
            helper.assertTrue(Math.abs(landSpeed - 5.0F) < 0.001F,
                    "land gun fixture must mine at 5.0F (1.0 x (1 + 4.0)), got " + landSpeed);
            // 替身没有 tick，attackStrengthTicker 停在 0，Player#attack 会按
            // 0.2 + scale^2 * 0.8（scale≈0）把伤害缩到 1/5 左右；11.0 的枪伤害落到 ~2.2。
            // 空手在这条路径上只有 ~0.19，2.0 足以区分"枪的 +10 生效"。
            helper.assertTrue(landDamage >= 2.0F,
                    "land gun fixture must hit harder than empty hand, got " + landDamage);

            moveEyeIntoFluid(helper, player, Blocks.WATER.defaultBlockState());
            helper.assertTrue(UnderwaterGunHands.isUnderwaterWithGun(player),
                    "fixture must be underwater while holding the real gun");
            UnderwaterGunHands.Scope view = UnderwaterGunHands.enter(player);
            try {
                helper.assertTrue(player.getMainHandItem().isEmpty(),
                        "underwater main-hand read must project to EMPTY inside the action scope");
            } finally {
                UnderwaterGunHands.exit(view);
            }
            helper.assertTrue(player.getInventory().getItem(0) == gun,
                    "real inventory slot must keep the exact gun stack object");
            helper.assertTrue(ItemStack.matches(gun, player.getInventory().getItem(0)),
                    "gun stack and its components must be unchanged by the view");

            // 入水后重新落地：读数必须与"真空手站水里"完全一致。
            // 空手 1.0 × BLOCK_BREAK_SPEED 1.0（枪的 +4.0 在作用域内被剔除）×
            // SUBMERGED_MINING_SPEED 0.2 = 0.2F。
            player.setOnGround(true);
            float waterSpeed = player.getDestroySpeed(Blocks.STONE.defaultBlockState());
            helper.assertTrue(Math.abs(waterSpeed - 0.2F) < 0.001F,
                    "underwater mining must equal a bare-handed player on ground (0.2F), got " + waterSpeed);

            Zombie waterTarget = helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 1, 2));
            float waterHealth = waterTarget.getHealth();
            player.attack(waterTarget);
            float waterDamage = waterHealth - waterTarget.getHealth();
            waterTarget.discard();

            // 空手对照：vanilla 里枪不在手上就不会带它的装备修饰，所以对照必须同时
            // 摘掉枪与两次 addEquippedModifiers 加的瞬时修饰，再在同一次水下、同一
            // tick 状态（每次 attack 都会 resetAttackStrengthTicker）打一只同种目标。
            Zombie bareTarget = helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 1, 2));
            ItemStack heldGun = player.getInventory().getItem(0);
            player.getInventory().setItem(0, ItemStack.EMPTY);
            AttributeInstance bareAttack = player.getAttribute(Attributes.ATTACK_DAMAGE);
            if (bareAttack != null) {
                bareAttack.removeModifier(ATTACK_MODIFIER);
            }
            float bareHealth = bareTarget.getHealth();
            player.attack(bareTarget);
            float bareDamage = bareHealth - bareTarget.getHealth();
            bareTarget.discard();
            player.getInventory().setItem(0, heldGun);
            if (bareAttack != null) {
                bareAttack.addTransientModifier(ATTACK_MODIFIER);
            }
            helper.assertTrue(Math.abs(waterDamage - bareDamage) < 0.05F,
                    "underwater attack with the gun must land exactly like an empty hand: gun="
                            + waterDamage + " bare=" + bareDamage);

            assertChestOpensWithEmptyHand(helper, gun);
            helper.succeed();
        } finally {
            GameTestPlayers.removeAll(helper, players);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void gunActionsAreBlockedUnderwater(GameTestHelper helper) {
        if (skipWithoutTacz(helper)) {
            return;
        }
        List<ServerPlayer> players = new ArrayList<>();
        try {
            ServerPlayer player = GameTestPlayers.create(helper, GameType.SURVIVAL,
                    Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))));
            players.add(player);
            player.getInventory().selected = 0;
            player.getInventory().setItem(0, gunFixture(helper));
            moveEyeIntoFluid(helper, player, Blocks.WATER.defaultBlockState());
            Object operator = UnderwaterGunHands.operator(player);
            helper.assertTrue(operator != null, "TaCZ operator must be available for the gun fixture");

            Supplier<Float> zero = () -> 0.0F;
            Object shootResult = OperatorApi.SHOOT.invoke(operator, zero, zero);
            helper.assertTrue(shootResult == ShootApi.NOT_GUN,
                    "underwater shoot must return ShootResult.NOT_GUN, got " + shootResult);

            OperatorApi.AIM.invoke(operator, true);
            helper.assertTrue(!(Boolean) OperatorApi.GET_AIMING.invoke(operator),
                    "underwater aim(true) must not start aiming");

            OperatorApi.BOLT.invoke(operator);
            helper.assertTrue(!(Boolean) OperatorApi.GET_BOLTING.invoke(operator),
                    "underwater bolt() must not start bolting");

            long meleeBefore = (Long) OperatorApi.GET_MELEE_COOLDOWN.invoke(operator);
            OperatorApi.MELEE.invoke(operator);
            long meleeAfter = (Long) OperatorApi.GET_MELEE_COOLDOWN.invoke(operator);
            helper.assertTrue(meleeBefore == meleeAfter,
                    "underwater melee must not change the melee cooldown");

            OperatorApi.RELOAD.invoke(operator);
            helper.assertTrue(!UnderwaterGunHands.isReloading(player),
                    "underwater reload() must not enter a reloading state");
            helper.succeed();
        } catch (ReflectiveOperationException e) {
            helper.assertTrue(false, "TaCZ action reflection failed: " + e);
        } finally {
            GameTestPlayers.removeAll(helper, players);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 120)
    public static void landStartedReloadIsCancelledAfterEnteringWater(GameTestHelper helper) {
        if (skipWithoutTacz(helper)) {
            return;
        }
        List<ServerPlayer> players = new ArrayList<>();
        try {
            ServerPlayer player = GameTestPlayers.create(helper, GameType.SURVIVAL,
                    Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))));
            players.add(player);
            ItemStack gun = gunFixture(helper);
            player.getInventory().selected = 0;
            player.getInventory().setItem(0, gun);

            Object operator = UnderwaterGunHands.operator(player);
            helper.assertTrue(operator != null, "TaCZ operator must be available for the gun fixture");
            OperatorApi.INITIAL_DATA.invoke(operator);
            OperatorApi.RELOAD.invoke(operator);
            if (!UnderwaterGunHands.isReloading(player)) {
                // 部分枪（如 inventory-ammo 型）不会在 operator.reload() 里进入状态机；
                // 这个用例验证的是“入水后 tickReloadState 入口取消已排队状态”，
                // 因此手工把状态机置为 reloading，fixture 不依赖具体枪的弹药来源。
                forceReloadState(player, helper);
            }
            // 断言读的是 ShooterDataHolder.reloadStateType（reload()/tickReloadState() 真正写的那份）。
            // getSynReloadState() 读的是 ModSyncedEntityData 的同步镜像，只在 LivingEntity#tick
            // 的 RETURN 里刷新；GameTest 的替身玩家不进实体管理器、不被 tick，那份镜像永远是默认值。
            helper.assertTrue(UnderwaterGunHands.isReloading(player),
                    "fixture must start a reload on land before entering water");

            moveEyeIntoFluid(helper, player, Blocks.WATER.defaultBlockState());
            Object reload = shooterField(player, "tacz$reload");
            helper.assertTrue(reload != null, "TaCZ LivingEntity reload component must be present");
            ReloadApi.TICK.invoke(reload);

            helper.assertTrue(!UnderwaterGunHands.isReloading(player),
                    "entering water must cancel the reload started on land");
            helper.assertTrue(player.getInventory().getItem(0) == gun,
                    "cancelling a reload must not touch the real gun stack");
            helper.succeed();
        } catch (ReflectiveOperationException e) {
            helper.assertTrue(false, "TaCZ reload reflection failed: " + e);
        } finally {
            GameTestPlayers.removeAll(helper, players);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 60)
    public static void eyeInLavaAlsoHidesTheGunHands(GameTestHelper helper) {
        if (skipWithoutTacz(helper)) {
            return;
        }
        List<ServerPlayer> players = new ArrayList<>();
        try {
            ServerPlayer player = GameTestPlayers.create(helper, GameType.SURVIVAL,
                    Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))));
            players.add(player);
            ItemStack gun = gunFixture(helper);
            player.getInventory().selected = 0;
            player.getInventory().setItem(0, gun);
            // baseTick 的岩浆伤害与眼位判据无关；先免疫，避免替身被烧掉影响断言。
            player.setInvulnerable(true);

            moveEyeIntoFluid(helper, player, Blocks.LAVA.defaultBlockState());
            helper.assertTrue(!player.getEyeInFluidType().isAir(),
                    "lava at eye level must be a non-air eye fluid");
            helper.assertTrue(UnderwaterGunHands.isUnderwaterWithGun(player),
                    "eye-in-lava must qualify as the any-fluid gun condition");
            UnderwaterGunHands.Scope view = UnderwaterGunHands.enter(player);
            try {
                helper.assertTrue(player.getMainHandItem().isEmpty(),
                        "lava main-hand read must project to EMPTY inside the action scope");
            } finally {
                UnderwaterGunHands.exit(view);
            }
            helper.assertTrue(player.getInventory().getItem(0) == gun,
                    "the lava view must leave the real gun stack untouched");
            helper.assertTrue(ItemStack.matches(gun, player.getInventory().getItem(0)),
                    "gun stack and its components must be unchanged by the lava view");
            helper.succeed();
        } finally {
            GameTestPlayers.removeAll(helper, players);
        }
    }

    private static void assertChestOpensWithEmptyHand(GameTestHelper helper, ItemStack gun) {
        ServerLevel level = helper.getLevel();
        BlockPos chestRel = new BlockPos(2, 1, 2);
        helper.setBlock(chestRel, Blocks.CHEST);
        FakePlayer fake = new FakePlayer(level,
                new GameProfile(UUID.randomUUID(), "dbx-e5a-chest"));
        try {
            fake.getInventory().selected = 0;
            fake.getInventory().setItem(0, gun.copy());
            moveEyeIntoFluid(helper, fake, Blocks.WATER.defaultBlockState());
            BlockPos chest = helper.absolutePos(chestRel);
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(chest), Direction.UP, chest, false);
            InteractionResult result = fake.gameMode.useItemOn(
                    fake, level, fake.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
            helper.assertTrue(result.consumesAction(),
                    "underwater gun-on-chest must fall through to the empty-hand chest path, got " + result);
            helper.assertTrue(!fake.getInventory().getItem(0).isEmpty(),
                    "opening a chest must not consume or replace the real gun stack");
        } finally {
            fake.discard();
        }
    }

    /**
     * 批次 1204 收口：本类用 {@code @GameTestHolder} 自动注册，而默认
     * {@code runGameTestServer} / {@code -PwithCdg} 打开的命名空间就是
     * {@code dimblend_experience}——没有 TaCZ 时 3 个用例会因为造不出枪械夹具直接红。
     * 缺 TaCZ 一律 SKIP（与 {@code BeaconMassGameTests} 同一口径），不是回归；
     * {@code -Pbatch1204GameTestModsDir} 夹具里 TaCZ 在场，用例才真正开跑。
     */
    private static boolean skipWithoutTacz(GameTestHelper helper) {
        if (ModList.get().isLoaded("tacz")) {
            return false;
        }
        LogUtils.getLogger().warn("[underwater gametest] SKIPPED: tacz 不在场，无法构造枪械夹具");
        helper.succeed();
        return true;
    }

    private static ItemStack gunFixture(GameTestHelper helper) {
        Item item = BuiltInRegistries.ITEM.get(GUN_ITEM_ID);
        helper.assertTrue(item != Items.AIR, "TaCZ gun item fixture is missing: " + GUN_ITEM_ID);
        ItemStack gun = new ItemStack(item);
        try {
            Object iGun = GunApi.GET_OR_NULL.invoke(null, gun);
            helper.assertTrue(iGun != null, "fixture item must implement IGun: " + GUN_ITEM_ID);
            GunApi.SET_GUN_ID.invoke(iGun, gun, GUN_ID);
            GunApi.SET_AMMO.invoke(iGun, gun, 0);
            GunApi.SET_BULLET.invoke(iGun, gun, true);
            GunApi.SET_DUMMY_AMMO.invoke(iGun, gun, 30);
        } catch (ReflectiveOperationException | RuntimeException e) {
            helper.assertTrue(false, "failed to prepare TaCZ gun fixture: " + e);
        }
        gun.set(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS,
                gun.getOrDefault(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS,
                        ItemAttributeModifiers.EMPTY)
                        .withModifierAdded(Attributes.ATTACK_DAMAGE, ATTACK_MODIFIER,
                                net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
                        .withModifierAdded(Attributes.BLOCK_BREAK_SPEED, MINING_MODIFIER,
                                net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND));
        return gun;
    }

    private static void addEquippedModifiers(ServerPlayer player) {
        AttributeInstance attack = player.getAttribute(Attributes.ATTACK_DAMAGE);
        AttributeInstance speed = player.getAttribute(Attributes.BLOCK_BREAK_SPEED);
        if (attack != null) {
            attack.addTransientModifier(ATTACK_MODIFIER);
        }
        if (speed != null) {
            speed.addTransientModifier(MINING_MODIFIER);
        }
    }

    /**
     * 把玩家眼位放进一块真实流体；{@code baseTick} 刷新眼位流体后才算"眼在流体里"。
     *
     * <p>判据是眼位级任意非空气流体：{@code getEyeInFluidType()} 必须等于该方块流体的
     * {@code FluidType}（水/岩浆/… 同一条 NeoForge 路径）。</p>
     */
    private static void moveEyeIntoFluid(GameTestHelper helper, Player player, BlockState fluid) {
        ServerLevel level = helper.getLevel();
        BlockPos eye = BlockPos.containing(player.getX(), player.getEyeY(), player.getZ());
        level.setBlockAndUpdate(eye, fluid);
        player.baseTick();
        helper.assertTrue(player.getEyeInFluidType() == fluid.getFluidState().getFluidType(),
                "fixture failed to put the player's eyes inside " + fluid + " at " + eye);
    }

    private static void forceReloadState(ServerPlayer player, GameTestHelper helper) {
        Object data = UnderwaterGunHands.dataHolder(player);
        helper.assertTrue(data != null, "TaCZ ShooterDataHolder must be available for the reload fixture");
        StateApi.forceReload(data, helper);
    }

    private static Object shooterField(Player player, String name) {
        Class<?> type = player.getClass();
        while (type != null && type != Object.class) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(player);
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    private static final class GunApi {
        private static final Class<?> TYPE = findClass("com.tacz.guns.api.item.IGun");
        private static final Method GET_OR_NULL = method(TYPE, "getIGunOrNull", ItemStack.class);
        private static final Method SET_GUN_ID = method(TYPE, "setGunId", ItemStack.class,
                ResourceLocation.class);
        private static final Method SET_AMMO = method(TYPE, "setCurrentAmmoCount", ItemStack.class, int.class);
        private static final Method SET_BULLET = method(TYPE, "setBulletInBarrel", ItemStack.class, boolean.class);
        private static final Method SET_DUMMY_AMMO = method(TYPE, "setDummyAmmoAmount", ItemStack.class, int.class);
    }

    private static final class ShootApi {
        private static final Class<?> TYPE = findClass("com.tacz.guns.api.entity.ShootResult");
        private static final Object NOT_GUN = staticField(TYPE, "NOT_GUN");
    }

    private static final class OperatorApi {
        private static final Class<?> TYPE = findClass("com.tacz.guns.api.entity.IGunOperator");
        private static final Method SHOOT = method(TYPE, "shoot", Supplier.class, Supplier.class);
        private static final Method RELOAD = method(TYPE, "reload");
        private static final Method AIM = method(TYPE, "aim", boolean.class);
        private static final Method BOLT = method(TYPE, "bolt");
        private static final Method MELEE = method(TYPE, "melee");
        private static final Method INITIAL_DATA = method(TYPE, "initialData");
        private static final Method GET_AIMING = method(TYPE, "getSynIsAiming");
        private static final Method GET_BOLTING = method(TYPE, "getSynIsBolting");
        private static final Method GET_MELEE_COOLDOWN = method(TYPE, "getSynMeleeCoolDown");
    }

    private static final class ReloadApi {
        private static final Class<?> COMPONENT = findClass("com.tacz.guns.entity.shooter.LivingEntityReload");
        private static final Method TICK = method(COMPONENT, "tickReloadState");
    }

    private static final class StateApi {
        private static final Class<?> HOLDER = findClass("com.tacz.guns.entity.shooter.ShooterDataHolder");
        private static final Class<?> STATE_TYPE = findClass("com.tacz.guns.api.entity.ReloadState$StateType");
        private static final Field RELOAD_STATE = field(HOLDER, "reloadStateType");
        private static final Field RELOAD_TIMESTAMP = field(HOLDER, "reloadTimestamp");
        private static final Object EMPTY_FEEDING = staticField(STATE_TYPE, "EMPTY_RELOAD_FEEDING");

        private static void forceReload(Object data, GameTestHelper helper) {
            try {
                helper.assertTrue(RELOAD_STATE != null && RELOAD_TIMESTAMP != null && EMPTY_FEEDING != null,
                        "TaCZ reload-state fixture fields must be available");
                RELOAD_STATE.set(data, EMPTY_FEEDING);
                RELOAD_TIMESTAMP.setLong(data, System.currentTimeMillis());
            } catch (ReflectiveOperationException | RuntimeException e) {
                helper.assertTrue(false, "failed to force TaCZ reload state: " + e);
            }
        }
    }

    private static Class<?> findClass(String name) {
        try {
            return Class.forName(name, false, UnderwaterGunGameTests.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError ignored) {
            return null;
        }
    }

    private static Method method(Class<?> owner, String name, Class<?>... parameters) {
        if (owner == null) {
            return null;
        }
        try {
            return owner.getMethod(name, parameters);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static Object staticField(Class<?> owner, String name) {
        if (owner == null) {
            return null;
        }
        try {
            return owner.getField(name).get(null);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static Field field(Class<?> owner, String name) {
        if (owner == null) {
            return null;
        }
        try {
            return owner.getField(name);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private UnderwaterGunGameTests() {
    }
}
