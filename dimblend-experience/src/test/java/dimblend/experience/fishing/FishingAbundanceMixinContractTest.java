package dimblend.experience.fishing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Static Mixin contract for {@code FishingHookAbundanceMixin}.
 *
 * <p>Headless JUnit never applies Mixins, so a wrong {@code @At} descriptor only surfaces as an
 * {@code InvalidInjectionException} (0 matches, {@code require = 1}) when {@code FishingHook} is
 * class-loaded in game. In MC 1.21.1 {@code Vec3} lives in {@code net.minecraft.world.phys}, never
 * {@code net.minecraft.world.entity.math}.</p>
 */
class FishingAbundanceMixinContractTest {

    private static final String MIXIN_RELATIVE_PATH =
            "src/main/java/dimblend/experience/mixin/FishingHookAbundanceMixin.java";
    private static final String VEC3_MULTIPLY_TARGET =
            "Lnet/minecraft/world/phys/Vec3;multiply(DDD)Lnet/minecraft/world/phys/Vec3;";

    @Test
    void landedInWaterInjectTargetsTheRealPhysVec3Descriptor() throws IOException {
        String source = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(MIXIN_RELATIVE_PATH));

        assertTrue(source.contains("target = \"" + VEC3_MULTIPLY_TARGET + "\""),
                "FishingHookAbundanceMixin must target the real net.minecraft.world.phys.Vec3 descriptor: "
                        + VEC3_MULTIPLY_TARGET);
        assertFalse(source.contains("world/entity/math/Vec3"),
                "net.minecraft.world.entity.math.Vec3 does not exist in MC 1.21.1 (0 matches -> hard crash)");
        assertFalse(source.contains("net/minecraft/world/entity/math"),
                "no @At reference may point into the non-existent world.entity.math package");

        int injectStart = source.indexOf("@Inject(");
        assertTrue(injectStart >= 0, "missing @Inject annotation");
        int injectEnd = MixinSourceContractSupport.matching(source, source.indexOf('(', injectStart), '(', ')');
        String annotation = source.substring(injectStart, injectEnd + 1);
        assertTrue(annotation.contains("value = \"INVOKE\""),
                "tick hook must inject on INVOKE: " + annotation);
        assertTrue(annotation.contains("shift = At.Shift.AFTER"),
                "tick hook must run AFTER multiply() carries out FLYING -> BOBBING: " + annotation);
        assertTrue(annotation.contains("require = 1") && annotation.contains("allow = 1"),
                "tick hook must pin the match count: " + annotation);
    }

    @Test
    void everyInjectHandlerDeclaresTrailingCallbackInfo() throws IOException {
        String source = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(MIXIN_RELATIVE_PATH));
        List<String> problems = MixinSourceContractSupport.findInjectCallbackProblems(source);
        assertEquals(List.of(), problems,
                "every @Inject handler must declare a trailing CallbackInfo / CallbackInfoReturnable parameter");
    }

    @Test
    void detectorFlagsMissingCallbackInfoAndAcceptsBothCallbackVariants() {
        String broken = """
                @Mixin(FishingHook.class)
                public abstract class BrokenMixin {
                    @Inject(method = "tick", at = @At("HEAD"), require = 1, allow = 1)
                    private void dimblend$missingCallback(Level level) {
                    }
                }
                """;
        List<String> brokenProblems = MixinSourceContractSupport.findInjectCallbackProblems(
                MixinSourceContractSupport.stripComments(broken));
        assertEquals(1, brokenProblems.size(), "missing CallbackInfo must be reported: " + brokenProblems);
        assertTrue(brokenProblems.get(0).contains("dimblend$missingCallback"), brokenProblems.get(0));

        String fixed = """
                @Mixin(FishingHook.class)
                public abstract class FixedMixin {
                    @Inject(method = "tick", at = @At("HEAD"), require = 1, allow = 1)
                    private void dimblend$withCi(Level level, CallbackInfo ci) {
                    }

                    @Inject(method = "catchingFish", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
                    private void dimblend$withCir(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
                    }

                    @Inject(method = "x", at = @At("HEAD"), require = 1, allow = 1)
                    private void dimblend$withShare(Level level, CallbackInfoReturnable<Boolean> cir,
                            @Share("dimblend$pending") LocalIntRef pending) {
                    }
                }
                """;
        assertEquals(List.of(), MixinSourceContractSupport.findInjectCallbackProblems(
                        MixinSourceContractSupport.stripComments(fixed)),
                "CallbackInfo, CallbackInfoReturnable and MixinExtras @Share trailing sugar must all pass");
    }
}