package dimblend.experience.gametest;

import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

@PrefixGameTestTemplate(false)
public final class FlintIgnitionGameTests {
    private FlintIgnitionGameTests() {}

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience")
    public static void disposableFlintConsumesOneAndBreaksOnlyWhenEmpty(GameTestHelper helper) {
        var stack = new ItemStack(Items.FLINT_AND_STEEL, 2);
        helper.assertTrue(stack.getMaxStackSize() == 16 && !stack.isDamageableItem()
                && !stack.has(DataComponents.MAX_DAMAGE) && !stack.has(DataComponents.DAMAGE), "disposable defaults");
        var level = helper.getLevel();
        var creative = GameTestPlayers.create(helper, GameType.CREATIVE, Vec3.ZERO);
        var survival = GameTestPlayers.create(helper, GameType.SURVIVAL, Vec3.ZERO);
        List<Item> breaks = new ArrayList<>();
        stack.hurtAndBreak(1, level, creative, breaks::add);
        helper.assertTrue(stack.getCount() == 2 && breaks.isEmpty(), "creative ignition is free");
        stack.hurtAndBreak(1, level, survival, breaks::add);
        helper.assertTrue(stack.getCount() == 1 && breaks.isEmpty(), "survival ignition consumes one");
        stack.hurtAndBreak(1, level, (LivingEntity) null, breaks::add);
        helper.assertTrue(stack.isEmpty() && breaks.equals(List.of(Items.FLINT_AND_STEEL)),
                "dispenser ignition consumes the last item and reports one break");
        helper.succeed();
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience")
    public static void disposableFlintRejectsEnchantingAndMigratesOldDamage(GameTestHelper helper) {
        var legacyPatch = DataComponentPatch.builder().set(DataComponents.DAMAGE, 19).build();
        var stack = new ItemStack(Items.FLINT_AND_STEEL.builtInRegistryHolder(), 1, legacyPatch);
        var level = helper.getLevel();
        var unbreaking = level.holderOrThrow(Enchantments.UNBREAKING);
        var mending = level.holderOrThrow(Enchantments.MENDING);
        var vanishing = level.holderOrThrow(Enchantments.VANISHING_CURSE);
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        book.enchant(unbreaking, 3);
        helper.assertTrue(!stack.isEnchantable() && !stack.isBookEnchantable(book)
                && !stack.supportsEnchantment(unbreaking) && !stack.supportsEnchantment(mending)
                && !stack.supportsEnchantment(vanishing), "enchantment table, books and curse support must be blocked");
        stack.enchant(unbreaking, 3);
        helper.assertTrue(!stack.isEnchanted() && ItemStack.isSameItemSameComponents(stack, new ItemStack(Items.FLINT_AND_STEEL)),
                "direct enchantment must fail and old flint must stack with new flint");
        helper.succeed();
    }
}
