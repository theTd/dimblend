package dimblend.experience.compat.cookery;

import javax.annotation.Nullable;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;

/**
 * Validation-first drain pipeline for generic {@code Capabilities.FluidHandler.ITEM} water
 * containers held in the player's hand (anything that is not one of the explicitly handled water
 * containers).
 *
 * <ol>
 *   <li>{@link #probe(IFluidHandlerItem)} first performs an un-targeted {@code drain(Integer.MAX_VALUE,
 *       SIMULATE)} on the handler — never capped at the 1500 mB tank capacity, so a 2000 mB
 *       container is measured at 2000 mB and correctly rejected by the strict whole-amount space
 *       gate. If that returns nothing or a non-water fluid (e.g. tank 0 is lava), it then walks the
 *       tanks and, for each tank holding water, issues a targeted {@code drain(FluidStack, SIMULATE)}
 *       built from that tank's full stack and components; the first targeted simulate that returns
 *       that exact water stack becomes the probe result (R3 Blocking #2). It never calls
 *       {@code EXECUTE}.</li>
 *   <li>{@link #evaluate(Probe, int, int)} applies {@link SteamerCampfireRules#decideFill(int,
 *       int, int)} (purity first, then full tank, then strict whole-amount space).</li>
 *   <li>{@link #attempt(IFluidHandlerItem, Probe, int, int, boolean)} calls
 *       {@code FluidAction.EXECUTE} only on the server when validation passed: exactly one
 *       {@code FluidStack}-overload drain matching the same fluid and the same
 *       {@code DataComponents} purity, asserted to return the exact simulated fluid and amount,
 *       then reads {@code handler.getContainer()}. The result distinguishes a failed drain from a
 *       successful drain that returned no container item ({@link Result#executed()} vs an empty
 *       {@link Result#remainder()}): consumable single-item containers such as NeoForge's
 *       {@code FluidHandlerItemStack.Consumable} empty to nothing and are still a valid success.
 *       All rejections (dirty, full, insufficient space, non-water, mismatch) and the client side
 *       perform zero {@code EXECUTE} calls.</li>
 * </ol>
 */
public final class SteamerCampfireGenericFill {

    public static final int NO_COMPONENT_PURITY = -1;

    public enum Outcome {
        NOT_WATER,
        REJECT_DIRTY,
        REJECT_FULL,
        REJECT_INSUFFICIENT_SPACE,
        ACCEPTED,
        /** Execute returned a different fluid/components/amount than simulated (treated as failure). */
        DRAIN_MISMATCH
    }

    /** Full simulated water stack (fluid + amount + components/purity) from one SIMULATE drain. */
    public record Probe(FluidStack simulated) {
        public Probe {
            simulated = simulated.copy();
        }

        public int amountMb() {
            return this.simulated.getAmount();
        }
    }

    /**
     * @param outcome   validation/execution outcome
     * @param amountMb  full simulated water amount (0 for {@link Outcome#NOT_WATER})
     * @param executed  whether the single server-side {@code EXECUTE} drain actually ran and matched
     *                  the simulated stack; this — not the remainder — distinguishes a successful
     *                  drain from a rejected one ({@code false} on every rejection, on the client
     *                  side ({@code allowExecute=false}) and on {@link Outcome#DRAIN_MISMATCH})
     * @param remainder resulting container stack after an executed drain, copied; {@link ItemStack#EMPTY}
     *                  when {@code executed == false} or when the drained container was consumable
     *                  and emptied to nothing (e.g. {@code FluidHandlerItemStack.Consumable})
     */
    public record Result(Outcome outcome, int amountMb, boolean executed, ItemStack remainder) {
        public Result {
            remainder = remainder == null ? ItemStack.EMPTY : remainder.copy();
        }

        public boolean accepted() {
            return this.outcome == Outcome.ACCEPTED;
        }
    }

    /**
     * Simulate-only probe. First requests {@code Integer.MAX_VALUE} (never the 1500 mB tank capacity)
     * with the un-targeted {@code drain(int, SIMULATE)}; if that is empty or not water, walks the
     * tanks and targets each tank that holds water with {@code drain(tankFluidWithMaxAmount, SIMULATE)}
     * built from that tank's own fluid and components, accepting the first targeted simulate that
     * returns the same water stack (same fluid and components). Returns {@code null} when the handler
     * has no water or is empty/not a water container. Never calls {@code EXECUTE}.
     */
    @Nullable
    public static Probe probe(@Nullable IFluidHandlerItem handler) {
        if (handler == null || handler.getTanks() <= 0) {
            return null;
        }
        FluidStack simulated = handler.drain(Integer.MAX_VALUE, IFluidHandler.FluidAction.SIMULATE);
        if (simulated != null && !simulated.isEmpty() && simulated.is(Fluids.WATER)) {
            return new Probe(simulated);
        }
        // Multi-tank containers whose un-targeted drain returns another fluid (e.g. lava in tank 0)
        // can still hold water in a later tank: probe each water tank with a targeted simulate.
        for (int tank = 0; tank < handler.getTanks(); tank++) {
            FluidStack inTank = handler.getFluidInTank(tank);
            if (inTank.isEmpty() || !inTank.is(Fluids.WATER)) {
                continue;
            }
            FluidStack targeted = handler.drain(inTank.copyWithAmount(Integer.MAX_VALUE),
                    IFluidHandler.FluidAction.SIMULATE);
            if (targeted != null && !targeted.isEmpty() && targeted.is(Fluids.WATER)
                    && FluidStack.isSameFluidSameComponents(targeted, inTank)) {
                return new Probe(targeted);
            }
        }
        return null;
    }

    /** Purity carried by the {@code Purity} custom-data component of {@code fluid}, or {@link #NO_COMPONENT_PURITY}. */
    public static int componentPurity(@Nullable FluidStack fluid) {
        if (fluid == null || fluid.isEmpty()) {
            return NO_COMPONENT_PURITY;
        }
        CustomData data = fluid.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        return data.getUnsafe().contains("Purity") ? data.getUnsafe().getInt("Purity") : NO_COMPONENT_PURITY;
    }

    /** Strict validation of the simulated water stack against current tank water and purity. */
    public static Outcome evaluate(@Nullable Probe probe, int currentWaterMb, int purity) {
        if (probe == null || probe.simulated().isEmpty() || !probe.simulated().is(Fluids.WATER)) {
            return Outcome.NOT_WATER;
        }
        return switch (SteamerCampfireRules.decideFill(currentWaterMb, probe.amountMb(), purity)) {
            case ACCEPT -> Outcome.ACCEPTED;
            case REJECT_DIRTY -> Outcome.REJECT_DIRTY;
            case REJECT_FULL -> Outcome.REJECT_FULL;
            case REJECT_INSUFFICIENT_SPACE -> Outcome.REJECT_INSUFFICIENT_SPACE;
            case REJECT_NONE -> Outcome.NOT_WATER;
        };
    }

    /** Exact drain assertion: same fluid, same components/purity, same full amount. */
    public static boolean isExactDrain(@Nullable FluidStack drained, @Nullable FluidStack simulated) {
        return drained != null && simulated != null && !drained.isEmpty() && !simulated.isEmpty()
                && FluidStack.isSameFluidSameComponents(drained, simulated) && drained.getAmount() == simulated.getAmount();
    }

    /** Probes once (SIMULATE only) and delegates to {@link #attempt(IFluidHandlerItem, Probe, int, int, boolean)}. */
    public static Result attempt(
            @Nullable IFluidHandlerItem handler, int currentWaterMb, int purity, boolean allowExecute) {
        Probe probe = probe(handler);
        if (probe == null || handler == null) {
            return new Result(Outcome.NOT_WATER, 0, false, ItemStack.EMPTY);
        }
        return attempt(handler, probe, currentWaterMb, purity, allowExecute);
    }

    /**
     * Validates {@code probe} and, only when {@code allowExecute} is true and validation passed,
     * performs the single exact-match {@code EXECUTE} drain via the {@code FluidStack} overload.
     * Rejections and {@code allowExecute=false} never reach {@code drain(..., EXECUTE)}.
     */
    public static Result attempt(
            IFluidHandlerItem handler,
            Probe probe,
            int currentWaterMb,
            int purity,
            boolean allowExecute) {
        Outcome outcome = evaluate(probe, currentWaterMb, purity);
        if (outcome != Outcome.ACCEPTED) {
            return new Result(outcome, probe.amountMb(), false, ItemStack.EMPTY);
        }
        if (!allowExecute) {
            return new Result(Outcome.ACCEPTED, probe.amountMb(), false, ItemStack.EMPTY);
        }
        FluidStack simulated = probe.simulated();
        FluidStack drained = handler.drain(simulated.copy(), IFluidHandler.FluidAction.EXECUTE);
        if (!isExactDrain(drained, simulated)) {
            return new Result(Outcome.DRAIN_MISMATCH, probe.amountMb(), false, ItemStack.EMPTY);
        }
        // Executed successfully: an empty container is valid (consumable containers such as
        // FluidHandlerItemStack.Consumable empty to nothing); success is carried by `executed`.
        ItemStack remainder = handler.getContainer();
        return new Result(Outcome.ACCEPTED, probe.amountMb(), true,
                remainder == null ? ItemStack.EMPTY : remainder);
    }

    private SteamerCampfireGenericFill() {
    }
}