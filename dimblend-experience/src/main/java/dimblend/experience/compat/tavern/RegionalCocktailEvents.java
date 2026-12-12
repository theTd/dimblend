package dimblend.experience.compat.tavern;

import com.github.ysbbbbbb.kaleidoscopetavern.item.CocktailBlockItem;
import dimblend.api.RegionLanes;
import dimblend.api.WorldPositions;
import dimblend.experience.DimBlend;
import dimblend.experience.advancement.DblAdvancements;
import java.util.OptionalInt;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingUseTotemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class RegionalCocktailEvents {
    private static final ResourceLocation ROTATING = ResourceLocation.fromNamespaceAndPath("dimblend", "rotating");
    private static final ResourceLocation MODIFIER_ID =
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "cocktail_region_health");
    private static final AttributeModifier HEALTH_MODIFIER = new AttributeModifier(
            MODIFIER_ID, RegionalCocktailRules.HEALTH_BONUS, AttributeModifier.Operation.ADD_VALUE);

    private static final DeferredRegister<MobEffect> EFFECTS =
            DeferredRegister.create(Registries.MOB_EFFECT, DimBlend.MODID);
    public static final DeferredHolder<MobEffect, MobEffect> REGIONAL_SPECIAL =
            EFFECTS.register("regional_special", RegionalSpecialEffect::new);

    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, DimBlend.MODID);
    private static final DeferredHolder<AttachmentType<?>, AttachmentType<RegionalCocktailState>> STATE =
            ATTACHMENTS.register("regional_cocktail", () -> AttachmentType.builder(() -> RegionalCocktailState.EMPTY)
                    .serialize(RegionalCocktailState.CODEC)
                    .build());

    public static void register(IEventBus modEventBus) {
        EFFECTS.register(modEventBus);
        ATTACHMENTS.register(modEventBus);

        IEventBus gameBus = NeoForge.EVENT_BUS;
        if (ModList.get().isLoaded("kaleidoscope_tavern")) {
            gameBus.addListener(RegionalCocktailEvents::onDrinkFinished);
        }
        gameBus.addListener((PlayerTickEvent.Post event) -> syncPlayer(event.getEntity()));
        gameBus.addListener((PlayerEvent.PlayerLoggedInEvent event) -> syncPlayer(event.getEntity()));
        gameBus.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> syncPlayer(event.getEntity()));
        gameBus.addListener((PlayerEvent.PlayerRespawnEvent event) -> syncPlayer(event.getEntity()));
        gameBus.addListener(RegionalCocktailEvents::onClone);
        gameBus.addListener(EventPriority.LOWEST, false, LivingUseTotemEvent.class, RegionalCocktailEvents::onUseTotem);
    }

    private static void onDrinkFinished(LivingEntityUseItemEvent.Finish event) {
        // NeoForge retains the pre-consumption stack here even when the drink returns a glass.
        if (event.getEntity() instanceof ServerPlayer player && TavernItems.isEligibleCocktail(event.getItem())) {
            synchronize(player, true);
        }
    }

    /**
     * 「区域特调」口径的饮品判定，与 {@link #onDrinkFinished} 用的是同一段逻辑（含
     * {@code mystery_cocktail} / {@code molotov} 排除），供同包的微醺规则复用而不复制一份。
     *
     * <p>仅供包内复用：区域特调自己的行为（血量上限加成、指示效果、区域移动清零）不受影响。</p>
     */
    static boolean isEligibleCocktail(ItemStack stack) {
        return TavernItems.isEligibleCocktail(stack);
    }

    private static void syncPlayer(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            synchronize(serverPlayer, false);
        }
    }

    private static void synchronize(ServerPlayer player, boolean finishedCocktail) {
        if (!player.isAlive()) {
            return;
        }
        RegionalCocktailState state = player.getExistingData(STATE).orElse(RegionalCocktailState.EMPTY);
        if (!state.active() && !finishedCocktail) {
            removeHealthModifier(player);
            return;
        }

        ServerLevel level = player.serverLevel();
        String dimension = level.dimension().location().toString();
        OptionalInt region = currentRegion(player, level);
        RegionalCocktailState afterMove = RegionalCocktailRules.afterMove(state, dimension, region);
        if (afterMove != state) {
            player.setData(STATE, afterMove);
            removeBonusAndIndicator(player);
        }

        RegionalCocktailState next = afterMove;
        if (finishedCocktail && region.isPresent()) {
            next = RegionalCocktailRules.afterDrink(afterMove, dimension, region.getAsInt(),
                    RegionalCocktailRules.ONCE_PER_REGION_LIFETIME);
            if (next != afterMove) {
                player.setData(STATE, next);
                DblAdvancements.award(player, DblAdvancements.REGIONAL_SPECIAL,
                        DblAdvancements.CRITERION_OBTAINED_REGIONAL_SPECIAL);
                if (player.hasEffect(REGIONAL_SPECIAL)) {
                    player.removeEffect(REGIONAL_SPECIAL);
                }
            }
        }

        if (!next.active()) {
            removeHealthModifier(player);
            return;
        }
        AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth != null && (next != afterMove
                || RegionalCocktailRules.needsHealthModifier(next, maxHealth.hasModifier(MODIFIER_ID)))) {
            maxHealth.removeModifier(MODIFIER_ID);
            maxHealth.addPermanentModifier(HEALTH_MODIFIER);
        }
        if (RegionalCocktailRules.needsIndicator(next, player.hasEffect(REGIONAL_SPECIAL))) {
            player.addEffect(new MobEffectInstance(
                    REGIONAL_SPECIAL, MobEffectInstance.INFINITE_DURATION, 0, false, false, true));
        }
    }

    private static OptionalInt currentRegion(ServerPlayer player, ServerLevel level) {
        if (!level.dimension().location().equals(ROTATING)) {
            return OptionalInt.of(0);
        }
        if (!ModList.get().isLoaded("dimblend")) {
            return OptionalInt.empty();
        }
        return RotatingRegions.currentRegion(player, level);
    }

    private static void removeHealthModifier(ServerPlayer player) {
        AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth != null && maxHealth.removeModifier(MODIFIER_ID) && player.getHealth() > player.getMaxHealth()) {
            player.setHealth(player.getMaxHealth());
        }
    }

    private static void onClone(PlayerEvent.Clone event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            applyDeathPolicy(event.getOriginal(), player, event.isWasDeath());
        }
    }

    private static void onUseTotem(LivingUseTotemEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            applyDeathPolicy(player, player, true);
        }
    }

    private static void applyDeathPolicy(Player original, ServerPlayer player, boolean wasDeath) {
        boolean clear = wasDeath && RegionalCocktailRules.CLEAR_ON_DEATH;
        original.getExistingData(STATE).ifPresent(state -> player.setData(STATE,
                RegionalCocktailRules.afterDeathProtection(state, clear)));
        if (clear) {
            removeBonusAndIndicator(player);
        }
    }

    private static void removeBonusAndIndicator(ServerPlayer player) {
        removeHealthModifier(player);
        player.removeEffect(REGIONAL_SPECIAL);
    }

    private static final class RotatingRegions {
        private static OptionalInt currentRegion(ServerPlayer player, ServerLevel level) {
            if (RegionLanes.bandSize(level) <= 0) {
                return OptionalInt.empty();
            }
            int worldX = Mth.floor(WorldPositions.projectToWorld(level, player.position()).x());
            return OptionalInt.of(RegionLanes.regionOfBlockX(level, worldX));
        }
    }

    private static final class TavernItems {
        private static boolean isEligibleCocktail(ItemStack stack) {
            return RegionalCocktailRules.isEligibleCocktail(
                    BuiltInRegistries.ITEM.getKey(stack.getItem()), stack.getItem() instanceof CocktailBlockItem);
        }
    }

    private static final class RegionalSpecialEffect extends MobEffect {
        private RegionalSpecialEffect() {
            super(MobEffectCategory.BENEFICIAL, 0xE8B44C);
        }
    }

    private RegionalCocktailEvents() {
    }
}
