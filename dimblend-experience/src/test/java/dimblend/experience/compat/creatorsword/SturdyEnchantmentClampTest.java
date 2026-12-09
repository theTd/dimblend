package dimblend.experience.compat.creatorsword;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class SturdyEnchantmentClampTest {
    @BeforeAll
    static void bootstrapMinecraft() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void clampsBothComponentsAndPreservesOtherEnchantments() {
        Holder<Enchantment> sturdy = enchantment("Sturdy");
        Holder<Enchantment> other = enchantment("Other");
        ItemStack stack = new ItemStack(Items.DIAMOND_PICKAXE);
        stack.set(DataComponents.ENCHANTMENTS, enchantments(sturdy, 2, other));
        stack.set(DataComponents.STORED_ENCHANTMENTS, enchantments(sturdy, 3, other));

        assertTrue(SturdyEnchantmentClamp.clampStack(stack, sturdy));
        ItemEnchantments applied = stack.get(DataComponents.ENCHANTMENTS);
        ItemEnchantments stored = stack.get(DataComponents.STORED_ENCHANTMENTS);
        assertEquals(1, applied.getLevel(sturdy));
        assertEquals(1, stored.getLevel(sturdy));
        assertEquals(4, applied.getLevel(other));
        assertEquals(4, stored.getLevel(other));

        assertFalse(SturdyEnchantmentClamp.clampStack(stack, sturdy));
        assertSame(applied, stack.get(DataComponents.ENCHANTMENTS));
        assertSame(stored, stack.get(DataComponents.STORED_ENCHANTMENTS));
    }

    @Test
    void clampsLegacyBooksAndLeavesMissingComponentsAlone() {
        Holder<Enchantment> sturdy = enchantment("Sturdy");
        Holder<Enchantment> other = enchantment("Other");
        ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
        book.set(DataComponents.STORED_ENCHANTMENTS, enchantments(sturdy, 3, other));
        ItemEnchantments applied = book.get(DataComponents.ENCHANTMENTS);
        assertTrue(SturdyEnchantmentClamp.clampStack(book, sturdy));
        assertSame(applied, book.get(DataComponents.ENCHANTMENTS));
        assertEquals(1, book.get(DataComponents.STORED_ENCHANTMENTS).getLevel(sturdy));
        assertFalse(SturdyEnchantmentClamp.clampStack(ItemStack.EMPTY, sturdy));
    }

    @Test
    void alreadyClampedCacheAndMissingRegistryAreNoOps() {
        Holder<Enchantment> sturdy = enchantment("Sturdy");
        Holder<Enchantment> other = enchantment("Other");
        ItemEnchantments levelOne = enchantments(sturdy, 1, other);
        assertSame(levelOne, SturdyEnchantmentClamp.clampEnchantments(levelOne, sturdy));
        assertSame(ItemEnchantments.EMPTY,
                SturdyEnchantmentClamp.clampEnchantments(ItemEnchantments.EMPTY, sturdy));
        ItemEnchantments levelThree = enchantments(sturdy, 3, other);
        assertSame(levelThree, SturdyEnchantmentClamp.clampCache(levelThree, RegistryAccess.EMPTY));
    }

    private static Holder<Enchantment> enchantment(String name) {
        var cost = Enchantment.constantCost(1);
        return Holder.direct(new Enchantment(Component.literal(name),
                Enchantment.definition(HolderSet.direct(), 1, 5, cost, cost, 1, EquipmentSlotGroup.ANY),
                HolderSet.direct(), DataComponentMap.EMPTY));
    }

    private static ItemEnchantments enchantments(Holder<Enchantment> sturdy, int level, Holder<Enchantment> other) {
        var mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        mutable.set(sturdy, level);
        mutable.set(other, 4);
        return mutable.toImmutable();
    }
}
