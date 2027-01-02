package dimblend.experience.advancement;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.advancements.AdvancementNode;

/**
 * DBL 专属成就树的静态定义：root、21 个子成就的注册名与服务器侧授予入口。
 *
 * <p>本类只碰数据与 {@link ServerPlayer}，不含任何客户端 UI 依赖。散点格子见
 * {@link DblScatterLayout}，客户端落点见 {@link DblClientScatter}。</p>
 *
 * <p>21 个子项 JSON（加 root 共 22 份）全部位于 {@code data/dimblend_experience/advancement/dbl/}，父节点统一是
 * {@link #ROOT_ID}。全部子项在 JSON 里都是 {@code challenge} 且 {@code hidden: true}：
 * 未解锁时不显示在标签页里，解锁后才在外圈环带上点亮；环带半径只在客户端散点布局里使用。</p>
 */
public final class DblAdvancements {
    public static final String MOD_ID = "dimblend_experience";
    public static final String DBL_PATH = "dbl";
    public static final ResourceLocation ROOT_ID = ResourceLocation.fromNamespaceAndPath(MOD_ID, "dbl/root");

    /** {@code inventory_changed} 类成就共用的判据名（每棵树里唯一即可）。 */
    public static final String CRITERION_HAS_ITEM = "has_item";
    /** {@code nope_water}：手持水桶放置方块。 */
    public static final String CRITERION_PLACED_WATER_BUCKET = "placed_water_bucket";
    public static final String CRITERION_REACH_88_MPH = "reach_88_mph";
    public static final String CRITERION_FRAGILE_STONE_FORMED = "fragile_stone_formed";
    public static final String CRITERION_HEARD_SPECIAL_HORN = "heard_special_horn";
    public static final String CRITERION_CABINET_FIRED = "cabinet_fired";
    public static final String CRITERION_LIT_STOVE_SLIME = "lit_stove_slime";
    public static final String CRITERION_EAT_ITEM = "eat_item";
    public static final String CRITERION_EAT_BITE = "eat_bite";
    public static final String CRITERION_CLEANED_CREATIVE_SLAB = "cleaned_creative_slab";
    public static final String CRITERION_OBTAINED_COLORED_WINE = "obtained_colored_wine";
    public static final String CRITERION_PORTABLE_ENGINE_SELF_DESTRUCT = "portable_engine_self_destruct";
    public static final String CRITERION_STEAM_ENGINE_OVERLOAD = "steam_engine_overload";
    public static final String CRITERION_DIESEL_ENGINE_OVERLOAD = "diesel_engine_overload";
    public static final String CRITERION_ELECTRIC_MOTOR_OVERLOAD = "electric_motor_overload";
    public static final String CRITERION_COLLECTED_FIVE_LIGHTSABERS = "collected_five_lightsabers";
    public static final String CRITERION_LAVA_MELTED_SABLE_BLOCK = "lava_melted_sable_block";
    public static final String CRITERION_QUENCHED_LAVA_SOURCE = "quenched_lava_source";
    public static final String CRITERION_STOOD_ON_SURFACE_BEDROCK = "stood_on_surface_bedrock";
    public static final String CRITERION_LASER_TEASED_CAT = "laser_teased_cat";
    public static final String CRITERION_HIGH_FALL_DOUBLE_JUMP = "high_fall_double_jump";

    /** 存活子项 21 个：3 项本模组玩法 + 18 项挑战，全部靠代码里的 impossible 判据授予。 */
    public static final ResourceLocation TRAIN_ENDER_CHEST = child("train_ender_chest");
    public static final ResourceLocation THREE_IN_ONE = child("three_in_one");
    public static final ResourceLocation ATLAS_CREATION = child("atlas_creation");
    public static final ResourceLocation BACK_TO_THE_FUTURE = child("back_to_the_future");
    public static final ResourceLocation NOPE_WATER = child("nope_water");
    public static final ResourceLocation NOPE_COBBLE = child("nope_cobble");
    public static final ResourceLocation CHOOOOOOOO = child("choooooooo");
    public static final ResourceLocation BAZOOOOKA = child("bazooooka");
    public static final ResourceLocation TASTY_AND_FLAMMABLE = child("tasty_and_flammable");
    public static final ResourceLocation SHES_GORGEOUS = child("shes_gorgeous");
    public static final ResourceLocation DRINK_DRIVING = child("drink_driving");
    public static final ResourceLocation PORTABLE = child("portable");
    public static final ResourceLocation OVERPRESSURE = child("overpressure");
    public static final ResourceLocation BOOM_BOOM_BOOM = child("boom_boom_boom");
    public static final ResourceLocation MY_EARS = child("my_ears");
    public static final ResourceLocation LIGHTSABER_COLLECTION = child("lightsaber_collection");
    public static final ResourceLocation DONT_TOUCH_MY_CAR = child("dont_touch_my_car");
    public static final ResourceLocation NOT_COOL_MAN = child("not_cool_man");
    public static final ResourceLocation HOW_DID_I_GET_HERE = child("how_did_i_get_here");
    public static final ResourceLocation CAT_TEASER = child("cat_teaser");
    public static final ResourceLocation LANDING_DOUBLE_JUMP_PRO_MAX = child("landing_double_jump_pro_max");

    /** 21 个子成就（不含 root）。 */
    public static final Set<ResourceLocation> ALL_CHILDREN = setOf(
            TRAIN_ENDER_CHEST, THREE_IN_ONE, ATLAS_CREATION,
            BACK_TO_THE_FUTURE, NOPE_WATER, NOPE_COBBLE, CHOOOOOOOO, BAZOOOOKA, TASTY_AND_FLAMMABLE,
            SHES_GORGEOUS, DRINK_DRIVING, PORTABLE, OVERPRESSURE, BOOM_BOOM_BOOM, MY_EARS,
            LIGHTSABER_COLLECTION, DONT_TOUCH_MY_CAR, NOT_COOL_MAN, HOW_DID_I_GET_HERE, CAT_TEASER,
            LANDING_DOUBLE_JUMP_PRO_MAX);

    private DblAdvancements() {
    }

    public static ResourceLocation child(String name) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, DBL_PATH + "/" + name);
    }

    public static boolean isRoot(@Nullable ResourceLocation id) {
        return ROOT_ID.equals(id);
    }

    public static boolean isRoot(@Nullable AdvancementNode node) {
        return node != null && isRoot(node.holder().id());
    }

    /** 任意一个属于 DBL 成就树的节点（root 自身或其后代）。 */
    public static boolean isInTab(@Nullable AdvancementNode node) {
        return node != null && isRoot(node.root());
    }

    /**
     * 安全授予：玩家/判据为空、死亡、旁观者、进度已完成，或成就没加载时都静默跳过。
     *
     * @return 本次是否真的点亮了判据
     */
    public static boolean award(@Nullable ServerPlayer player, @Nullable ResourceLocation advancementId,
                                @Nullable String criterionKey) {
        if (player == null || !player.isAlive() || player.isSpectator()
                || advancementId == null || criterionKey == null) {
            return false;
        }
        AdvancementHolder holder = player.server.getAdvancements().get(advancementId);
        if (holder == null) {
            return false;
        }
        if (player.getAdvancements().getOrStartProgress(holder).isDone()) {
            return false;
        }
        return player.getAdvancements().award(holder, criterionKey);
    }

    /** 玩家的该成就还没有点亮（成就未加载时为 false，调用方据此省掉扫描）。 */
    public static boolean isPending(ServerPlayer player, @Nullable ResourceLocation advancementId) {
        if (player == null || advancementId == null) {
            return false;
        }
        AdvancementHolder holder = player.server.getAdvancements().get(advancementId);
        return holder != null && !player.getAdvancements().getOrStartProgress(holder).isDone();
    }

    private static Set<ResourceLocation> setOf(ResourceLocation... ids) {
        Set<ResourceLocation> set = new LinkedHashSet<>(ids.length * 2);
        Collections.addAll(set, ids);
        return Collections.unmodifiableSet(set);
    }
}