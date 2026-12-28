package dimblend.experience.compat.create;

import static dimblend.experience.compat.create.DeployerRestockRules.shouldRejectExternalInsert;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import dimblend.experience.audit.MixinSourceContractSupport;
import dimblend.experience.compat.bowls.BowlTestBootstrap;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DeployerRestockRulesTest {

    @BeforeAll
    static void bootstrap() {
        BowlTestBootstrap.initialize();
    }

    @Test
    void handStopsRestockingAtEight() {
        assertEquals(8, DeployerRestockRules.EXTERNAL_RESTOCK_STOP_COUNT);
        // The hand is the last slot: index 0 without overflow, 3 with three overflow stacks.
        for (int handSlot : new int[] {0, 3}) {
            for (int held : new int[] {0, 1, 7}) {
                assertFalse(shouldRejectExternalInsert(handSlot, handSlot, held), "held " + held);
            }
            for (int held : new int[] {8, 9, 64}) {
                assertTrue(shouldRejectExternalInsert(handSlot, handSlot, held), "held " + held);
            }
        }
    }

    @Test
    void overflowSlotsAreLeftToCreate() {
        for (int slot = 0; slot < 3; slot++) {
            assertFalse(shouldRejectExternalInsert(slot, 3, 64));
        }
    }

    // ---- whole-package unpacking ----

    /**
     * Create 6.0.10 {@code DeployerItemHandler} as read from its bytecode, plus the restock mixin:
     * overflow slots first (extract only), the hand last, filter checked before the hand.
     */
    private static final class Deployer implements IItemHandler {
        final List<ItemStack> overflow = new ArrayList<>();
        ItemStack held;
        Predicate<ItemStack> filter = stack -> true;

        Deployer(ItemStack held) {
            this.held = held;
        }

        @Override
        public int getSlots() {
            return 1 + overflow.size();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slot >= overflow.size() ? held : overflow.get(slot);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (shouldRejectExternalInsert(slot, getSlots() - 1, held.getCount())
                    || slot < overflow.size() || !isItemValid(slot, stack)) {
                return stack;
            }
            if (!held.isEmpty() && !ItemStack.isSameItemSameComponents(held, stack)) {
                return stack;
            }
            int accepted = Math.min(stack.getCount(), stack.getMaxStackSize() - held.getCount());
            if (!simulate) {
                held = stack.copyWithCount(held.getCount() + accepted);
            }
            return stack.copyWithCount(stack.getCount() - accepted);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int getSlotLimit(int slot) {
            return getStackInSlot(slot).getOrDefault(DataComponents.MAX_STACK_SIZE, 64);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return filter.test(stack);
        }
    }

    private static ItemStack stack(Item item, int count) {
        return new ItemStack(item, count);
    }

    /** Unpacks the way the packager does: ask first, then commit. Nothing may move unless all of it does. */
    private static void assertUnpacks(Deployer deployer, boolean expected, ItemStack... contents) {
        List<ItemStack> items = new ArrayList<>(List.of(contents));
        List<ItemStack> before = items.stream().map(ItemStack::copy).toList();
        ItemStack heldBefore = deployer.held.copy();
        int total = items.stream().mapToInt(ItemStack::getCount).sum();

        assertEquals(expected, DeployerRestockRules.unpackAtomically(deployer, items, true), "simulate");
        assertTrue(ItemStack.matches(heldBefore, deployer.held), "simulating must not touch the hand");
        assertTrue(ItemStack.listMatches(before, items), "simulating must not touch the package");

        assertEquals(expected, DeployerRestockRules.unpackAtomically(deployer, items, false), "execute");
        assertTrue(ItemStack.listMatches(before, items), "the caller still owns the package contents");
        if (expected) {
            assertEquals(heldBefore.getCount() + total, deployer.held.getCount(), "every item arrives");
        } else {
            assertTrue(ItemStack.matches(heldBefore, deployer.held), "a refused package changes nothing");
        }
    }

    /** Control: slot-by-slot simulate then insert, as Create's default handler does, really loses items here. */
    @Test
    void perStackUnpackingLosesItemsAtTheThreshold() {
        Deployer deployer = new Deployer(stack(Items.COBBLESTONE, 7));
        for (int i = 0; i < 2; i++) {
            assertTrue(deployer.insertItem(0, stack(Items.COBBLESTONE, 1), true).isEmpty());
        }
        int lost = 0;
        for (int i = 0; i < 2; i++) {
            lost += ItemHandlerHelper.insertItemStacked(deployer, stack(Items.COBBLESTONE, 1), false).getCount();
        }
        assertEquals(1, lost);
    }

    @Test
    void matchingStacksArriveAsOneBatch() {
        assertUnpacks(new Deployer(stack(Items.COBBLESTONE, 6)), true, stack(Items.COBBLESTONE, 16));
        assertUnpacks(new Deployer(stack(Items.COBBLESTONE, 7)), true,
                stack(Items.COBBLESTONE, 1), stack(Items.COBBLESTONE, 1));
        assertUnpacks(new Deployer(stack(Items.COBBLESTONE, 6)), true,
                stack(Items.COBBLESTONE, 2), stack(Items.COBBLESTONE, 2));
        assertUnpacks(new Deployer(ItemStack.EMPTY), true,
                stack(Items.COBBLESTONE, 32), ItemStack.EMPTY, stack(Items.COBBLESTONE, 32));
        assertUnpacks(new Deployer(ItemStack.EMPTY), true, stack(Items.IRON_PICKAXE, 1));
    }

    @Test
    void overflowSlotsDoNotShiftTheHand() {
        Deployer deployer = new Deployer(stack(Items.COBBLESTONE, 7));
        deployer.overflow.add(stack(Items.COBBLESTONE, 3));
        deployer.overflow.add(stack(Items.DIRT, 64));
        assertUnpacks(deployer, true, stack(Items.COBBLESTONE, 1), stack(Items.COBBLESTONE, 1));
        assertEquals(3, deployer.overflow.get(0).getCount());
    }

    @Test
    void packagesThatDoNotFitWholeAreRefused() {
        // At or above the restock threshold.
        assertUnpacks(new Deployer(stack(Items.COBBLESTONE, 8)), false, stack(Items.COBBLESTONE, 16));
        assertUnpacks(new Deployer(stack(Items.COBBLESTONE, 64)), false, stack(Items.COBBLESTONE, 1));
        // Beyond one stack: 7 + 58 = 65, two full stacks, and items that stack to 16.
        assertUnpacks(new Deployer(stack(Items.COBBLESTONE, 7)), false, stack(Items.COBBLESTONE, 58));
        assertUnpacks(new Deployer(ItemStack.EMPTY), false,
                stack(Items.COBBLESTONE, 64), stack(Items.COBBLESTONE, 64));
        assertUnpacks(new Deployer(stack(Items.ENDER_PEARL, 6)), false, stack(Items.ENDER_PEARL, 11));
        // Unstackable tools: a second one, or one while already holding one.
        assertUnpacks(new Deployer(ItemStack.EMPTY), false,
                stack(Items.IRON_PICKAXE, 1), stack(Items.IRON_PICKAXE, 1));
        assertUnpacks(new Deployer(stack(Items.IRON_PICKAXE, 1)), false, stack(Items.IRON_PICKAXE, 1));
    }

    @Test
    void mixedOrForeignContentsAreRefused() {
        for (ItemStack held : List.of(ItemStack.EMPTY, stack(Items.COBBLESTONE, 1))) {
            assertUnpacks(new Deployer(held.copy()), false, stack(Items.COBBLESTONE, 1), stack(Items.DIRT, 1));
            assertUnpacks(new Deployer(held.copy()), false, stack(Items.DIRT, 1), stack(Items.COBBLESTONE, 1));
        }
        assertUnpacks(new Deployer(stack(Items.COBBLESTONE, 1)), false, stack(Items.DIRT, 1));

        ItemStack named = stack(Items.COBBLESTONE, 1);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("named"));
        assertUnpacks(new Deployer(ItemStack.EMPTY), false, stack(Items.COBBLESTONE, 1), named);
        assertUnpacks(new Deployer(stack(Items.COBBLESTONE, 1)), false, named);
    }

    @Test
    void filterMismatchIsRefused() {
        Deployer deployer = new Deployer(ItemStack.EMPTY);
        deployer.filter = stack -> stack.is(Items.DIRT);
        assertUnpacks(deployer, false, stack(Items.COBBLESTONE, 1));
        assertUnpacks(deployer, true, stack(Items.DIRT, 1), stack(Items.DIRT, 1));
    }

    /** The packager must never see "yes" from the simulation and then "no" from the insertion. */
    @Test
    void simulationAlwaysPredictsTheOutcome() {
        for (Item item : List.of(Items.COBBLESTONE, Items.ENDER_PEARL, Items.IRON_PICKAXE)) {
            int max = item.getDefaultMaxStackSize();
            for (int held = 0; held <= max; held++) {
                for (int first = 1; first <= max; first++) {
                    for (int second : new int[] {0, 1, max}) {
                        boolean fits = held < 8 && held + first + second <= max;
                        assertUnpacks(new Deployer(stack(item, held)), fits, stack(item, first), stack(item, second));
                    }
                }
            }
        }
    }

    @Test
    void handlerIsRegisteredForTheDeployerDuringCommonSetup() throws IOException {
        String handler = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/create/DeployerUnpackingHandler.java");
        assertTrue(handler.contains("UnpackingHandler.REGISTRY.register(AllBlocks.DEPLOYER.get(), INSTANCE)"));
        assertTrue(handler.contains("DeployerRestockRules.unpackAtomically(deployer, items, simulate)"));
        String setup = MixinSourceContractSupport.readSource("src/main/java/dimblend/experience/DimBlend.java")
                .replaceAll("\\s+", " ");
        assertTrue(setup.contains("if (ModList.get().isLoaded(\"create\")) { event.enqueueWork("
                + "dimblend.experience.compat.create.DeployerUnpackingHandler::register); }"));
    }

    /** Headless JUnit never applies mixins, so pin the hook, its registration and its gate. */
    @Test
    void mixinIsCancellablePinnedAndCommon() throws IOException {
        String mixin = MixinSourceContractSupport.stripComments(MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/mixin/compat/create/DeployerItemHandlerRestockMixin.java"))
                .replaceAll("\\s+", " ");
        assertTrue(mixin.contains("at = @At(\"HEAD\"), cancellable = true, require = 1, allow = 1"));
        assertTrue(mixin.contains("shouldRejectExternalInsert(slot, getSlots() - 1, getHeld().getCount())"));
        assertTrue(mixin.contains("cir.setReturnValue(stack)"));

        var config = JsonParser.parseString(MixinSourceContractSupport.readSource(
                "src/main/resources/dimblend_experience.mixins.json")).getAsJsonObject();
        assertTrue(config.getAsJsonArray("mixins").toString()
                .contains("\"compat.create.DeployerItemHandlerRestockMixin\""));
        assertTrue(MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java")
                .contains("DeployerItemHandlerRestockMixin"));
    }
}
