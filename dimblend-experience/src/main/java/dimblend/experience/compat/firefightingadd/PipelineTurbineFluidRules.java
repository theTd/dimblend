package dimblend.experience.compat.firefightingadd;

import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 管道叶轮机（{@code createfirefightingadd:pipeline_turbine}）允许驱动的流体规则（Batch 0101）。
 *
 * <p>核心原则：仅在管道真实输送「水」或「可燃烧引擎燃料」时驱动叶轮机；明确排除高粘度流体
 * （原油、岩浆、巧克力、蜂蜜、流沙、细雪、史莱姆黏液等）与杂质多/非燃料流体（混凝土、染料、
 * 虚空水晶液/液化晶体、经验液、不祥原浆等）。</p>
 *
 * <p>决策页 Q1（{@code turbine_fluid_whitelist}）可通过切换 {@link #POLICY} 即时切换边界口径。</p>
 */
public final class PipelineTurbineFluidRules {

    /** 决策页 Q1 可切换策略。 */
    public enum FluidPolicy {
        /** 默认（Q1 推荐）：水 + 全部可燃引擎燃料（含柴油/生柴/汽油/乙醇/生物乙醇/松节油/植物油/种子油）。 */
        WATER_AND_BURNABLE_FUELS,
        /** 备选 B：仅水 + 轻质精炼燃料（排除植物油/种子油等偏粘植物油脂）。 */
        WATER_AND_LIGHT_REFINED_ONLY,
        /** 备选 C：水 + 全部可燃燃料 + 稀薄清液/推进器氧化剂（茶/果汁/药水/牛奶/氧化剂）。 */
        WATER_FUELS_AND_THIN_LIQUIDS
    }

    /** 当前生效策略（2027-01-01 决策页 Q1 定稿：仅水 + 轻质精炼燃料，排除植物油/种子油）。 */
    public static volatile FluidPolicy POLICY = FluidPolicy.WATER_AND_LIGHT_REFINED_ONLY;

    private static final TagKey<Fluid> TAG_FUEL = fluidTag("c", "fuel");
    private static final TagKey<Fluid> TAG_FUELS = fluidTag("c", "fuels");
    private static final TagKey<Fluid> TAG_DIESEL = fluidTag("c", "diesel");
    private static final TagKey<Fluid> TAG_BIODIESEL = fluidTag("c", "biodiesel");
    private static final TagKey<Fluid> TAG_GASOLINE = fluidTag("c", "gasoline");
    private static final TagKey<Fluid> TAG_ETHANOL = fluidTag("c", "ethanol");
    private static final TagKey<Fluid> TAG_BIOETHANOL = fluidTag("c", "bioethanol");
    private static final TagKey<Fluid> TAG_PLANT_OIL = fluidTag("c", "plantoil");
    private static final TagKey<Fluid> TAG_SEED_OIL = fluidTag("c", "seed_oil");

    /** 无论何种策略都绝对禁止驱动叶轮机的具体流体（不含 flowing_ 前缀，匹配时自动剥离）。 */
    private static final Set<String> HARD_BLOCKED_IDS = Set.of(
            "minecraft:lava",
            "createdieselgenerators:crude_oil",
            "create:chocolate",
            "create:honey",
            "voidscape:voidic_source",
            "voidscape:voidic",
            "fluid:quicksand_fluid",
            "fluid:powder_snow",
            "fluid:slime_fluid",
            "fluid:haunting_fluid",
            "fluid:smoking_fluid",
            "biomesoplenty:blood",
            "biomesoplenty:liquid_null",
            "eternal_starlight:ether",
            "create_dragons_plus:dragon_breath",
            "sophisticatedcore:experience");

    /** 轻质精炼燃料白名单（所有策略均放行）。 */
    private static final Set<String> LIGHT_REFINED_FUEL_IDS = Set.of(
            "createdieselgenerators:diesel",
            "createdieselgenerators:biodiesel",
            "createdieselgenerators:gasoline",
            "createdieselgenerators:ethanol",
            "createaddition:bioethanol",
            "createpropulsion:turpentine");

    /** 偏粘但属于可燃引擎燃料的植物/种子油（Q1 默认与备选 C 放行，备选 B 排除）。 */
    private static final Set<String> ENGINE_PLANT_OIL_IDS = Set.of(
            "createdieselgenerators:plant_oil",
            "createaddition:seed_oil");

    /** 仅备选 C 额外放行的稀薄清液 / 推进器氧化剂。 */
    private static final Set<String> THIN_EXTRA_FLUID_IDS = Set.of(
            "minecraft:milk",
            "create:tea",
            "create:potion",
            "createpropulsion:oxidizer");

    private PipelineTurbineFluidRules() {
    }

    /** 运行期判定某份流体栈是否允许驱动管道叶轮机。 */
    public static boolean isAllowedFluid(@Nullable FluidStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        Fluid fluid = stack.getFluid();
        if (fluid == Fluids.EMPTY) {
            return false;
        }
        ResourceLocation key = BuiltInRegistries.FLUID.getKey(fluid);
        String fluidId = key == null ? "" : key.toString();
        boolean isWater = fluid.isSame(Fluids.WATER) || fluid.isSame(Fluids.FLOWING_WATER)
                || stack.is(FluidTags.WATER);
        boolean isLava = fluid.isSame(Fluids.LAVA) || fluid.isSame(Fluids.FLOWING_LAVA)
                || stack.is(FluidTags.LAVA);
        boolean isRefinedFuelTag = stack.is(TAG_FUEL) || stack.is(TAG_FUELS)
                || stack.is(TAG_DIESEL) || stack.is(TAG_BIODIESEL)
                || stack.is(TAG_GASOLINE) || stack.is(TAG_ETHANOL) || stack.is(TAG_BIOETHANOL);
        boolean isPlantOilTag = stack.is(TAG_PLANT_OIL) || stack.is(TAG_SEED_OIL);
        return isAllowedFluid(fluidId, isWater, isLava, isRefinedFuelTag, isPlantOilTag, POLICY);
    }

    /** 纯函数版本（供独立单测直接覆盖所有边界流体与 Q1 三档策略）。 */
    public static boolean isAllowedFluid(@Nullable String rawFluidId, boolean isWater, boolean isLava,
            boolean isRefinedFuelTag, boolean isPlantOilTag, FluidPolicy policy) {
        if (isLava) {
            return false;
        }
        String normalized = normalizeFluidId(rawFluidId);
        if (isHardBlocked(normalized)) {
            return false;
        }
        if (isWater || "minecraft:water".equals(normalized)) {
            return true;
        }
        if (LIGHT_REFINED_FUEL_IDS.contains(normalized)) {
            return true;
        }
        FluidPolicy effective = policy == null ? FluidPolicy.WATER_AND_LIGHT_REFINED_ONLY : policy;
        if (ENGINE_PLANT_OIL_IDS.contains(normalized) || isPlantOilTag) {
            return effective != FluidPolicy.WATER_AND_LIGHT_REFINED_ONLY;
        }
        if (isRefinedFuelTag) {
            return true;
        }
        if (effective == FluidPolicy.WATER_FUELS_AND_THIN_LIQUIDS) {
            return isThinExtraFluid(normalized);
        }
        return false;
    }

    /** 归一化流动体 ID（剥离 {@code flowing_} 前缀与 {@code _flowing} 后缀）。 */
    static String normalizeFluidId(@Nullable String rawId) {
        if (rawId == null || rawId.isEmpty()) {
            return "";
        }
        int colon = rawId.indexOf(':');
        if (colon < 0) {
            return rawId;
        }
        String ns = rawId.substring(0, colon);
        String path = rawId.substring(colon + 1);
        if (path.startsWith("flowing_")) {
            path = path.substring("flowing_".length());
        } else if (path.endsWith("_flowing")) {
            path = path.substring(0, path.length() - "_flowing".length());
        }
        return ns + ":" + path;
    }

    private static boolean isHardBlocked(String normalized) {
        if (normalized.isEmpty()) {
            return false;
        }
        if (HARD_BLOCKED_IDS.contains(normalized)) {
            return true;
        }
        int colon = normalized.indexOf(':');
        String ns = colon < 0 ? "" : normalized.substring(0, colon);
        String path = colon < 0 ? normalized : normalized.substring(colon + 1);
        if (path.contains("crude_oil") || path.contains("lava")) {
            return true;
        }
        // 混凝土 / 染料 / 液化虚空水晶 / 不祥原浆 / 经验液
        if (path.endsWith("_cement") || path.contains("cement_") || path.contains("concrete")) {
            return true;
        }
        if (path.endsWith("_dye") || path.startsWith("dye_")) {
            return true;
        }
        if (ns.equals("voidscape") && path.contains("voidic")) {
            return true;
        }
        if (ns.equals("creatorsword") && path.contains("ominous")) {
            return true;
        }
        return false;
    }

    private static boolean isThinExtraFluid(String normalized) {
        if (THIN_EXTRA_FLUID_IDS.contains(normalized)) {
            return true;
        }
        int colon = normalized.indexOf(':');
        String ns = colon < 0 ? "" : normalized.substring(0, colon);
        String path = colon < 0 ? normalized : normalized.substring(colon + 1);
        return path.contains("juice") || path.contains("tea") || path.contains("milk")
                || path.contains("potion") || ns.equals("kaleidoscope_tavern");
    }

    private static TagKey<Fluid> fluidTag(String namespace, String path) {
        return TagKey.create(Registries.FLUID, ResourceLocation.fromNamespaceAndPath(namespace, path));
    }
}
