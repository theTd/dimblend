package dimblend.experience.advancement.guide;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import dimblend.experience.compat.copycat.CopycatObsidianHardness;

/**
 * 指南成就触发规则的纯函数核心（不碰世界/玩家状态，单测可直接锁定行为）。
 *
 * <p>CREATE 6.0.10 的 {@code DisplayLinkBlockItem} 二次点击 {@code useOn} 走原版
 * {@code BlockItem.place} → {@code Level.setBlock}（抓快照）→
 * {@code CommonHooks.onPlaceItemIntoWorld} 里统一触发
 * {@code BlockEvent.EntityPlaceEvent}，因此摆放成功一定会走到 {@code GuideTriggerHandler.onPlace}。
 * {@code DisplayLinkBlock#getStateForPlacement} 把 {@code DirectionalBlock.FACING} 设为
 * {@code context.getClickedFace()}，所以被连接的方块位于 {@code FACING} 的反方向。</p>
 */
public final class GuideTriggerRules {
    public static final String DISPLAY_LINK_ID = "create:display_link";
    public static final String PHYSICS_BOGEY_ID = "simurail:physics_bogey";
    public static final String FROGPORT_GRAPPLE_ID = "creatorsword:frogport_grapple";
    public static final String CAPTURE_BOX_ID = "creatorsword:capture_box";
    public static final String THRUSTER_ID = "createpropulsion:thruster";
    public static final String ION_THRUSTER_ID = "createpropulsion:ion_thruster";
    public static final String ANALOG_TRANSMISSION_ID = "simulated:analog_transmission";
    public static final String OIL_SCANNER_ID = "createdieselgenerators:oil_scanner";
    public static final String ALTERNATOR_ID = "createaddition:alternator";
    public static final String BIODIESEL_FLUID_ID = "createdieselgenerators:biodiesel";
    public static final String FLOWING_BIODIESEL_FLUID_ID = "createdieselgenerators:flowing_biodiesel";
    public static final String WRENCH_ID = "create:wrench";
    public static final String STEERING_CONNECTOR_ID = "simurail:steering_connector";
    public static final String AMETHYST_SHARD_ID = "minecraft:amethyst_shard";
    public static final String CREATIVE_COPYCAT_SLAB_ID = "dimblend_blocks:creative_copycat_slab";
    public static final String CREATIVE_CLEAN_COPYCAT_SLAB_ID = "dimblend_blocks:creative_clean_copycat_slab";
    public static final String LIGHTSABER_NAMESPACE = "create_sabers";
    public static final String FRONTLIGHT_NAMESPACE = "dndecor";

    public static final String FROGPORT_GRAPPLE_CRITERION = "frogport_grapple";
    public static final String CAPTURE_BOX_CRITERION = "capture_box";

    /** 威胁「矿物贫瘠」（地表）：累计挖掘的铜矿石数量目标。 */
    public static final int COPPER_ORE_TARGET = 64;
    /** 生存「远行限制」：|z| 到达旋转维度边界（{@code DepthCurse.BOUNDARY}）即触发。 */
    public static final int TRAVEL_LIMIT_Z = 256;
    /** 列车「始终加载」：|z| 到达 Sable 子世界跟踪范围边缘（320 格）即触发。 */
    public static final int ALWAYS_LOADED_Z = 320;
    /** 拍击把 Sable 子世界推到 {@code SableAttackPushCapRules.MAX_PUSH_SPEED}（1 m/s）时的线速度。 */
    public static final double PUNCH_CAP_SPEED = 1.0D;
    /** 拍击包与左键 START 包之间若隔了一个物理 tick，允许的阻尼/重力损耗（5%）。 */
    public static final double PUNCH_CAP_TOLERANCE = 0.05D;

    /** 显式列出的储存方块 id（Container / ItemHandler 能力在运行期另外判定）。 */
    public static final Set<String> STORAGE_BLOCK_IDS = Set.of(
            "create:item_vault",
            "create_connected:item_silo",
            "dimblend_blocks:train_ender_chest");

    public static final List<String> CARRY_ANIMAL_CRITERIA = List.of(
            FROGPORT_GRAPPLE_CRITERION, CAPTURE_BOX_CRITERION);

    private GuideTriggerRules() {
    }

    /** 显示连接器附着的方块坐标：FACING 指向点击的面，被附着方块在 FACING 的反方向。 */
    public static BlockPos attachedPos(BlockPos linkPos, Direction facing) {
        return linkPos.relative(facing.getOpposite());
    }

    public static boolean isPhysicsBogey(@Nullable String blockId) {
        return PHYSICS_BOGEY_ID.equals(blockId);
    }

    public static boolean isStorageBlockId(@Nullable String blockId) {
        return blockId != null && STORAGE_BLOCK_IDS.contains(blockId);
    }

    /** 背包扫描到的物品 → carry_animals 的判据名；非目标物品返回 null。 */
    @Nullable
    public static String carryAnimalCriterion(@Nullable String itemId) {
        if (FROGPORT_GRAPPLE_ID.equals(itemId)) {
            return FROGPORT_GRAPPLE_CRITERION;
        }
        if (CAPTURE_BOX_ID.equals(itemId)) {
            return CAPTURE_BOX_CRITERION;
        }
        return null;
    }

    /** 背包扫描到的物品 → 直接授予的 power 卡片 slug；非目标物品返回 null。 */
    @Nullable
    public static String powerItemCardSlug(@Nullable String itemId) {
        if (THRUSTER_ID.equals(itemId)) {
            return "rocket_power";
        }
        if (OIL_SCANNER_ID.equals(itemId)) {
            return "oil_scanner";
        }
        return null;
    }

    /** 列车「可以断开的动力」：持有模拟传动器（{@code simulated:analog_transmission}）。 */
    public static boolean isAnalogTransmissionItem(@Nullable String itemId) {
        return ANALOG_TRANSMISSION_ID.equals(itemId);
    }

    /** 列车「其他动力」：持有推进器或离子推进器。 */
    public static boolean isAlternativeThrusterItem(@Nullable String itemId) {
        return THRUSTER_ID.equals(itemId) || ION_THRUSTER_ID.equals(itemId);
    }

    /** 生存「远行限制」：只有旋转维度带 lane，走出 |z| ≥ 256 就离开铁轨的庇护。 */
    public static boolean travelLimitReached(int z) {
        return Math.abs(z) >= TRAVEL_LIMIT_Z;
    }

    /** 列车「始终加载」：到达旋转维度 |z| ≥ 320。 */
    public static boolean alwaysLoadedReached(int z) {
        return Math.abs(z) >= ALWAYS_LOADED_Z;
    }

    /** 威胁「矿物贫瘠」计数：id 含 {@code copper_ore} 的方块都算（原版与各 mod 的铜矿，类型不限）。 */
    public static boolean isCopperOre(@Nullable String blockId) {
        return blockId != null && blockId.contains("copper_ore");
    }

    public static boolean copperOreTargetReached(int mined) {
        return mined >= COPPER_ORE_TARGET;
    }

    /** 列车「车辆装甲」：累计放置的 Copycats / Create / Create Connected 伪装方块数量目标（决策 #9 的 63 块口径，不含 copyfox）。 */
    public static final int COPYCAT_PLACE_TARGET = 512;
    /** 「车辆装甲」排除的伪装狐狸命名空间（只有 {@link #isVehicleArmorCopycat(String)} 的三个命名空间计数）。 */
    public static final String COPYFOX_NAMESPACE = "copyfoxies";

    /**
     * 区域矿物卡的 ore slug：把真实矿块 id 归一成 13 个矿物词（regions 页卡 id 的后缀）。
     * 顺序敏感：下界石英 / 下界金矿 / 镶金黑石先判，其余按 {@code *_ore} 片段匹配
     * （原版深板岩与各 mod 变体通用）。
     */
    @Nullable
    public static String oreSlug(@Nullable String blockId) {
        if (blockId == null) {
            return null;
        }
        if (blockId.equals("minecraft:nether_quartz_ore")) return "quartz";
        if (blockId.equals("minecraft:nether_gold_ore") || blockId.equals("minecraft:gilded_blackstone")) return "gold";
        if (blockId.contains("coal_ore")) return "coal";
        if (blockId.contains("copper_ore")) return "copper";
        if (blockId.contains("iron_ore")) return "iron";
        if (blockId.contains("zinc_ore")) return "zinc";
        if (blockId.contains("gold_ore")) return "gold";
        if (blockId.contains("emerald_ore")) return "emerald";
        if (blockId.contains("lapis_ore")) return "lapis";
        if (blockId.contains("redstone_ore")) return "redstone";
        if (blockId.contains("diamond_ore")) return "diamond";
        if (blockId.contains("platinum_ore")) return "platinum";
        if (blockId.contains("saltpeter_ore")) return "saltpeter";
        if (blockId.contains("deepsilver_ore")) return "silver";
        return null;
    }

    /**
     * 区域矿物卡 id 的栈前缀：卡名并不总和 lane 同名——{@code deeperdarker} 栈缩写为
     * {@code deeper_}（deeper_coal …），{@code voidscape} 栈缩写为 {@code void_}（void_root …），
     * 其余与 lane 同名。
     */
    @Nullable
    public static String regionsCardPrefix(@Nullable String lane) {
        if (lane == null || lane.isEmpty()) {
            return null;
        }
        return switch (lane) {
            case "deeperdarker" -> "deeper";
            case "voidscape" -> "void";
            default -> lane;
        };
    }

    /**
     * 区域矿物卡 slug = {@code <regionsCardPrefix(lane)>_<oreSlug>}（例如 nether + 下界金矿 →
     * {@code nether_gold}，deeperdarker + 深板岩煤矿 → {@code deeper_coal}）；非矿块返回 null。
     */
    @Nullable
    public static String regionsOreCardSlug(@Nullable String lane, @Nullable String blockId) {
        String prefix = regionsCardPrefix(lane);
        String ore = oreSlug(blockId);
        if (prefix == null || ore == null) {
            return null;
        }
        return prefix + "_" + ore;
    }

    /** 列车「车辆装甲」：只有 Copycats / Create / Create Connected 三个命名空间里路径含 {@code copycat} 的伪装方块（决策 #9，与 {@code CopycatObsidianHardness.isCopycatId} 1:1 的 63 块）。 */
    public static boolean isVehicleArmorCopycat(@Nullable String blockId) {
        return CopycatObsidianHardness.isCopycatId(namespace(blockId), path(blockId));
    }

    /**
     * 一次放置事件里「实际落地」的一个方块快照（纯数据）：落点 + 放置后的方块 id。
     * 单方块事件只有 1 条；{@code BlockEvent.EntityMultiPlaceEvent} 每个被抓取的快照各 1 条。
     */
    public record PlacementSnapshot(BlockPos pos, String blockId) {
    }

    /**
     * 「车辆装甲」放置计数器在一次放置事件后的增量（纯逻辑）：
     *
     * <ul>
     *   <li>事件被取消（被保护/领地/其它模组拦截）→ 恒 0：NeoForge 会把本次全部快照回滚，方块
     *       根本没落地，不能把 511 白推过 512。</li>
     *   <li>未取消 → 快照里车辆装甲伪装方块（{@link #isVehicleArmorCopycat(String)}）的<b>不同落点</b>
     *       数：{@code EntityMultiPlaceEvent}（床/双联方块等一次点击生成多个快照）有几个落地就计几，
     *       同一落点重复出现只计一次；普通单方块事件即 0 或 1。</li>
     * </ul>
     */
    public static int copycatPlacementIncrement(boolean canceled, @Nullable List<PlacementSnapshot> snapshots) {
        if (canceled || snapshots == null || snapshots.isEmpty()) {
            return 0;
        }
        Set<BlockPos> counted = new HashSet<>();
        for (PlacementSnapshot snapshot : snapshots) {
            if (snapshot != null && snapshot.pos() != null && isVehicleArmorCopycat(snapshot.blockId())) {
                counted.add(snapshot.pos());
            }
        }
        return counted.size();
    }

    public static boolean copycatPlaceTargetReached(int placed) {
        return placed >= COPYCAT_PLACE_TARGET;
    }

    /** 创造光剑（Create Sabers）：命名空间 {@code create_sabers}，路径以 {@code _saber} 结尾。 */
    public static boolean isLightsaberId(@Nullable String itemId) {
        return namespace(itemId).equals(LIGHTSABER_NAMESPACE) && path(itemId).endsWith("_saber");
    }

    /** 列车「用砖块装饰车架」：两种创造模式伪装台阶（原版与洁净变体）。 */
    public static boolean isCamoSlab(@Nullable String blockId) {
        return CREATIVE_COPYCAT_SLAB_ID.equals(blockId) || CREATIVE_CLEAN_COPYCAT_SLAB_ID.equals(blockId);
    }

    /** dndecor 的前照灯家族（工业前照灯等），可被紫水晶点亮。 */
    public static boolean isFrontlightId(@Nullable String blockId) {
        return namespace(blockId).equals(FRONTLIGHT_NAMESPACE) && path(blockId).endsWith("_frontlight");
    }

    /**
     * 拍击后的线速度是否正落在「拍击上限 1 m/s」上：{@code SableAttackPushCapRules} 把慢速车
     * 被拍后的速度钳到正好 {@link #PUNCH_CAP_SPEED}；已在行驶的车速度远高于此窗，不会误判。
     */
    public static boolean punchReachesSpeedCap(double speed) {
        return Double.isFinite(speed) && Math.abs(speed - PUNCH_CAP_SPEED) <= PUNCH_CAP_TOLERANCE;
    }

    /** 生存「狩猎」：被杀的是非敌对、非 MONSTER 类别且战利品里会掉出食物（含 FOOD 组件）的生物。 */
    public static boolean huntingPrey(boolean isEnemy, boolean isMonsterCategory, boolean dropsEdible) {
        return !isEnemy && !isMonsterCategory && dropsEdible;
    }

    /**
     * {@code PhysicsBogeyBlock.useItemOn} 把交互让给物品、不打开转向架页面的手持：
     * 扳手、转向连接器、线卷（tag {@code electroenergetics:wire_spools}）。
     */
    public static boolean bogeyToolSkipsPage(@Nullable String itemId, boolean wireSpool) {
        return WRENCH_ID.equals(itemId) || STEERING_CONNECTOR_ID.equals(itemId) || wireSpool;
    }

    /**
     * 手持能朝点击面接轴的 Create 动力方块（齿轮/传动杆等）时，转向架同样把交互让给物品（放轴），
     * 不打开页面。
     */
    public static boolean bogeyShaftItemSkipsPage(boolean kineticBlockItem, boolean hasShaftTowards) {
        return kineticBlockItem && hasShaftTowards;
    }

    /**
     * 原版 {@code ServerPlayerGameMode.useItemOn} 的 {@code flag1}：潜行且手里有物品、且两只手都不
     * sneak-bypass 时整段方块使用（{@code useItemOn}/{@code useWithoutItem}）被跳过，页面打不开。
     * {@code mainSneakBypass}/{@code offSneakBypass} 传 {@code ItemStack.doesSneakBypassUse} 的结果
     * （空手栈恒为 true）。
     */
    public static boolean bogeyUseBlockAllowed(boolean sneaking, boolean anyHandFilled,
                                               boolean mainSneakBypass, boolean offSneakBypass) {
        if (!sneaking || !anyHandFilled) {
            return true;
        }
        return mainSneakBypass && offSneakBypass;
    }

    // ---- Guide (7): A1 / A3 / A5 / A7 --------------------------------------------------

    /** 生存「其他模组武器」：机械师之剑（creatorsword 0.2.8b）。 */
    public static final String CREATOR_SWORD_ID = "creatorsword:creator_sword";
    /**
     * 决策开关（批次 1225 A1 锁定为 {@code true}）：接受 {@code creatorsword} 命名空间下所有真正的
     * 机械师之剑变体——{@link #CREATOR_SWORD_ID} 以及 {@code netherite_creator_sword}、
     * {@code cny_creator_sword}、{@code trial_creator_sword} 与未来的 {@code *creator_sword} 升级。
     * 半成品剑坯（{@code incomplete_creator_sword}、{@code incomplete_netherite_creator_sword}）与
     * 同模组的非剑物品（{@code frogport_grapple}、{@code capture_box}、{@code cogwheel_shield}、
     * {@code crimson_afterglow_smithing_template} 等）一律不算。翻回 {@code false} 时只认精确 id
     * {@link #CREATOR_SWORD_ID}（物品中文名逐字「机械师之剑」）。
     */
    public static final boolean INCLUDE_CREATOR_SWORD_VARIANTS = true;
    public static final String CREATOR_SWORD_NAMESPACE = "creatorsword";

    /** 区域「探险装备」：暮色森林的 5 个符咒（与 curios:charm 标签一致：生命/保管 I–III）。 */
    public static final Set<String> TWILIGHT_CHARM_IDS = Set.of(
            "twilightforest:charm_of_life_1",
            "twilightforest:charm_of_life_2",
            "twilightforest:charm_of_keeping_1",
            "twilightforest:charm_of_keeping_2",
            "twilightforest:charm_of_keeping_3");
    /**
     * 决策开关（默认 {@code false}）：立方护符 {@code twilightforest:cube_talisman} 不算「暮色旗下的护符」
     * （不在符咒家族/curios:charm 标签里）。翻转为 {@code true} 时一并接受。
     */
    public static final boolean INCLUDE_CUBE_TALISMAN = false;
    public static final String TWILIGHT_CUBE_TALISMAN_ID = "twilightforest:cube_talisman";

    /** 生存「落地喷射」：客户端重置前的 {@code fallDistance} 严格大于 16 格才触发。 */
    public static final float LANDING_BOOST_FALL_DISTANCE = 16.0F;

    /** 列车「实体不友好」：原版物品展示框 / 荧光物品展示框。 */
    public static final String ITEM_FRAME_ID = "minecraft:item_frame";
    public static final String GLOW_ITEM_FRAME_ID = "minecraft:glow_item_frame";
    /** 决策开关（默认 {@code true}）：荧光物品展示框同为 {@code ItemFrameItem}/ItemFrame，一并算「摆出物品展示框」。 */
    public static final boolean INCLUDE_GLOW_ITEM_FRAME = true;
    /**
     * 决策开关（批次 1225 A7 锁定为 {@code true}）：只在 Sable 子世界（列车）上摆出物品展示框才触发
     * 「实体不友好」；普通与荧光展示框均计入（见 {@link #INCLUDE_GLOW_ITEM_FRAME}）。翻回 {@code false}
     * 时任意位置摆出都算。
     */
    public static final boolean ITEM_FRAME_ON_SABLE_ONLY = true;
    /** 展示框放置候选的有效期（tick）：RightClickBlock 登记后，同 tick 的 EntityJoinLevelEvent 确认。 */
    public static final int ITEM_FRAME_PENDING_MAX_AGE_TICKS = 2;
    /** 展示框实体落点与点击方块的距离平方上限（贴在点击面外侧=1，留旋转/边角余量到 1.5²）。 */
    public static final double ITEM_FRAME_MATCH_DISTANCE_SQ = 2.25D;

    /**
     * 生存「其他模组武器」：机械师之剑（见 {@link #INCLUDE_CREATOR_SWORD_VARIANTS}）。开启变体时只认
     * {@code creatorsword} 命名空间里路径以 {@code creator_sword} 结尾、且不以 {@code incomplete_}
     * 开头的物品——4 个真实变体与未来的 {@code *creator_sword} 升级都算，半成品剑坯与非剑物品不算。
     */
    public static boolean isCreatorSwordId(@Nullable String itemId) {
        if (INCLUDE_CREATOR_SWORD_VARIANTS) {
            String path = path(itemId);
            return namespace(itemId).equals(CREATOR_SWORD_NAMESPACE)
                    && path.endsWith("creator_sword")
                    && !path.startsWith("incomplete_");
        }
        return CREATOR_SWORD_ID.equals(itemId);
    }

    /** 区域「探险装备」：暮色森林符咒白名单（见 {@link #INCLUDE_CUBE_TALISMAN}）。 */
    public static boolean isTwilightCharmId(@Nullable String itemId) {
        if (itemId == null) {
            return false;
        }
        return TWILIGHT_CHARM_IDS.contains(itemId)
                || (INCLUDE_CUBE_TALISMAN && TWILIGHT_CUBE_TALISMAN_ID.equals(itemId));
    }

    /** 生存「落地喷射」：客户端进入二段跳前累计的下落高度严格超过 16 格（NaN/无穷不算）。 */
    public static boolean qualifiesForLandingBoost(float fallDistance) {
        return Float.isFinite(fallDistance) && fallDistance > LANDING_BOOST_FALL_DISTANCE;
    }

    /** 列车「实体不友好」：手持/实体 id 是否为物品展示框（见 {@link #INCLUDE_GLOW_ITEM_FRAME}）。 */
    public static boolean isItemFrameItem(@Nullable String id) {
        return ITEM_FRAME_ID.equals(id) || (INCLUDE_GLOW_ITEM_FRAME && GLOW_ITEM_FRAME_ID.equals(id));
    }

    /**
     * 列车「实体不友好」：RightClickBlock 登记的展示框放置候选，是否被这次 EntityJoinLevelEvent 确认。
     * 仅当实体不是读盘/结构生成加载（{@code loadedFromDisk=false}）、确实是物品展示框实体、同维度、
     * 落点在点击方块旁（{@link #ITEM_FRAME_MATCH_DISTANCE_SQ}）且候选年龄在
     * {@link #ITEM_FRAME_PENDING_MAX_AGE_TICKS} 之内时才确认。
     */
    public static boolean itemFramePlacementConfirmed(boolean loadedFromDisk, @Nullable String entityTypeId,
                                                      boolean sameDimension, double distanceSq, int ageTicks) {
        if (loadedFromDisk || !isItemFrameItem(entityTypeId) || !sameDimension) {
            return false;
        }
        if (ageTicks < 0 || ageTicks > ITEM_FRAME_PENDING_MAX_AGE_TICKS) {
            return false;
        }
        return Double.isFinite(distanceSq) && distanceSq <= ITEM_FRAME_MATCH_DISTANCE_SQ;
    }

    // ---- Guide (8): 生物燃料 / 动能回收 / 玩家拍击转向架 / 深暗保持安静 / 看守者 16 格 / 奖励车厢陷阱 ----

    /** 深暗「看守者」：检测看守者的半径（Guide (8) 由 8 格改为 16 格）。 */
    public static final double WARDEN_NEARBY_RADIUS = 16.0D;

    /** 决策开关（默认 false）：动能回收卡贴装即算（处于动能回收模式）；翻为 true 时需正在刹车产电。 */
    public static final boolean KINETIC_RECOVERY_REQUIRE_ACTIVE_BRAKING = false;

    /** 深暗「保持安静」柴油机触发潜声传感器的粒子目击判定模式。 */
    public enum DieselSensorVisibilityMode {
        /** 优先授予飞行期间视野+视线目击到粒子的深暗区玩家；无人目击时兜底给距引擎最近且不在 Sable 上的深暗区玩家。 */
        LOS_WITH_FALLBACK,
        /** 收到声波粒子的 96 格内深暗区玩家全部授予（不限视角与遮挡）。 */
        WITHIN_PARTICLE_RANGE,
        /** 仅授予视线目击到粒子的深暗区玩家，不做无目击兜底。 */
        LOS_ONLY
    }

    /** 决策开关（2026-12-29 玩家决策锁定为 LOS_ONLY）：柴油机每 8 秒持续发射，严格仅认视线目击且不兜底；仅对深暗区未解锁该卡的玩家采样，已解锁/非深暗零射线开销。 */
    public static final DieselSensorVisibilityMode DIESEL_SENSOR_VISIBILITY_MODE =
            DieselSensorVisibilityMode.LOS_ONLY;

    /** 粒子目击视角圆锥半角余弦（约 70° 半角 / 140° 全视场，兼顾第一人称与广角）。 */
    public static final double PARTICLE_FOV_MIN_COS = 0.342D;

    /** 柴油机无目击者兜底扫描非 Sable 玩家的最大世界距离（格）。 */
    public static final double DIESEL_SENSOR_FALLBACK_RADIUS = 128.0D;

    /** 决策开关（默认 true）：奖励车厢幽匿感知器无明确触发玩家时，兜底给 24 格内最近深暗区玩家。 */
    public static final boolean REWARD_WAGON_TRAP_ALLOW_NEARBY_FALLBACK = true;

    /** 奖励车厢陷阱兜底半径（格）。 */
    public static final double REWARD_WAGON_TRAP_FALLBACK_RADIUS = 24.0D;

    /** 动力「生物燃料」：容器内流体是否为生物柴油（CDG 原流体或流动体）。 */
    public static boolean isBiodieselFluidId(@Nullable String fluidId) {
        return BIODIESEL_FLUID_ID.equals(fluidId) || FLOWING_BIODIESEL_FLUID_ID.equals(fluidId);
    }

    /** 动力「动能回收」：交流发电机是否满足动能回收解锁条件（见 {@link #KINETIC_RECOVERY_REQUIRE_ACTIVE_BRAKING}）。 */
    public static boolean qualifiesForKineticRecovery(boolean bogeyMounted, boolean regenActive) {
        if (!bogeyMounted) {
            return false;
        }
        return !KINETIC_RECOVERY_REQUIRE_ACTIVE_BRAKING || regenActive;
    }

    /** 动力「玩家」（Guide (8)）：必须拍击含物理转向架且强制加载的 Sable 子世界并推至拍击上限速度。 */
    public static boolean punchQualifiesForPlayerCard(boolean forceLoaded, boolean hasPhysicsBogey, double speed) {
        return forceLoaded && hasPhysicsBogey && punchReachesSpeedCap(speed);
    }

    /** 深暗「保持安静」：目标点是否位于玩家眼位视野圆锥与最大视距之内（纯几何，不碰世界）。 */
    public static boolean isWithinFieldOfView(
            @Nullable Vec3 eyePos,
            @Nullable Vec3 lookDir,
            @Nullable Vec3 targetPos,
            double maxDistSq,
            double minCosHalfAngle) {
        if (eyePos == null || lookDir == null || targetPos == null || maxDistSq <= 0.0D) {
            return false;
        }
        Vec3 toTarget = targetPos.subtract(eyePos);
        double distSq = toTarget.lengthSqr();
        if (!Double.isFinite(distSq) || distSq > maxDistSq) {
            return false;
        }
        if (distSq < 1.0E-6D) {
            return true;
        }
        double lookLenSq = lookDir.lengthSqr();
        if (!Double.isFinite(lookLenSq) || lookLenSq < 1.0E-9D) {
            return false;
        }
        double cos = toTarget.dot(lookDir) / Math.sqrt(distSq * lookLenSq);
        return Double.isFinite(cos) && cos >= minCosHalfAngle;
    }

    private static String namespace(@Nullable String id) {
        if (id == null) {
            return "";
        }
        int colon = id.indexOf(':');
        return colon < 0 ? "" : id.substring(0, colon);
    }

    private static String path(@Nullable String id) {
        if (id == null) {
            return "";
        }
        int colon = id.indexOf(':');
        return colon < 0 ? id : id.substring(colon + 1);
    }
}