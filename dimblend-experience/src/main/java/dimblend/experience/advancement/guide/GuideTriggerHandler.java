package dimblend.experience.advancement.guide;

import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.reward.RewardWagonSites;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.DyeItem;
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
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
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

    private GuideTriggerHandler() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onItemUseFinish);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onDamage);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onDeath);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onRightClickItem);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onEntityInteract);
        NeoForge.EVENT_BUS.addListener(GuideTriggerHandler::onPlace);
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
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()) {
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
            if ("deeperdarker".equals(lane) && isLoaded(level, below)
                    && blockId(level.getBlockState(below)).equals("minecraft:sculk_sensor")) {
                grantLane(player, lane, "threats", "deeper_sensor");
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
        if (id.equals("kaleidoscope_end:suspicious_end_stone")) {
            grantLane(player, lane, "regions", "end_suspicious_stone");
        }
        if (id.equals("simurail:physics_bogey")) {
            // no-op: interaction event handles screen open
        }
        if (id.contains("hearth")) {
            grant(player, "train", "train_thermal");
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
            String ore = oreSlug(state, id);
            if (ore != null) {
                grantLane(player, lane, "regions", ore);
            }
        }
    }

    private static String oreSlug(BlockState state, String id) {
        if (id.equals("minecraft:nether_quartz_ore")) return "quartz";
        if (id.equals("minecraft:nether_gold_ore") || id.equals("minecraft:gilded_blackstone")) return "gold";
        if (id.contains("coal_ore")) return "coal";
        if (id.contains("copper_ore")) return "copper";
        if (id.contains("iron_ore")) return "iron";
        if (id.contains("zinc_ore")) return "zinc";
        if (id.contains("gold_ore")) return "gold";
        if (id.contains("emerald_ore")) return "emerald";
        if (id.contains("lapis_ore")) return "lapis";
        if (id.contains("redstone_ore")) return "redstone";
        if (id.contains("diamond_ore")) return "diamond";
        if (id.contains("platinum_ore")) return "platinum";
        if (id.contains("saltpeter_ore")) return "saltpeter";
        if (id.contains("deepsilver_ore")) return "silver";
        return null;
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
                && GuideAdvancements.isPending(player, card("threats", "deeper_warden"))
                && hasWarden(level, near8)) {
            grantLane(player, lane, "threats", "deeper_warden");
        }
        if (lane != null && ("underground".equals(lane) || "nether".equals(lane))
                && countLavaSources(level, player.blockPosition(), 8) > 8) {
            if ("underground".equals(lane)) {
                grantLane(player, lane, "threats", "underground_lava_lake");
            } else {
                grantLane(player, lane, "threats", "nether_lava_sea");
            }
        }
        if (lane != null && "voidscape".equals(lane)
                && GuideAdvancements.isPending(player, card("regions", "void_water_intake"))) {
            if (findBlock(level, player.blockPosition(), 4, "createfirefightingadd:water_intake")) {
                grantLane(player, lane, "regions", "void_water_intake");
            }
        }
        if (GuideAdvancements.isPending(player, card("train", "train_thermal"))
                && findBlock(level, player.blockPosition(), 4, "hearth")) {
            grant(player, "train", "train_thermal");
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
        if (id.equals("simurail:physics_bogey")) {
            grant(player, "train", "throttle_adjust");
        }
        if (id.equals("dimblend_blocks:creative_shaft") && heldId.equals("create:wrench")) {
            grant(player, "train", "creative_shaft");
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
        if (id.equals("createaddition:large_connector") && SableCompat.onSubLevel(level, pos)) {
            grant(player, "train", "train_electric_link");
        }
        if (id.equals("minecraft:sculk_sensor") && "deeperdarker".equals(lane)) {
            grantLane(player, lane, "threats", "deeper_sensor");
        }
        BlockPos above = pos.above();
        if (!id.equals("minecraft:cake") && held.getItem() instanceof net.minecraft.world.item.BlockItem
                && blockId(state).contains("cake")) {
            grant(player, "survival", "plated_food");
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
                || !(event.getLevel() instanceof ServerLevel)) {
            return;
        }
        String id = blockId(event.getState());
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
        boolean aethersent = false;
        boolean oxidizedNugget = false;
        boolean endPowder = false;
        boolean shulkerShell = false;
        boolean elytra = false;
        boolean voidCrystal = false;
        boolean portableEngine = false;
        boolean blueIce = false;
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
            if (path.contains("golem_steel")) golemSteel = true;
            if (id.equals("eternal_starlight:aethersent_nugget")) aethersent = true;
            if (id.equals("eternal_starlight:oxidized_golem_steel_nugget")) oxidizedNugget = true;
            if (id.equals("aeronautics:end_stone_powder")) endPowder = true;
            if (id.equals("minecraft:shulker_shell")) shulkerShell = true;
            if (id.equals("minecraft:elytra")) elytra = true;
            if (id.equals("voidscape:voidic_crystal")) voidCrystal = true;
            if (ns.equals("simulated") && path.endsWith("_portable_engine")) portableEngine = true;
            if (id.equals("minecraft:blue_ice")) blueIce = true;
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
            if (path.contains("golem_steel")) golemSteel = true;
            if (id.equals("eternal_starlight:aethersent_nugget")) aethersent = true;
            if (id.equals("eternal_starlight:oxidized_golem_steel_nugget")) oxidizedNugget = true;
            if (id.equals("aeronautics:end_stone_powder")) endPowder = true;
            if (id.equals("minecraft:shulker_shell")) shulkerShell = true;
            if (id.equals("minecraft:elytra")) elytra = true;
            if (id.equals("voidscape:voidic_crystal")) voidCrystal = true;
            if (ns.equals("simulated") && path.endsWith("_portable_engine")) portableEngine = true;
            if (id.equals("minecraft:blue_ice")) blueIce = true;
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
        if (aethersent) grantLane(player, lane, "threats", "starlight_meteor");
        if (oxidizedNugget) grantLane(player, lane, "threats", "starlight_lava_factory");
        if (endPowder) grantLane(player, lane, "regions", "end_stone_powder");
        if (shulkerShell) grantLane(player, lane, "regions", "end_shulker_shell");
        if (elytra) grantLane(player, lane, "regions", "end_elytra");
        if (voidCrystal) grantLane(player, lane, "regions", "void_crystallizer");
        if (portableEngine) grant(player, "power", "portable_engine");
        for (String criterion : GuideTriggerRules.CARRY_ANIMAL_CRITERIA) {
            if (carryAnimalCriteria.contains(criterion)) {
                GuideAdvancements.awardCriterion(player, card("survival", "carry_animals"), criterion);
            }
        }
        for (String slug : powerItemCards) {
            grant(player, "power", slug);
        }
        if (blueIce) {
            grant(player, "survival", "blue_ice");
            grantLane(player, lane, "threats", "underground_lava_flow");
            grantLane(player, lane, "threats", "nether_lava_flow");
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
    }
}
