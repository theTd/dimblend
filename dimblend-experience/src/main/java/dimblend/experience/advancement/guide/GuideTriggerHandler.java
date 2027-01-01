package dimblend.experience.advancement.guide;

import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.base.KineticBlock;
import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.compat.create.observer.ObserverBlazeSwap;
import dimblend.experience.compat.dndecor.FrontlightSpotlight;
import dimblend.experience.compat.tacz.UnderwaterGunHands;
import dimblend.experience.reward.RewardWagonSites;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.ItemFishedEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Server-side trigger handlers for all 5 Excel guide tabs.
 *
 * <p>All region/action checks are gated by {@code GuideAdvancements.isPending} and never
 * force-load chunks; proximity checks only scan already-loaded blocks. Vanilla triggers
 * (inventory_changed / consume_item) still work on their own; this class covers complex,
 * region-gated and multi-criterion cards and performs threat row-header rollup.</p>
 */
public final class GuideTriggerHandler {
    private static final int TICK_INTERVAL = 20;
    private static final int SCAN_INTERVAL = 100;
    /** Simurail 的 {@code SimurailItemTags.CEE_WIRE_SPOOLS}：{@code electroenergetics:wire_spools}。 */
    private static final TagKey<Item> WIRE_SPOOL_TAG =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("electroenergetics", "wire_spools"));
    /** 生物柴油流体标签（{@code c:biodiesel}），用于动力「生物燃料」容器判定。 */
    private static final TagKey<net.minecraft.world.level.material.Fluid> BIODIESEL_FLUID_TAG =
            TagKey.create(Registries.FLUID, ResourceLocation.fromNamespaceAndPath("c", "biodiesel"));
    /** 车辆装甲放置候选：onPlace 只登记，玩家下一 tick 的 {@code PlayerTickEvent.Post} 才按世界状态结算。 */
    private static final PendingCopycatPlacements PENDING_COPYCAT_PLACEMENTS = new PendingCopycatPlacements();
    /** 列车「实体不友好」的展示框放置候选：RightClickBlock 登记，同 tick 的 EntityJoinLevelEvent 确认。 */
    private static final PendingItemFramePlacements PENDING_ITEM_FRAMES = new PendingItemFramePlacements();

    private GuideTriggerHandler() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onItemUseFinish);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onDamage);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onDeath);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onLivingDeath);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onItemFished);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onRightClickItem);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onEntityInteract);
        // 放置事件用 LOWEST 优先级 + 不接收已取消事件。即便到 LOWEST，后续其它 LOWEST 监听器仍可能取消
        // EntityPlaceEvent，NeoForge 随后会回滚本次放置的方块快照；因此 onPlace 里不直接推进「车辆装甲」
        // 计数，只登记候选落点，等玩家下一 tick（回滚已结束）再按世界真实方块状态结算。
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, BlockEvent.EntityPlaceEvent.class,
                GuideTriggerHandler::onPlace);
        // 列车「实体不友好」：物品展示框走 HangingEntityItem#useOn → level.addFreshEntity，不触发 EntityPlaceEvent。
        // 右键回调只登记候选（LOWEST + 不收已取消事件），同 tick 的 EntityJoinLevelEvent 确认展示框真的落地。
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, PlayerInteractEvent.RightClickBlock.class,
                GuideTriggerHandler::onRightClickBlockItemFrame);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onEntityJoinLevel);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onBreak);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onDimensionChange);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onAdvancementEarned);
    }

    private static ResourceLocation card(String tab, String slug) {
        return GuideAdvancements.id("guide/" + tab + "/" + slug);
    }

    private static void grant(ServerPlayer player, String tab, String slug) {
        GuideAdvancements.grant(player, card(tab, slug));
    }

    private static void grantLane(ServerPlayer player, String lane, String tab, String slug) {
        if (lane == null) {
            return;
        }
        ResourceLocation id = card(tab, slug);
        if (!GuideAdvancements.isPending(player, id)) {
            return;
        }
        GuideAdvancementData.Card c = GuideAdvancementData.CARDS.get(id);
        if (c != null && c.lane() != null && !c.lane().equals(lane)) {
            return;
        }
        GuideAdvancements.grant(player, id);
    }

    /** 供外部服务端触发器（柴油机潜声激活 / 奖励车厢陷阱）判定玩家是否位于深暗区域。 */
    public static boolean isInDeeperLane(ServerLevel level, BlockPos pos) {
        return "deeperdarker".equals(Regions.laneAt(level, pos));
    }

    /** 深暗「保持安静」（Guide (8)）：玩家处于深暗区域且尚未解锁该卡时才需要追踪飞行粒子视线（避免无效射线开销）。 */
    public static boolean needsDeeperSensorGuide(ServerPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()) {
            return false;
        }
        ServerLevel level = player.serverLevel();
        BlockPos worldPos = BlockPos.containing(SableCompat.projectToWorld(level, player.position()));
        return isInDeeperLane(level, worldPos)
                && GuideAdvancements.isPending(player, card("threats", "deeper_sensor"));
    }

    /** 深暗「保持安静」（Guide (8)）：由柴油机激活潜声传感器链路调用，按深暗区域门控授予。 */
    public static boolean grantDeeperSensor(ServerPlayer player) {
        if (!needsDeeperSensorGuide(player)) {
            return false;
        }
        return GuideAdvancements.grant(player, card("threats", "deeper_sensor"));
    }

    /** 深暗「奖励车厢？」（Guide (8)）：由奖励车厢幽匿感测体激活链路调用，按深暗区域门控授予。 */
    public static boolean grantDeeperRewardWagonTrap(ServerPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()) {
            return false;
        }
        ServerLevel level = player.serverLevel();
        BlockPos worldPos = BlockPos.containing(SableCompat.projectToWorld(level, player.position()));
        if (!isInDeeperLane(level, worldPos)) {
            return false;
        }
        ResourceLocation id = card("threats", "deeper_reward_wagon_trap");
        return GuideAdvancements.isPending(player, id) && GuideAdvancements.grant(player, id);
    }

    private static boolean anyPending(ServerPlayer player) {
        for (ResourceLocation id : GuideAdvancementData.CARDS.keySet()) {
            if (GuideAdvancements.isPending(player, id)) {
                return true;
            }
        }
        return false;
    }

    // ---- tick checks -----------------------------------------------------------------

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        // 车辆装甲：上一 tick 登记的候选放置此刻已过 CommonHooks.onPlaceItemIntoWorld（含被取消时的
        // 快照回滚），按世界真实方块状态结算，被回滚的放置不推进计数。
        settlePendingCopycatPlacements(player);
        if (player.isSpectator()) {
            return;
        }
        if (player.tickCount % TICK_INTERVAL != 0) {
            return;
        }
        if (!anyPending(player)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        checkInventory(player);
        String lane = laneAt(player, level);
        checkLocation(player, level, lane);
        checkLook(player, level, lane);
        checkNearby(player, level, lane);
    }

    private static String laneAt(ServerPlayer player, ServerLevel level) {
        return Regions.laneAt(level, player.blockPosition());
    }

    private static void checkLocation(ServerPlayer player, ServerLevel level, String lane) {
        BlockPos pos = player.blockPosition();
        if (lane != null) {
            switch (lane) {
                case "surface" -> grantLane(player, lane, "regions", "surface_root");
                case "underground" -> grantLane(player, lane, "regions", "underground_root");
                case "nether" -> grantLane(player, lane, "regions", "nether_root");
                case "aether" -> grantLane(player, lane, "regions", "aether_root");
                case "twilight" -> grantLane(player, lane, "regions", "twilight_root");
                case "starlight" -> grantLane(player, lane, "regions", "starlight_root");
                case "deeperdarker" -> grantLane(player, lane, "regions", "deeper_root");
                case "end" -> grantLane(player, lane, "regions", "end_root");
                case "voidscape" -> grantLane(player, lane, "regions", "void_root");
                default -> {
                }
            }
            if (GuideTriggerRules.travelLimitReached(pos.getZ())) {
                grant(player, "survival", "travel_limit");
            }
            if (GuideTriggerRules.alwaysLoadedReached(pos.getZ())) {
                grant(player, "train", "always_loaded");
            }
            if ("nether".equals(lane) && pos.getY() >= 124) {
                grantLane(player, lane, "regions", "nether_condensation");
            }
            BlockPos below = pos.below();
            if (isLoaded(level, below) && blockId(level.getBlockState(below)).equals("dimblend:panshi")) {
                grantLane(player, lane, "threats", "surface_underground_part");
            }
            if ("voidscape".equals(lane) && pos.getY() < level.getMinBuildHeight() - 32) {
                grantLane(player, lane, "threats", "void_void");
            }
            if ("end".equals(lane) && pos.getY() < level.getMinBuildHeight() - 32) {
                grantLane(player, lane, "threats", "end_void");
            }
            if ("twilight".equals(lane) && SableCompat.onSubLevel(level, pos)) {
                ResourceLocation biome = level.getBiome(pos).unwrapKey()
                        .map(k -> k.location()).orElse(null);
                String path = biome == null ? "" : biome.getPath();
                if (path.contains("dark") || path.contains("twilight")) {
                    grantLane(player, lane, "threats", "twilight_curse");
                }
            }
        }
        if (level.dimension().location().toString().equals("minecraft:the_end")) {
            grantLane(player, "end", "threats", "end_dragon");
        }
    }

    private static void checkLook(ServerPlayer player, ServerLevel level, String lane) {
        Vec3 start = player.getEyePosition();
        Vec3 end = start.add(player.getViewVector(1.0F).scale(player.blockInteractionRange()));
        BlockHitResult hit = level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.SOURCE_ONLY, player));
        if (hit.getType() != HitResult.Type.BLOCK) {
            return;
        }
        BlockPos pos = hit.getBlockPos();
        if (!isLoaded(level, pos)) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        String id = blockId(state);
        if (id.equals("fluid:gutter_outlet") || id.equals("fluid:smart_gutter_outlet")) {
            if (level.isRainingAt(pos)) {
                grant(player, "survival", "water_source_rain");
            }
        }
        if (id.equals("create:fluid_tank")) {
            if (tankHasGoodWater(level, pos, player)) {
                grant(player, "survival", "water_storage");
            }
        }
        if (GuideAdvancements.isPending(player, card("power", "biofuel"))
                && blockHasBiodiesel(level, pos, hit.getDirection())) {
            grant(player, "power", "biofuel");
        }
        if (GuideAdvancements.isPending(player, card("power", "kinetic_recovery"))
                && id.equals(GuideTriggerRules.ALTERNATOR_ID)
                && AlternatorCompat.qualifiesForKineticRecovery(level, pos, state)) {
            grant(player, "power", "kinetic_recovery");
        }
        if (id.equals("kaleidoscope_end:suspicious_end_stone")) {
            grantLane(player, lane, "regions", "end_suspicious_stone");
        }
        if ("voidscape".equals(lane) && id.equals("createfirefightingadd:water_intake")) {
            grantLane(player, lane, "regions", "void_water_intake");
        }
        FluidState fluid = state.getFluidState();
        if (fluid.is(Fluids.WATER) && fluid.isSource()) {
            int purity = YatCompat.blockPurity(level, pos);
            if (purity == 0) {
                grant(player, "survival", "water_source_dirty");
            } else if (purity == 1) {
                grant(player, "survival", "water_source_raw");
            } else if (purity == 2) {
                grant(player, "survival", "water_source_spring");
                grantLane(player, lane, "regions", "underground_spring");
            }
            if ("aether".equals(lane)) {
                grantLane(player, lane, "threats", "aether_no_water");
            }
        }
        if (lane != null) {
            // 区域矿卡 id 全部带栈前缀（surface_coal / nether_gold / deeper_coal …），
            // 由 GuideTriggerRules 统一把「lane + 矿块 id」拼成实际注册的卡片 slug。
            String oreCard = GuideTriggerRules.regionsOreCardSlug(lane, id);
            if (oreCard != null) {
                grantLane(player, lane, "regions", oreCard);
            }
        }
    }

    private static void checkNearby(ServerPlayer player, ServerLevel level, String lane) {
        double x = player.getX(), y = player.getY(), z = player.getZ();
        AABB near4 = player.getBoundingBox().inflate(4.0);
        AABB near8 = player.getBoundingBox().inflate(8.0);
        AABB near16 = player.getBoundingBox().inflate(16.0);
        if (GuideAdvancements.isPending(player, card("train", "safe_zone"))
                && hasHostile(level, near4)) {
            grant(player, "train", "safe_zone");
        }
        if (lane != null && GuideAdvancements.isPending(player, card("regions", "surface_animal"))
                && "surface".equals(lane) && hasNeutralMob(level, near4)) {
            grantLane(player, lane, "regions", "surface_animal");
        }
        if (lane != null && "underground".equals(lane) && countHostiles(level, near8) > 3) {
            grantLane(player, lane, "threats", "underground_mobs");
        }
        if (lane != null && "deeperdarker".equals(lane)
                && GuideAdvancements.isPending(player, card("threats", "deeper_warden"))) {
            Vec3 worldPos = SableCompat.projectToWorld(level, player.position());
            Vec3 shift = worldPos.subtract(player.position());
            AABB wardenBox = player.getBoundingBox().move(shift).inflate(GuideTriggerRules.WARDEN_NEARBY_RADIUS);
            if (hasWarden(level, wardenBox)) {
                grantLane(player, lane, "threats", "deeper_warden");
            }
        }
        if (lane != null && ("underground".equals(lane) || "nether".equals(lane))
                && countLavaSources(level, player.blockPosition(), 8) > 8) {
            if ("underground".equals(lane)) {
                grantLane(player, lane, "threats", "underground_lava_lake");
            } else {
                grantLane(player, lane, "threats", "nether_lava_sea");
            }
        }
        if (player.tickCount % SCAN_INTERVAL == 0) {
            checkChassisProximity(player, level);
        }
    }

    private static void checkChassisProximity(ServerPlayer player, ServerLevel level) {
        boolean needPower = GuideAdvancements.isPending(player, card("train", "power_chassis"));
        boolean needCarriage = GuideAdvancements.isPending(player, card("train", "carriage_chassis"));
        boolean needReward = GuideAdvancements.isPending(player, card("train", "reward_wagon"));
        if (!needPower && !needCarriage && !needReward) {
            return;
        }
        if (needReward) {
            for (RewardWagonSites.Site site : RewardWagonSites.get(level).snapshot()) {
                if (site.built && !site.dissolved && Math.abs(site.centerX - player.blockPosition().getX()) <= 16) {
                    grant(player, "train", "reward_wagon");
                    needReward = false;
                    break;
                }
            }
        }
        if (!needPower && !needCarriage) {
            return;
        }
        BlockPos origin = player.blockPosition();
        for (int dx = -16; dx <= 16; dx++) {
            for (int dy = -4; dy <= 4; dy++) {
                for (int dz = -16; dz <= 16; dz++) {
                    BlockPos p = origin.offset(dx, dy, dz);
                    if (!isLoaded(level, p)) {
                        continue;
                    }
                    String id = blockId(level.getBlockState(p));
                    if (needPower && id.contains("creative_shaft")) {
                        grant(player, "train", "power_chassis");
                        needPower = false;
                    } else if (needCarriage && id.contains("creative_clean_copycat_slab")) {
                        grant(player, "train", "carriage_chassis");
                        needCarriage = false;
                    }
                    if (!needPower && !needCarriage) {
                        return;
                    }
                }
            }
        }
    }

    private static boolean hasHostile(ServerLevel level, AABB box) {
        for (Entity e : level.getEntities((Entity) null, box, GuideTriggerHandler::isHostile)) {
            if (e != null) {
                return true;
            }
        }
        return false;
    }

    private static boolean isHostile(Entity e) {
        return e != null && e.getType().getCategory() == MobCategory.MONSTER;
    }

    private static int countHostiles(ServerLevel level, AABB box) {
        return level.getEntities((Entity) null, box, GuideTriggerHandler::isHostile).size();
    }

    private static boolean hasNeutralMob(ServerLevel level, AABB box) {
        for (Entity e : level.getEntities((Entity) null, box, e -> e instanceof Mob && !(e instanceof net.minecraft.world.entity.monster.Enemy))) {
            if (e instanceof Animal || e instanceof Mob) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasWarden(ServerLevel level, AABB box) {
        for (Entity e : level.getEntities((Entity) null, box, e -> {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
            return id != null && id.getPath().equals("warden");
        })) {
            if (e != null) {
                return true;
            }
        }
        return false;
    }

    private static int countLavaSources(ServerLevel level, BlockPos center, int radius) {
        int count = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -3; dy <= 3; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dy * dy + dz * dz > radius * radius) {
                        continue;
                    }
                    BlockPos p = center.offset(dx, dy, dz);
                    if (!isLoaded(level, p)) {
                        continue;
                    }
                    FluidState fluid = level.getFluidState(p);
                    if (fluid.is(Fluids.LAVA) && fluid.isSource()) {
                        if (++count > 8) {
                            return count;
                        }
                    }
                }
            }
        }
        return count;
    }

    private static boolean findBlock(ServerLevel level, BlockPos center, int radius, String fragment) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos p = center.offset(dx, dy, dz);
                    if (!isLoaded(level, p)) {
                        continue;
                    }
                    if (blockId(level.getBlockState(p)).contains(fragment)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean blockHasBiodiesel(ServerLevel level, BlockPos pos, Direction hitFace) {
        try {
            if (fluidHandlerHasBiodiesel(level.getCapability(Capabilities.FluidHandler.BLOCK, pos, hitFace))) {
                return true;
            }
            if (fluidHandlerHasBiodiesel(level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null))) {
                return true;
            }
            for (Direction dir : Direction.values()) {
                if (dir == hitFace) {
                    continue;
                }
                if (fluidHandlerHasBiodiesel(level.getCapability(Capabilities.FluidHandler.BLOCK, pos, dir))) {
                    return true;
                }
            }
        } catch (RuntimeException ignored) {
            return false;
        }
        return false;
    }

    private static boolean fluidHandlerHasBiodiesel(IFluidHandler handler) {
        if (handler == null) {
            return false;
        }
        for (int i = 0; i < handler.getTanks(); i++) {
            FluidStack stack = handler.getFluidInTank(i);
            if (stack.isEmpty()) {
                continue;
            }
            if (stack.is(BIODIESEL_FLUID_TAG)) {
                return true;
            }
            ResourceLocation key = BuiltInRegistries.FLUID.getKey(stack.getFluid());
            if (key != null && GuideTriggerRules.isBiodieselFluidId(key.toString())) {
                return true;
            }
        }
        return false;
    }

    private static boolean tankHasGoodWater(ServerLevel level, BlockPos pos, Player player) {
        try {
            IFluidHandler handler = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.UP);
            if (handler == null) {
                handler = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.DOWN);
            }
            if (handler == null) {
                return false;
            }
            for (int i = 0; i < handler.getTanks(); i++) {
                FluidStack stack = handler.getFluidInTank(i);
                if (stack.isEmpty() || !stack.getFluid().isSame(Fluids.WATER)) {
                    continue;
                }
                int purity = YatCompat.fluidPurity(stack);
                if (purity >= 2) {
                    return true;
                }
            }
        } catch (RuntimeException ignored) {
            return false;
        }
        return false;
    }

    // ---- event handlers --------------------------------------------------------------

    private static void onItemUseFinish(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        ItemStack stack = event.getItem();
        if (stack.isEmpty()) {
            return;
        }
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food != null) {
            grant(player, "survival", "food");
            if (food.canAlwaysEat()) {
                grant(player, "survival", "fine_food");
            }
        }
        int purity = YatCompat.bottlePurity(stack);
        if (purity >= 0) {
            if (purity == 0) {
                grant(player, "survival", "dirty_water");
                grantLane(player, laneAt(player, player.serverLevel()), "threats", "aether_no_drinking");
            } else if (purity == 1) {
                grant(player, "survival", "raw_water");
            }
        }
    }

    private static void onDamage(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        String damageId = damageId(event);
        ServerLevel level = player.serverLevel();
        String lane = laneAt(player, level);
        if (damageId.equals("cold_sweat:cold") || damageId.equals("cold_sweat:hot")) {
            String criterion = damageId.endsWith("cold") ? "frostbite" : "heatstroke";
            if (lane != null) {
                switch (lane) {
                    case "surface" -> GuideAdvancements.awardCriterion(player,
                            card("threats", "surface_temperature"), criterion);
                    case "aether" -> GuideAdvancements.awardCriterion(player,
                            card("threats", "aether_temperature"), criterion);
                    case "twilight" -> GuideAdvancements.awardCriterion(player,
                            card("threats", "twilight_temperature"), criterion);
                    case "starlight" -> GuideAdvancements.awardCriterion(player,
                            card("threats", "starlight_temperature"), criterion);
                    default -> {
                    }
                }
            }
        }
        if (damageId.contains("fell_out_of_world")) {
            if ("end".equals(lane)) {
                grantLane(player, lane, "threats", "end_void");
            } else if ("voidscape".equals(lane)) {
                grantLane(player, lane, "threats", "void_void");
            }
        }
        if (damageId.contains("void") && damageId.contains("erosion")) {
            grant(player, "threats", "void_erosion");
        }
    }

    private static String damageId(LivingDamageEvent.Post event) {
        return event.getSource().typeHolder().unwrapKey()
                .map(k -> k.location().toString())
                .orElseGet(() -> event.getSource().getMsgId());
    }

    private static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        grant(player, "train", "return_train");
        String damageId = event.getSource().typeHolder().unwrapKey()
                .map(k -> k.location().toString())
                .orElseGet(() -> event.getSource().getMsgId());
        if (damageId.contains("void") && damageId.contains("erosion")) {
            grant(player, "threats", "void_erosion");
        }
    }

    /**
     * 生存「狩猎」：击杀者是服务端玩家、被杀的是生物，且满足 {@link GuideTriggerRules#huntingPrey}
     * （非敌对、非 MONSTER 类别、战利品表会掉出带 FOOD 组件的物品）。
     */
    private static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)) {
            return;
        }
        if (!(event.getSource().getEntity() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        boolean isEnemy = mob instanceof Enemy;
        boolean monster = mob.getType().getCategory() == MobCategory.MONSTER;
        if (isEnemy || monster) {
            return;
        }
        if (!GuideAdvancements.isPending(player, card("survival", "hunting"))) {
            return;
        }
        if (GuideTriggerRules.huntingPrey(isEnemy, monster, dropsEdible(mob, level, player))) {
            grant(player, "survival", "hunting");
        }
    }

    /**
     * 用生物自己的战利品表在服务端掷一次（固定种子 1L，只看有没有可食用物）：掉出任意带
     * {@code DataComponents.FOOD} 的 {@code ItemStack} 即视为「会掉落可食用物」。
     */
    private static boolean dropsEdible(Mob mob, ServerLevel level, ServerPlayer killer) {
        ResourceKey<LootTable> key = mob.getLootTable();
        if (key == null) {
            return false;
        }
        try {
            LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
            if (table == LootTable.EMPTY) {
                return false;
            }
            boolean[] edible = {false};
            LootParams params = new LootParams.Builder(level)
                    .withParameter(LootContextParams.THIS_ENTITY, mob)
                    .withParameter(LootContextParams.ORIGIN, mob.position())
                    .withParameter(LootContextParams.DAMAGE_SOURCE, mob.damageSources().playerAttack(killer))
                    .withOptionalParameter(LootContextParams.ATTACKING_ENTITY, killer)
                    .withOptionalParameter(LootContextParams.DIRECT_ATTACKING_ENTITY, killer)
                    .withOptionalParameter(LootContextParams.LAST_DAMAGE_PLAYER, killer)
                    .create(LootContextParamSets.ENTITY);
            table.getRandomItems(params, 1L, stack -> {
                if (stack.has(DataComponents.FOOD)) {
                    edible[0] = true;
                }
            });
            return edible[0];
        } catch (RuntimeException missing) {
            return false;
        }
    }

    /** 生存「钓鱼」：用鱼竿钓起的战利品里含鱼类（{@code ItemTags.FISHES}）。 */
    private static void onItemFished(ItemFishedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        for (ItemStack drop : event.getDrops()) {
            if (drop.is(ItemTags.FISHES)) {
                grant(player, "survival", "fishing");
                return;
            }
        }
    }

    /**
     * 动力「玩家」：左键拍击（{@code START}）强制加载的 Sable 子世界，把它推到拍击能达到的最高速度
     * （{@code SableAttackPushCapRules.MAX_PUSH_SPEED} = 1 m/s）。Sable 在左键 START 的客户端处理器
     * 开头先发拍击包，服务端 {@code handleBlockBreakAction} 第一步就触发本事件，此时拍击冲量（与
     * 核心模组的限速修正）已经写进子世界线速度。
     */
    private static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()
                || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!GuideAdvancements.isPending(player, card("power", "player"))) {
            return;
        }
        if (SableCompat.punchAtMaxSpeed(level, event.getPos())) {
            grant(player, "power", "player");
        }
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()
                || event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        BlockPos pos = event.getPos();
        if (!isLoaded(level, pos)) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        String id = blockId(state);
        ItemStack held = event.getItemStack();
        String heldId = itemId(held);
        String lane = laneAt(player, level);
        if (heldId.equals("createdieselgenerators:oil_scanner") && "aether".equals(lane)) {
            grantLane(player, lane, "threats", "aether_no_oil");
        }
        if (heldId.equals("minecraft:flint_and_steel")) {
            grant(player, "survival", "flint_and_steel");
        }
        if (heldId.equals("createdieselgenerators:lighter")) {
            grant(player, "survival", "lighter");
        }
        if (id.equals("create:item_drain") && held.is(Items.WATER_BUCKET)
                && SableCompat.onSubLevel(level, pos)) {
            grant(player, "survival", "train_farming");
        }
        if (id.equals(GuideTriggerRules.PHYSICS_BOGEY_ID)
                && bogeyOpensPage(level, pos, state, player, held, heldId, event.getFace())) {
            grant(player, "train", "throttle_adjust");
        }
        if (id.equals("dimblend_blocks:creative_shaft") && heldId.equals("create:wrench")) {
            grant(player, "train", "creative_shaft");
        }
        if (GuideTriggerRules.isCamoSlab(id) && GuideTriggerRules.WRENCH_ID.equals(heldId)) {
            grant(player, "train", "camo_slab");
        }
        // dndecor 前照灯的点亮由 FrontlightSpotlight（更早注册的 @EventBusSubscriber）在同一次
        // RightClickBlock 里完成并会把 ENABLED 翻成 true，这里只按「对前照灯使用紫水晶」的入口条件判定。
        if (GuideTriggerRules.isFrontlightId(id) && GuideTriggerRules.AMETHYST_SHARD_ID.equals(heldId)
                && state.hasProperty(FrontlightSpotlight.ENABLED) && player.getAbilities().mayBuild) {
            grant(player, "train", "train_searchlight");
        }
        if (held.is(Items.SPYGLASS) && blazeSwapCanEnter(level, pos, player, held)) {
            grant(player, "train", "blaze_copilot");
        }
        if (id.equals("simurail:automatic_coupler") && heldId.equals("create:wrench")) {
            grant(player, "train", "auto_coupler");
        }
        if (id.equals("dimblend_blocks:train_ender_chest") && held.getItem() instanceof DyeItem) {
            grant(player, "train", "train_ender_chest");
        }
        if (state.is(BlockTags.BEDS) && SableCompat.onSubLevel(level, pos)) {
            grant(player, "train", "train_bed");
        }
        if (id.equals("dimblend_blocks:train_pressured_tube") && SableCompat.onSubLevel(level, pos)) {
            grant(player, "train", "train_pressured_tube");
        }
        // 列车「列车电力跨接」不再按「右击载具上的大型接线器」授予：改由
        // TrainElectricLinkWireSpoolMixin 在两个不同载具子层级的大型接线器成功连线后授予。
        // 深暗「保持安静」改由柴油机激活潜声传感器（DieselSculkActivation）授予，不再由右键感测体授予。
        BlockPos above = pos.above();
        if (!id.equals("minecraft:cake") && held.getItem() instanceof net.minecraft.world.item.BlockItem
                && blockId(state).contains("cake")) {
            grant(player, "survival", "plated_food");
        }
    }

    /**
     * 列车「转向架调整页」空手右键审计：复刻 {@code PhysicsBogeyBlock.useItemOn} 与
     * {@code ServerPlayerGameMode.useItemOn} 的放行条件，只有页面确实会打开的那次右键才授予。
     *
     * <p>手持扳手 / 转向连接器 / 线卷时转向架把交互让给物品（扳手走 {@code onWrenched}，线卷去接电）；
     * 手持能朝点击面接轴的 Create 动力方块物品时让给物品（放轴）；原版 {@code flag1}（潜行且手里有
     * 物品、两只手都不 sneak-bypass）会把整段方块使用跳过。三种情况都不会 {@code openMenu}。</p>
     */
    private static boolean bogeyOpensPage(ServerLevel level, BlockPos pos, BlockState state, ServerPlayer player,
                                          ItemStack held, String heldId, Direction face) {
        boolean wireSpool = held.is(WIRE_SPOOL_TAG);
        if (GuideTriggerRules.bogeyToolSkipsPage(heldId, wireSpool)) {
            return false;
        }
        boolean kineticItem = held.getItem() instanceof BlockItem blockItem
                && blockItem.getBlock() instanceof KineticBlock;
        boolean shafts = face != null && state.getBlock() instanceof IRotate rotate
                && rotate.hasShaftTowards(level, pos, state, face);
        if (GuideTriggerRules.bogeyShaftItemSkipsPage(kineticItem, shafts)) {
            return false;
        }
        boolean mainBypass = player.getMainHandItem().doesSneakBypassUse(level, pos, player);
        boolean offBypass = player.getOffhandItem().doesSneakBypassUse(level, pos, player);
        boolean anyHandFilled = !player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty();
        return GuideTriggerRules.bogeyUseBlockAllowed(player.isSecondaryUseActive(), anyHandFilled,
                mainBypass, offBypass);
    }

    /**
     * 列车「烈焰人副驾驶」：与 {@code ObserverBlazeInteraction} 共用 {@code ObserverBlazeSwap.canEnter}
     * 入口条件（主手望远镜、可建造、非旁观、坐标是 Create 烈焰人炉且位于 Sable 载具上）。本监听器在
     * 模组构造期先于 {@code ObserverBlazeInteraction} 注册，执行时炉子还没被换成观察者烈焰人；
     * Create / Sable 任一缺席时 ObserverBlazeSwap 不可解析，这里先查 ModList 再兜底。
     */
    private static boolean blazeSwapCanEnter(ServerLevel level, BlockPos pos, ServerPlayer player, ItemStack held) {
        if (!ModList.get().isLoaded("create") || !ModList.get().isLoaded("sable")) {
            return false;
        }
        try {
            return ObserverBlazeSwap.canEnter(level, pos, player, held);
        } catch (Throwable missing) {
            return false;
        }
    }

    private static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()
                || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        String heldId = itemId(event.getItemStack());
        String lane = laneAt(player, level);
        if (heldId.equals("createdieselgenerators:oil_scanner") && "aether".equals(lane)) {
            grantLane(player, lane, "threats", "aether_no_oil");
        }
        if (heldId.equals("minecraft:flint_and_steel")) {
            grant(player, "survival", "flint_and_steel");
        }
        if (heldId.equals("createdieselgenerators:lighter")) {
            grant(player, "survival", "lighter");
        }
    }

    private static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()
                || event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getTarget() instanceof Villager villager)
                || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (villager.getVillagerData().getProfession() != VillagerProfession.NONE) {
            grantLane(player, laneAt(player, level), "regions", "surface_villager");
        }
    }

    private static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled()) {
            return; // 被取消的放置会被 NeoForge 回滚，不算落地（LOWEST 监听 + receiveCancelled=false 的双保险）
        }
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()
                || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        String id = blockId(event.getPlacedBlock());
        if (isCrop(id)) {
            grant(player, "survival", "farming");
        }
        if (id.equals("dimblend_blocks:train_ender_chest")) {
            grant(player, "train", "train_ender_chest");
        }
        if (id.equals(GuideTriggerRules.DISPLAY_LINK_ID)) {
            handleDisplayLinkPlaced(player, level, event.getPos(), event.getPlacedBlock());
        }
        if (id.contains("crop")) {
            grant(player, "survival", "farming");
        }
        countVehicleArmorPlacement(player, level, event);
    }

    /**
     * 列车「车辆装甲」的放置候选登记：每个放置事件只登记一次；{@code EntityMultiPlaceEvent}（床/双联方块等
     * 一次点击生成多个快照）按 {@code getReplacedBlockSnapshots()} 里实际落地的每个车辆装甲伪装方块登记
     * （按落点去重，不能只看代表第一个快照的 {@code getPlacedBlock()}），被取消的事件不登记。
     *
     * <p>这里只入队、<b>不推进计数器</b>：即使在 {@code EventPriority.LOWEST}，后续其它 {@code LOWEST}
     * 监听器仍可取消本次放置，NeoForge 会把方块快照回滚；计数由玩家下一 tick 的
     * {@link #settlePendingCopycatPlacements(ServerPlayer)} 按世界真实状态结算。</p>
     */
    private static void countVehicleArmorPlacement(ServerPlayer player, ServerLevel level,
                                                   BlockEvent.EntityPlaceEvent event) {
        ResourceLocation armor = card("train", "vehicle_armor");
        if (!GuideAdvancements.isPending(player, armor)) {
            return;
        }
        List<GuideTriggerRules.PlacementSnapshot> snapshots;
        Map<BlockPos, BlockState> expectedStatesByPos = new HashMap<>();
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            List<BlockSnapshot> replaced = multi.getReplacedBlockSnapshots();
            snapshots = new ArrayList<>(replaced.size());
            for (BlockSnapshot snapshot : replaced) {
                BlockState current = snapshot.getCurrentState();
                snapshots.add(new GuideTriggerRules.PlacementSnapshot(
                        snapshot.getPos(), blockId(current)));
                expectedStatesByPos.put(snapshot.getPos(), current);
            }
        } else {
            BlockState placed = event.getPlacedBlock();
            snapshots = List.of(new GuideTriggerRules.PlacementSnapshot(
                    event.getPos(), blockId(placed)));
            expectedStatesByPos.put(event.getPos(), placed);
        }
        int increment = GuideTriggerRules.copycatPlacementIncrement(event.isCanceled(), snapshots);
        if (increment <= 0) {
            return;
        }
        for (GuideTriggerRules.PlacementSnapshot snapshot : snapshots) {
            if (!GuideTriggerRules.isVehicleArmorCopycat(snapshot.blockId())) {
                continue;
            }
            ResourceLocation expected = ResourceLocation.tryParse(snapshot.blockId());
            if (expected != null) {
                PENDING_COPYCAT_PLACEMENTS.enqueue(
                        player.getUUID(),
                        level.dimension(),
                        snapshot.pos(),
                        expected,
                        expectedStatesByPos.get(snapshot.pos()));
            }
        }
    }

    /**
     * 列车「车辆装甲」的延迟结算：玩家下一 tick（放置事件回调与 NeoForge 的回滚均已结束）取出候选落点，
     * 逐个验证玩家当前维度与登记维度一致、区块已加载（不触发区块加载）、且该位置仍是登记的伪装方块完整状态
     * （拦截同类半砖单层→双层合并取消回滚）；只把未被回滚的存活数计入 {@code COPYCAT_PLACED}（封顶 512），
     * 达到 512 才授予卡片。
     */
    private static void settlePendingCopycatPlacements(ServerPlayer player) {
        List<PendingCopycatPlacements.Pending> drained = PENDING_COPYCAT_PLACEMENTS.drain(player.getUUID());
        if (drained.isEmpty()) {
            return;
        }
        ServerLevel level = player.serverLevel();
        int survivors = PendingCopycatPlacements.countSurvivorsWithState(drained, pending -> {
            if (!level.dimension().equals(pending.dimension()) || !level.isLoaded(pending.pos())) {
                return null; // 维度不符或区块未加载：不算存活，也不触发区块加载
            }
            BlockState live = level.getBlockState(pending.pos());
            return new PendingCopycatPlacements.ObservedBlock(blockId(live), live);
        });
        if (survivors <= 0) {
            return;
        }
        int placed = PendingCopycatPlacements.settleCount(
                player.getData(GuideUnreadAttachments.COPYCAT_PLACED.get()), survivors);
        player.setData(GuideUnreadAttachments.COPYCAT_PLACED.get(), placed);
        if (GuideTriggerRules.copycatPlaceTargetReached(placed)) {
            grant(player, "train", "vehicle_armor");
        }
    }

    /** 登出：丢弃该玩家尚未结算的车辆装甲放置候选（避免 UUID 队列残留）。 */
    private static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PENDING_COPYCAT_PLACEMENTS.clear(player.getUUID());
            PENDING_ITEM_FRAMES.clear(player.getUUID());
        }
    }

    /**
     * 列车「实体不友好」放置候选登记：{@code RightClickBlock} 发生在 {@code HangingEntityItem#useOn} 之前，
     * 这里只登记「该玩家这一 tick 拿着物品展示框点了哪个方块」，由同 tick 稍后触发的
     * {@link #onEntityJoinLevel(EntityJoinLevelEvent)} 确认展示框真正落地后才授予。
     */
    private static void onRightClickBlockItemFrame(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()
                || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!GuideAdvancements.isPending(player, card("train", "entity_unfriendly"))) {
            return;
        }
        if (!GuideTriggerRules.isItemFrameItem(itemId(event.getItemStack()))) {
            return;
        }
        if (GuideTriggerRules.ITEM_FRAME_ON_SABLE_ONLY && !SableCompat.onSubLevel(level, event.getPos())) {
            return;
        }
        PENDING_ITEM_FRAMES.enqueue(player.getUUID(), level.dimension(), event.getPos(),
                SableCompat.projectToWorld(level, Vec3.atCenterOf(event.getPos())),
                level.getServer().getTickCount());
    }

    /**
     * 列车「实体不友好」确认：展示框真正加入世界（{@code HangingEntityItem#useOn} → {@code level.addFreshEntity}）
     * 时触发。{@code loadedFromDisk=true} 的读盘/结构生成加载直接忽略；即使同 tick 有玩家右键过，
     * 也要求同维度、落点在点击方块旁且候选仍在有效期内（见 {@link GuideTriggerRules#itemFramePlacementConfirmed}）。
     */
    private static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel level)
                || !(event.getEntity() instanceof ItemFrame frame)) {
            return;
        }
        UUID owner = PENDING_ITEM_FRAMES.takeMatch(level, frame,
                SableCompat.projectToWorld(level, frame.position()),
                level.getServer().getTickCount());
        if (owner == null) {
            return;
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner);
        if (player != null && !player.isSpectator()) {
            grant(player, "train", "entity_unfriendly");
        }
    }

    /**
     * 显示连接器摆放成功（CREATE 的二次点击 {@code useOn} 最终走 {@code BlockItem.place}，
     * NeoForge 统一在 {@code CommonHooks.onPlaceItemIntoWorld} 触发 {@code EntityPlaceEvent}）。
     */
    private static void handleDisplayLinkPlaced(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState placed) {
        if (placed == null || !placed.hasProperty(DirectionalBlock.FACING)) {
            return;
        }
        Direction facing = placed.getValue(DirectionalBlock.FACING);
        BlockPos attachedPos = GuideTriggerRules.attachedPos(pos, facing);
        if (!isLoaded(level, attachedPos)) {
            return;
        }
        BlockState attachedState = level.getBlockState(attachedPos);
        String attachedId = blockId(attachedState);
        if (GuideTriggerRules.isPhysicsBogey(attachedId)) {
            grant(player, "train", "traction_efficiency");
        }
        if (isStorageBlock(level, attachedPos, attachedState, facing)) {
            grant(player, "train", "storage_capacity_check");
        }
    }

    private static boolean isStorageBlock(ServerLevel level, BlockPos pos, BlockState state, Direction facing) {
        if (GuideTriggerRules.isStorageBlockId(blockId(state))
                || state.is(Tags.Blocks.CHESTS)
                || state.is(Tags.Blocks.BARRELS)) {
            return true;
        }
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity instanceof Container) {
            return true;
        }
        return level.getCapability(Capabilities.ItemHandler.BLOCK, pos, state, blockEntity, facing) != null
                || level.getCapability(Capabilities.ItemHandler.BLOCK, pos, state, blockEntity, null) != null;
    }

    private static boolean isCrop(String id) {
        return id.equals("minecraft:wheat")
                || id.equals("minecraft:carrots")
                || id.equals("minecraft:potatoes")
                || id.equals("minecraft:beetroots")
                || id.equals("minecraft:nether_wart")
                || id.equals("minecraft:sweet_berry_bush")
                || id.equals("kaleidoscope_cookery:rice_crop")
                || id.equals("kaleidoscope_cookery:tomato_crop")
                || id.equals("kaleidoscope_cookery:lettuce_crop")
                || id.equals("kaleidoscope_cookery:chili_crop");
    }

    private static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player) || player.isSpectator()
                || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        String id = blockId(event.getState());
        ResourceLocation barren = card("threats", "mineral_barren");
        if (GuideTriggerRules.isCopperOre(id) && "surface".equals(laneAt(player, level))
                && GuideAdvancements.isPending(player, barren)) {
            int mined = player.getData(GuideUnreadAttachments.COPPER_MINED.get()) + 1;
            player.setData(GuideUnreadAttachments.COPPER_MINED.get(), mined);
            if (GuideTriggerRules.copperOreTargetReached(mined)) {
                grantLane(player, "surface", "threats", "mineral_barren");
            }
        }
        ResourceLocation specialty = card("survival", "specialty_crop");
        if (!GuideAdvancements.isPending(player, specialty)) {
            return;
        }
        switch (id) {
            case "minecraft:sugar_cane" -> GuideAdvancements.awardCriterion(player, specialty, "sugar_cane");
            case "minecraft:cactus" -> GuideAdvancements.awardCriterion(player, specialty, "cactus");
            case "kaleidoscope_cookery:rice_crop" -> GuideAdvancements.awardCriterion(player, specialty, "rice");
            case "minecraft:kelp", "minecraft:kelp_plant" -> GuideAdvancements.awardCriterion(player, specialty, "kelp");
            default -> {
            }
        }
    }

    private static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && event.getTo().location().toString().equals("minecraft:the_end")) {
            grant(player, "threats", "end_dragon");
        }
    }

    private static void onAdvancementEarned(AdvancementEvent.AdvancementEarnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            GuideAdvancements.checkThreatRollup(player, event.getAdvancement().id());
        }
    }

    // ---- inventory checks ------------------------------------------------------------

    private static void checkInventory(ServerPlayer player) {
        String lane = laneAt(player, player.serverLevel());
        boolean nvg = false;
        boolean divingHelmet = false;
        boolean divingBacktank = false;
        boolean divingBoots = false;
        boolean blazeRod = false;
        boolean cape = false;
        boolean pendant = false;
        boolean coin = false;
        boolean magicMap = false;
        boolean alloyKiln = false;
        boolean golemSteel = false;
        boolean starlightCrate = false;
        boolean aethersent = false;
        boolean endPowder = false;
        boolean shulkerShell = false;
        boolean elytra = false;
        boolean voidCore = false;
        boolean lightsaber = false;
        boolean creatorSword = false;
        boolean twilightCharm = false;
        boolean crystalborn = false;
        boolean firearm = false;
        boolean portableEngine = false;
        boolean blueIce = false;
        boolean analogTransmission = false;
        boolean alternativeThruster = false;
        Set<String> carryAnimalCriteria = new HashSet<>();
        Set<String> powerItemCards = new HashSet<>();
        for (ItemStack stack : player.getInventory().items) {
            if (stack.isEmpty()) continue;
            String id = itemId(stack);
            String ns = id.contains(":") ? id.substring(0, id.indexOf(':')) : "";
            String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
            String carryCriterion = GuideTriggerRules.carryAnimalCriterion(id);
            if (carryCriterion != null) carryAnimalCriteria.add(carryCriterion);
            String powerCard = GuideTriggerRules.powerItemCardSlug(id);
            if (powerCard != null) powerItemCards.add(powerCard);
            if (path.contains("nvg")) nvg = true;
            if (id.equals("create:netherite_diving_helmet")) divingHelmet = true;
            if (id.equals("create:netherite_backtank")) divingBacktank = true;
            if (id.equals("create:netherite_diving_boots")) divingBoots = true;
            if (id.equals("minecraft:blaze_rod")) blazeRod = true;
            if (id.equals("aether:valkyrie_cape")) cape = true;
            if (ns.equals("aether") && path.endsWith("pendant")) pendant = true;
            if (ns.equals("tf_dnv") && path.contains("token")) coin = true;
            if (id.equals("twilightforest:magic_map")) magicMap = true;
            if (path.contains("alloy_kiln") || path.contains("alloy_furnace")) alloyKiln = true;
            if (path.contains("golem_steel") && !path.endsWith("_crate")) golemSteel = true;
            if (id.equals("eternal_starlight:golem_steel_crate")) starlightCrate = true;
            if (id.equals("eternal_starlight:aethersent_nugget")) aethersent = true;
            if (id.equals("aeronautics:end_stone_powder")) endPowder = true;
            if (id.equals("minecraft:shulker_shell")) shulkerShell = true;
            if (id.equals("minecraft:elytra")) elytra = true;
            if (id.equals("voidscape:machine_core")) voidCore = true;
            if (GuideTriggerRules.isLightsaberId(id)) lightsaber = true;
            if (GuideTriggerRules.isCreatorSwordId(id)) creatorSword = true;
            if (GuideTriggerRules.isTwilightCharmId(id)) twilightCharm = true;
            if (id.equals("eternal_starlight:crystalborn_catalyst")) crystalborn = true;
            if (UnderwaterGunHands.isGunItem(stack)) firearm = true;
            if (ns.equals("simulated") && path.endsWith("_portable_engine")) portableEngine = true;
            if (id.equals("minecraft:blue_ice")) blueIce = true;
            if (GuideTriggerRules.isAnalogTransmissionItem(id)) analogTransmission = true;
            if (GuideTriggerRules.isAlternativeThrusterItem(id)) alternativeThruster = true;
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (stack.isEmpty()) continue;
            String id = itemId(stack);
            String ns = id.contains(":") ? id.substring(0, id.indexOf(':')) : "";
            String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
            String carryCriterion = GuideTriggerRules.carryAnimalCriterion(id);
            if (carryCriterion != null) carryAnimalCriteria.add(carryCriterion);
            String powerCard = GuideTriggerRules.powerItemCardSlug(id);
            if (powerCard != null) powerItemCards.add(powerCard);
            if (path.contains("nvg")) nvg = true;
            if (id.equals("aether:valkyrie_cape")) cape = true;
            if (ns.equals("aether") && path.endsWith("pendant")) pendant = true;
            if (ns.equals("tf_dnv") && path.contains("token")) coin = true;
            if (id.equals("twilightforest:magic_map")) magicMap = true;
            if (path.contains("alloy_kiln") || path.contains("alloy_furnace")) alloyKiln = true;
            if (path.contains("golem_steel") && !path.endsWith("_crate")) golemSteel = true;
            if (id.equals("eternal_starlight:golem_steel_crate")) starlightCrate = true;
            if (id.equals("eternal_starlight:aethersent_nugget")) aethersent = true;
            if (id.equals("aeronautics:end_stone_powder")) endPowder = true;
            if (id.equals("minecraft:shulker_shell")) shulkerShell = true;
            if (id.equals("minecraft:elytra")) elytra = true;
            if (id.equals("voidscape:machine_core")) voidCore = true;
            if (GuideTriggerRules.isLightsaberId(id)) lightsaber = true;
            if (GuideTriggerRules.isCreatorSwordId(id)) creatorSword = true;
            if (GuideTriggerRules.isTwilightCharmId(id)) twilightCharm = true;
            if (id.equals("eternal_starlight:crystalborn_catalyst")) crystalborn = true;
            if (UnderwaterGunHands.isGunItem(stack)) firearm = true;
            if (ns.equals("simulated") && path.endsWith("_portable_engine")) portableEngine = true;
            if (id.equals("minecraft:blue_ice")) blueIce = true;
            if (GuideTriggerRules.isAnalogTransmissionItem(id)) analogTransmission = true;
            if (GuideTriggerRules.isAlternativeThrusterItem(id)) alternativeThruster = true;
        }
        if (nvg) grant(player, "survival", "nvg");
        if (divingHelmet) GuideAdvancements.awardCriterion(player, card("survival", "high_temp_diving"), "helmet");
        if (divingBacktank) GuideAdvancements.awardCriterion(player, card("survival", "high_temp_diving"), "backtank");
        if (divingBoots) GuideAdvancements.awardCriterion(player, card("survival", "high_temp_diving"), "boots");
        if (blazeRod) grantLane(player, lane, "regions", "nether_blaze");
        if (cape) grantLane(player, lane, "regions", "aether_glide");
        if (pendant) grantLane(player, lane, "regions", "aether_pendant");
        if (coin) grantLane(player, lane, "regions", "twilight_coin");
        if (magicMap) grantLane(player, lane, "regions", "twilight_magic_map");
        if (alloyKiln) grantLane(player, lane, "regions", "starlight_alloy_kiln");
        if (golemSteel) grantLane(player, lane, "regions", "starlight_golem_steel");
        if (starlightCrate) grantLane(player, lane, "regions", "starlight_crate");
        if (aethersent) grantLane(player, lane, "threats", "starlight_meteor");
        if (endPowder) grantLane(player, lane, "regions", "end_stone_powder");
        if (shulkerShell) grantLane(player, lane, "regions", "end_shulker_shell");
        if (elytra) grantLane(player, lane, "regions", "end_elytra");
        if (voidCore) grantLane(player, lane, "regions", "void_crystallizer");
        if (lightsaber) grant(player, "survival", "lightsaber");
        if (creatorSword) grant(player, "survival", "other_mod_weapons");
        if (twilightCharm) grantLane(player, lane, "regions", "twilight_expedition_gear");
        if (crystalborn) grantLane(player, lane, "regions", "starlight_crystalborn_catalyst");
        if (firearm) grant(player, "survival", "firearm");
        if (portableEngine) grant(player, "power", "portable_engine");
        // 列车第 8 排龙息前置卡：GuideAdvancements.grant 内置「威胁-龙息」完成校验，未完成前绝不授予。
        if (analogTransmission) grant(player, "train", "disconnectable_power");
        if (alternativeThruster) grant(player, "train", "other_power");
        for (String criterion : GuideTriggerRules.CARRY_ANIMAL_CRITERIA) {
            if (carryAnimalCriteria.contains(criterion)) {
                GuideAdvancements.awardCriterion(player, card("survival", "carry_animals"), criterion);
            }
        }
        for (String slug : powerItemCards) {
            grant(player, "power", slug);
        }
        // 列车「车辆装甲」：放置候选由下一 tick 延迟结算累计到 512，这里保留授予被跳过时的兜底补发。
        if (GuideTriggerRules.copycatPlaceTargetReached(player.getData(GuideUnreadAttachments.COPYCAT_PLACED.get()))) {
            grant(player, "train", "vehicle_armor");
        }
        if (blueIce) {
            grant(player, "survival", "blue_ice");
            grantLane(player, lane, "threats", "underground_lava_flow");
            grantLane(player, lane, "threats", "nether_lava_flow");
            grantLane(player, lane, "threats", "nether_lava_unpredictable");
        }
        // Any food stack in inventory also lights the basic food card when consumed via
        // modded direct FoodData paths (blocks/feasts).
        if (GuideAdvancements.isPending(player, card("survival", "food"))
                && (player.getFoodData().getFoodLevel() >= 0)) {
            // consumption events handle this; keep no-op here.
        }
    }

    // ---- utilities -------------------------------------------------------------------

    private static boolean isLoaded(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static String blockId(BlockState state) {
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return key == null ? "" : key.toString();
    }

    private static String itemId(ItemStack stack) {
        if (stack.isEmpty()) {
            return "";
        }
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key == null ? "" : key.toString();
    }

    /** dimblend 核心/旋转维度缺席时 lane 恒为 null。 */
    private static final class Regions {
        private static String laneAt(ServerLevel level, BlockPos pos) {
            if (!ModList.get().isLoaded("dimblend")) {
                return null;
            }
            if (!level.dimension().location().toString().equals("dimblend:rotating")) {
                return null;
            }
            return dimblend.experience.exploration.RotatingGrowthRegion.laneAt(level, pos);
        }
    }

    private static final class YatCompat {
        private static int bottlePurity(ItemStack stack) {
            if (!ModList.get().isLoaded("yet_another_thirst")) {
                return -1;
            }
            try {
                if (!dev.minhnh.yetanotherthirst.core.purity.WaterPurity.isWaterBottle(stack)) {
                    return -1;
                }
                return dev.minhnh.yetanotherthirst.core.purity.WaterPurity.getPurity(stack);
            } catch (Throwable missing) {
                return -1;
            }
        }

        private static int blockPurity(ServerLevel level, BlockPos pos) {
            if (!ModList.get().isLoaded("yet_another_thirst")) {
                return -1;
            }
            try {
                return dev.minhnh.yetanotherthirst.core.purity.WaterPurity.getBlockPurity(level, pos);
            } catch (Throwable missing) {
                return -1;
            }
        }

        private static int fluidPurity(FluidStack stack) {
            if (!ModList.get().isLoaded("yet_another_thirst")) {
                return -1;
            }
            try {
                if (!dev.minhnh.yetanotherthirst.compat.FluidPurityHelper.hasPurity(stack)) {
                    return -1;
                }
                return dev.minhnh.yetanotherthirst.compat.FluidPurityHelper.getPurity(stack);
            } catch (Throwable missing) {
                return -1;
            }
        }
    }

    private static final class SableCompat {
        private static Vec3 projectToWorld(ServerLevel level, Vec3 point) {
            if (!ModList.get().isLoaded("sable")) {
                return point;
            }
            try {
                Vec3 projected = dev.ryanhcode.sable.Sable.HELPER.projectOutOfSubLevel(level, point);
                return projected == null ? point : projected;
            } catch (Throwable missing) {
                return point;
            }
        }

        private static boolean onSubLevel(ServerLevel level, BlockPos pos) {
            if (!ModList.get().isLoaded("sable")) {
                return false;
            }
            try {
                return dev.ryanhcode.sable.Sable.HELPER.getContaining(level, pos) != null;
            } catch (Throwable missing) {
                return false;
            }
        }

        /**
         * 动力「玩家」（Guide (8)）：{@code pos} 所在的强制加载且含物理转向架的 Sable 子世界
         * （{@code collectForceLoadedSubLevels} + {@code simurail:physics_bogey}）此刻的线速度是否正落在
         * 拍击上限 1 m/s 上。客户端在左键 START 处理器开头先发拍击包，服务端
         * {@code ServerboundPunchSubLevelPacket.handle} 施加冲量（核心模组的限速修正随后把速度钳到
         * 1 m/s），下一个包触发的 {@code LeftClickBlock} 立即读到该速度。
         */
        private static boolean punchAtMaxSpeed(ServerLevel level, BlockPos pos) {
            if (!ModList.get().isLoaded("sable")) {
                return false;
            }
            try {
                if (!(dev.ryanhcode.sable.Sable.HELPER.getContaining(level, pos)
                        instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel sub)) {
                    return false;
                }
                dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer container =
                        dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
                boolean forceLoaded = container != null && container.collectForceLoadedSubLevels().contains(sub);
                if (!forceLoaded) {
                    return false;
                }
                boolean hasBogey = subHasPhysicsBogey(sub);
                if (!hasBogey) {
                    return false;
                }
                org.joml.Vector3d velocity = container.physicsSystem().getPipeline()
                        .getLinearVelocity(sub, new org.joml.Vector3d());
                return GuideTriggerRules.punchQualifiesForPlayerCard(true, true, velocity.length());
            } catch (Throwable missing) {
                return false;
            }
        }

        private static boolean subHasPhysicsBogey(dev.ryanhcode.sable.sublevel.ServerSubLevel sub) {
            dev.ryanhcode.sable.sublevel.plot.LevelPlot plot = sub.getPlot();
            if (plot == null) {
                return false;
            }
            for (dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder holder : plot.getLoadedChunks()) {
                net.minecraft.world.level.chunk.LevelChunk chunk = holder == null ? null : holder.getChunk();
                if (chunk == null) {
                    continue;
                }
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be != null && GuideTriggerRules.isPhysicsBogey(blockId(be.getBlockState()))) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private static final class AlternatorCompat {
        private static boolean qualifiesForKineticRecovery(ServerLevel level, BlockPos pos, BlockState state) {
            if (!ModList.get().isLoaded("createaddition") || !ModList.get().isLoaded("simurail")) {
                return false;
            }
            try {
                boolean mounted = false;
                boolean regenActive = false;
                BlockEntity be = level.getBlockEntity(pos);
                if (be instanceof dimblend.experience.compat.cca.AlternatorRegenAccess access) {
                    mounted = access.dimblend$isBogeyMounted();
                    regenActive = access.dimblend$isRegenActive();
                }
                if (!mounted && state.hasProperty(DirectionalBlock.FACING)
                        && state.getValue(DirectionalBlock.FACING) == Direction.DOWN
                        && isLoaded(level, pos.below())) {
                    mounted = GuideTriggerRules.isPhysicsBogey(blockId(level.getBlockState(pos.below())));
                }
                return GuideTriggerRules.qualifiesForKineticRecovery(mounted, regenActive);
            } catch (Throwable missing) {
                return false;
            }
        }
    }
}
