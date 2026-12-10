package dimblend.experience.gametest;

import com.github.ysbbbbbb.kaleidoscopetavern.blockentity.mixology.ShakerBlockEntity;
import dimblend.experience.DimBlend;
import dimblend.experience.compat.tavern.RegionalCocktailEvents;
import dimblend.experience.exploration.BackpackTotemProtection;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingUseTotemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@PrefixGameTestTemplate(false)
public final class RegionalCocktailGameTests {
    private static final ResourceLocation HEALTH_MODIFIER =
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "cocktail_region_health");

    @GameTest(template = "empty", templateNamespace = DimBlend.MODID, batch = "regional_cocktail")
    public static void drinkingGrantsTemporaryHealthAndRestoresTheIndicator(GameTestHelper helper) {
        ServerPlayer player = drinker(helper);
        float baseMaxHealth = player.getMaxHealth();
        player.setHealth(12.0F);
        Item cocktail = tavernItem("signature_cocktail");
        helper.assertTrue(cocktail != Items.AIR, "signature cocktail is missing from Tavern's registry");
        player.addEffect(new MobEffectInstance(RegionalCocktailEvents.REGIONAL_SPECIAL, 200, 1));

        drink(player, cocktail);
        helper.assertValueEqual(player.getMaxHealth(), baseMaxHealth + 10.0F, "health cap after finishing the cocktail");
        helper.assertValueEqual(player.getHealth(), 12.0F, "current health after raising the cap");
        assertIndicator(helper, player);

        drink(player, cocktail);
        helper.assertValueEqual(player.getMaxHealth(), baseMaxHealth + 10.0F, "health cap after a second cocktail");

        player.removeAllEffects();
        helper.assertFalse(player.hasEffect(RegionalCocktailEvents.REGIONAL_SPECIAL), "indicator should clear like a normal effect");
        helper.assertValueEqual(player.getMaxHealth(), baseMaxHealth + 10.0F, "health cap immediately after clearing effects");

        helper.runAfterDelay(1, () -> {
            player.doTick();
            assertIndicator(helper, player);
            helper.assertValueEqual(player.getMaxHealth(), baseMaxHealth + 10.0F, "health cap after restoring the indicator");
            player.setHealth(player.getMaxHealth());

            // Switch the detached player's real level and post the event used after dimension travel.
            ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
            helper.assertTrue(nether != null, "test requires the Nether as a second region");
            player.setServerLevel(nether);
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerChangedDimensionEvent(
                    player, helper.getLevel().dimension(), nether.dimension()));
            helper.assertValueEqual(player.getMaxHealth(), baseMaxHealth, "health cap after leaving the region");
            helper.assertValueEqual(player.getHealth(), baseMaxHealth, "current health after leaving the region");
            helper.assertFalse(player.hasEffect(RegionalCocktailEvents.REGIONAL_SPECIAL), "leaving should clear the indicator");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", templateNamespace = DimBlend.MODID, batch = "regional_cocktail")
    public static void grantingOnlyTheIndicatorDoesNotRaiseHealth(GameTestHelper helper) {
        ServerPlayer player = drinker(helper);
        float baseMaxHealth = player.getMaxHealth();
        player.addEffect(new MobEffectInstance(RegionalCocktailEvents.REGIONAL_SPECIAL, 200));
        helper.assertTrue(player.hasEffect(RegionalCocktailEvents.REGIONAL_SPECIAL), "test effect was not granted");
        helper.assertValueEqual(player.getMaxHealth(), baseMaxHealth, "health cap after granting only the indicator");
        player.doTick();
        helper.assertValueEqual(player.getMaxHealth(), baseMaxHealth, "health cap on the next tick");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = DimBlend.MODID, batch = "regional_cocktail")
    public static void eitherHeldTotemClearsRegionalSpecialOnRevival(GameTestHelper helper) {
        try (var rules = new BackpackTotemGameTests.Rules(helper, true, false)) {
            for (InteractionHand hand : InteractionHand.values()) {
                var player = rules.newPlayer();
                float baseMaxHealth = player.getMaxHealth();
                activateRegionalSpecial(helper, player, baseMaxHealth);
                player.setItemInHand(hand, new ItemStack(Items.TOTEM_OF_UNDYING));
                player.hurt(player.damageSources().generic(), 1000);
                helper.assertTrue(player.isAlive() && player.getHealth() == 1.0F
                        && player.getItemInHand(hand).isEmpty() && !BackpackTotemProtection.active(player),
                        "lethal damage must consume the " + hand + " totem and revive without cloning");
                assertCleared(helper, player, baseMaxHealth);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = DimBlend.MODID, batch = "regional_cocktail")
    public static void canceledTotemUsePreservesRegionalSpecial(GameTestHelper helper) {
        var player = drinker(helper);
        float baseMaxHealth = player.getMaxHealth();
        activateRegionalSpecial(helper, player, baseMaxHealth);
        var stack = new ItemStack(Items.TOTEM_OF_UNDYING);
        Consumer<LivingUseTotemEvent> cancel = event -> {
            if (event.getEntity() == player) {
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, LivingUseTotemEvent.class, cancel);
        try {
            helper.assertFalse(CommonHooks.onLivingUseTotem(player, player.damageSources().generic(), stack,
                    InteractionHand.MAIN_HAND), "totem attempt must be canceled");
            helper.assertTrue(hasActiveState(player), "canceled totem cleared the active state");
            helper.assertValueEqual(player.getMaxHealth(), baseMaxHealth + 10.0F, "health cap after canceled totem");
            assertIndicator(helper, player);
        } finally {
            NeoForge.EVENT_BUS.unregister(cancel);
            player.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_supplement_death", batch = "regional_cocktail_death")
    public static void backpackAndCuriosTotemsDoNotPreserveRegionalSpecialOnClone(GameTestHelper helper) {
        try (var rules = new BackpackTotemGameTests.Rules(helper, true, false)) {
            for (boolean charm : new boolean[] {false, true}) {
                var original = rules.newPlayer();
                float baseMaxHealth = original.getMaxHealth();
                activateRegionalSpecial(helper, original, baseMaxHealth);
                var totem = new ItemStack(Items.TOTEM_OF_UNDYING);
                if (charm) {
                    helper.assertTrue(BackpackTotemGameTests.equipIntoCharmSlot(original, totem),
                            "Curios charm slot fixture must accept the totem");
                } else {
                    original.getInventory().items.set(9, totem);
                }
                BackpackTotemGameTests.die(helper, original, true);
                helper.assertTrue(BackpackTotemProtection.active(original), "expected a protected death, charm=" + charm);
                helper.assertTrue(hasActiveState(original), "original state must reach the death clone");
                var replacement = BackpackTotemGameTests.clonePlayer(rules, original, false);
                assertCleared(helper, replacement, baseMaxHealth);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = DimBlend.MODID, batch = "regional_cocktail")
    public static void shakerRejectsPotionsAndCleansPlacedContents(GameTestHelper helper) {
        ServerPlayer player = BedRestGameTests.player(helper);
        ItemStack shakerStack = tavernItem("shaker").getDefaultInstance();
        Item rum = tavernItem("rum");
        ItemStack potion = PotionContents.createItemStack(Items.POTION, Potions.HEALING);
        ItemStack splash = PotionContents.createItemStack(Items.SPLASH_POTION, Potions.POISON);
        shakerStack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(
                List.of(potion, rum.getDefaultInstance(), splash)));

        BlockPos support = new BlockPos(1, 1, 1);
        helper.setBlock(support, Blocks.STONE);
        BlockPos worldSupport = helper.absolutePos(support);
        BlockHitResult hit = new BlockHitResult(worldSupport.getCenter().add(0, 0.5, 0), Direction.UP, worldSupport, false);
        BlockItem shakerItem = (BlockItem) shakerStack.getItem();
        var result = shakerItem.place(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, shakerStack, hit));
        helper.assertTrue(result.consumesAction(), "the prefilled shaker should place normally");

        ShakerBlockEntity shaker = helper.getBlockEntity(support.above());
        var storage = shaker.getStorage();
        helper.assertTrue(storage.getStackInSlot(0).isEmpty(), "placed shaker kept a potion");
        helper.assertTrue(storage.getStackInSlot(1).is(rum), "placed shaker lost the rum");
        helper.assertTrue(storage.getStackInSlot(2).isEmpty(), "placed shaker kept a splash potion");
        helper.assertFalse(shaker.addIngredient(potion, player), "shaker accepted a potion from a player");
        helper.assertValueEqual(potion.getCount(), 1, "held potion after the rejected insertion");
        helper.assertTrue(storage.getStackInSlot(0).isEmpty(), "rejected potion entered the shaker");
        helper.succeed();
    }

    private static ServerPlayer drinker(GameTestHelper helper) {
        ServerPlayer player = BedRestGameTests.player(helper);
        player.setNoGravity(true);
        player.getFoodData().setFoodLevel(10);
        return player;
    }

    private static void drink(ServerPlayer player, Item item) {
        ItemStack stack = item.getDefaultInstance();
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        player.startUsingItem(InteractionHand.MAIN_HAND);
        BedRestGameTests.tick(player, stack.getUseDuration(player));
    }

    private static void assertIndicator(GameTestHelper helper, ServerPlayer player) {
        MobEffectInstance indicator = player.getEffect(RegionalCocktailEvents.REGIONAL_SPECIAL);
        helper.assertTrue(indicator != null && indicator.isInfiniteDuration() && indicator.getAmplifier() == 0
                && !indicator.isAmbient() && !indicator.isVisible() && indicator.showIcon(), "incorrect regional indicator");
    }

    private static void activateRegionalSpecial(GameTestHelper helper, ServerPlayer player, float baseMaxHealth) {
        player.getFoodData().setFoodLevel(10);
        player.setNoGravity(true);
        drink(player, tavernItem("signature_cocktail"));
        helper.assertTrue(hasActiveState(player), "drinking must activate regional special");
        helper.assertValueEqual(player.getMaxHealth(), baseMaxHealth + 10.0F, "health cap before totem use");
        assertIndicator(helper, player);
        player.setHealth(player.getMaxHealth());
    }

    private static boolean hasActiveState(ServerPlayer player) {
        CompoundTag attachments = player.serializeAttachments(player.registryAccess());
        return attachments != null
                && attachments.getCompound("dimblend_experience:regional_cocktail").getBoolean("active");
    }

    private static void assertCleared(GameTestHelper helper, ServerPlayer player, float baseMaxHealth) {
        helper.assertFalse(hasActiveState(player), "the regional special attachment remains active");
        helper.assertFalse(player.getAttribute(Attributes.MAX_HEALTH).hasModifier(HEALTH_MODIFIER),
                "the regional health modifier survived totem protection");
        helper.assertValueEqual(player.getMaxHealth(), baseMaxHealth, "health cap after totem protection");
        helper.assertTrue(player.getHealth() <= baseMaxHealth, "health exceeded the restored cap");
        helper.assertFalse(player.hasEffect(RegionalCocktailEvents.REGIONAL_SPECIAL), "indicator survived totem protection");
        player.doTick();
        helper.assertFalse(player.hasEffect(RegionalCocktailEvents.REGIONAL_SPECIAL), "tick restored a cleared indicator");
        helper.assertValueEqual(player.getMaxHealth(), baseMaxHealth, "health cap after the next tick");
    }

    private static Item tavernItem(String path) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("kaleidoscope_tavern", path));
    }

    private RegionalCocktailGameTests() {
    }
}
