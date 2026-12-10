package dimblend.experience.compat.tavern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ShakerPotionRulesTest {
    @BeforeAll
    static void bootstrap() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void rejectsPotionItemsAndAppliesTheConfiguredWaterPolicy() {
        assertTrue(ShakerPotionRules.isBlockedPotion(PotionContents.createItemStack(Items.POTION, Potions.HEALING)));
        ItemStack water = PotionContents.createItemStack(Items.POTION, Potions.WATER);
        assertTrue(ShakerPotionRules.isBlockedPotion(water, false));
        assertEquals(!ShakerPotionRules.ALLOW_WATER_BOTTLE, ShakerPotionRules.isBlockedPotion(water));
        assertTrue(ShakerPotionRules.isBlockedPotion(Items.SPLASH_POTION.getDefaultInstance()));
        assertTrue(ShakerPotionRules.isBlockedPotion(Items.LINGERING_POTION.getDefaultInstance()));
        assertFalse(ShakerPotionRules.isBlockedPotion(ItemStack.EMPTY));
    }

    @Test
    void waterExemptionRequiresWaterAndNoCustomEffects() {
        ItemStack water = PotionContents.createItemStack(Items.POTION, Potions.WATER);
        assertFalse(ShakerPotionRules.isBlockedPotion(water, true));

        water.set(DataComponents.POTION_CONTENTS,
                new PotionContents(Potions.WATER).withEffectAdded(new MobEffectInstance(MobEffects.POISON, 20)));
        assertTrue(ShakerPotionRules.isBlockedPotion(water, true));
        assertTrue(ShakerPotionRules.isBlockedPotion(PotionContents.createItemStack(Items.POTION, Potions.AWKWARD), true));

        water.remove(DataComponents.POTION_CONTENTS);
        assertTrue(ShakerPotionRules.isBlockedPotion(water, true));
    }

    @Test
    void ordinaryDrinksRemainAllowedEvenWhenTheyCarryPotionContents() {
        ItemStack drink = Items.HONEY_BOTTLE.getDefaultInstance();
        drink.set(DataComponents.POTION_CONTENTS, new PotionContents(Potions.POISON));
        assertFalse(ShakerPotionRules.isBlockedPotion(drink));
    }
}
