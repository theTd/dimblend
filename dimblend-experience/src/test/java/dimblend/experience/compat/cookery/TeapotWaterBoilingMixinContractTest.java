package dimblend.experience.compat.cookery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Static Mixin contract for {@code TeapotBlockEntityWaterBoilingMixin}.
 *
 * <p>Headless JUnit never applies Mixins, so these checks lock down two load-time/runtime
 * failure modes:</p>
 * <ol>
 *   <li>Both {@code tick(Level)} {@code @Inject} handlers must declare a trailing {@code CallbackInfo}
 *       parameter (otherwise Sponge Mixin throws {@code InvalidInjectionException} on first load of
 *       {@code TeapotBlockEntity} when Kaleidoscope Cookery is installed).</li>
 *   <li>Both {@code tick} handlers must start with {@code if (level == null || level.isClientSide) return;}
 *       so the client ticker (KC runs {@code tick} on both sides) never mutates state or calls
 *       {@code dimblend$refreshState()}.</li>
 * </ol>
 */
class TeapotWaterBoilingMixinContractTest {

    private static final String MIXIN_RELATIVE_PATH =
            "src/main/java/dimblend/experience/mixin/compat/cookery/TeapotBlockEntityWaterBoilingMixin.java";

    @Test
    void everyInjectHandlerDeclaresTrailingCallbackInfo() throws IOException {
        String source = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(MIXIN_RELATIVE_PATH));
        List<String> problems = MixinSourceContractSupport.findInjectCallbackProblems(source);
        assertEquals(List.of(), problems,
                "every @Inject handler must declare a trailing CallbackInfo / CallbackInfoReturnable parameter");
    }

    @Test
    void bothTickCallbacksGuardClientSideBeforeTouchingState() throws IOException {
        String source = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(MIXIN_RELATIVE_PATH));

        for (String method : List.of("dimblend$tickPlainWaterBoiling", "dimblend$finishPlainWaterBoiling")) {
            String body = methodBody(source, method);
            String compact = body.replaceAll("\\s+", " ");
            assertTrue(compact.contains("if (level == null || level.isClientSide) { return; }"),
                    method + " must open with the null/client-side guard: " + compact);
            assertTrue(hasLeadingClientSideGuard(source, method),
                    method + " must check level.isClientSide before mutating state or calling refreshState: "
                            + compact);
            assertTrue(source.contains(method + "(Level level, CallbackInfo ci)"),
                    method + " must take a trailing CallbackInfo ci parameter");
        }
    }

    @Test
    void clientSideGuardDetectorRejectsUnguardedTickCallback() {
        String unguarded = """
                @Mixin(value = TeapotBlockEntity.class, remap = false)
                public abstract class Unguarded {
                    @Inject(method = "tick(Lnet/minecraft/world/level/Level;)V", at = @At("HEAD"), require = 1, allow = 1)
                    private void dimblend$tickPlainWaterBoiling(Level level, CallbackInfo ci) {
                        this.status = 1;
                        this.dimblend$refreshState();
                    }
                }
                """;
        assertFalse(hasLeadingClientSideGuard(unguarded, "dimblend$tickPlainWaterBoiling"),
                "an unguarded tick callback must be flagged");
        String guarded = """
                @Mixin(value = TeapotBlockEntity.class, remap = false)
                public abstract class Guarded {
                    @Inject(method = "tick(Lnet/minecraft/world/level/Level;)V", at = @At("HEAD"), require = 1, allow = 1)
                    private void dimblend$tickPlainWaterBoiling(Level level, CallbackInfo ci) {
                        if (level == null || level.isClientSide) {
                            return;
                        }
                        this.status = 1;
                    }
                }
                """;
        assertTrue(hasLeadingClientSideGuard(guarded, "dimblend$tickPlainWaterBoiling"),
                "the guarded form must pass");
    }

    @Test
    void unusedProcessingEffectsShadowIsGone() throws IOException {
        String source = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(MIXIN_RELATIVE_PATH));
        assertFalse(source.contains("onProcessingEffects"),
                "unused @Shadow onProcessingEffects(Level) should stay removed");
    }

    private static boolean hasLeadingClientSideGuard(String source, String methodName) {
        String body = methodBody(source, methodName);
        String compact = body.replaceAll("\\s+", " ");
        int guardIndex = compact.indexOf("if (level == null || level.isClientSide)");
        if (guardIndex < 0) {
            return false;
        }
        int firstBrace = compact.indexOf('{');
        if (firstBrace < 0 || compact.substring(firstBrace + 1, guardIndex).contains(";")) {
            return false;
        }
        int firstMutation = firstMutationIndex(compact);
        return firstMutation < 0 || guardIndex < firstMutation;
    }

    private static int firstMutationIndex(String compact) {
        int earliest = -1;
        for (String marker : List.of("this.dimblend$refreshState()", "this.status =", "this.currentTick =",
                "this.dimblend$boilingWater =", "this.dimblend$waterBoiled =")) {
            int idx = compact.indexOf(marker);
            if (idx >= 0 && (earliest < 0 || idx < earliest)) {
                earliest = idx;
            }
        }
        return earliest;
    }

    private static String methodBody(String code, String methodName) {
        int nameIdx = code.indexOf(methodName + "(");
        assertTrue(nameIdx >= 0, "missing method: " + methodName);
        int open = code.indexOf('{', nameIdx);
        assertTrue(open >= 0, "missing method body: " + methodName);
        int close = MixinSourceContractSupport.matching(code, open, '{', '}');
        return code.substring(open, close + 1);
    }
}