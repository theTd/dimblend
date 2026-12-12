package dimblend.compat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.TestSourceTree;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * 磐石那批改动里唯一没法纯逻辑单测的两块：灌注器“只标记不伤害”的反射桥，以及 Defuser 的全服
 * 玩家净化 mixin。单测不应用 mixin、也起不了 ServerLevel，所以这里按仓库既有做法钉源码契约：
 * 注入口令（require/allow、目标描述符）、门控登记，以及 helper 不在 mixin 包内。
 */
class VoidscapeDefuserContractTest {
    private static final String DEFUSER_MIXIN = "voidscape.DefuserBlockEntityMixin";
    private static final String DEFUSER_TARGET =
            "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;";

    @Test
    void defuserMixinIsRegisteredInTheCommonArray() throws Exception {
        String json = Files.readString(
                TestSourceTree.mainFile("resources/dimblend.mixins.json"), StandardCharsets.UTF_8);
        assertTrue(json.contains("\"" + DEFUSER_MIXIN + "\""), DEFUSER_MIXIN);
        assertTrue(
                json.indexOf("\"" + DEFUSER_MIXIN + "\"") < json.indexOf("\"client\""),
                "DefuserBlockEntityMixin must stay in the common array");
        assertTrue(
                json.contains("\"plugin\": \"dimblend.mixin.DimBlendMixinPlugin\""),
                "dimblend.mixins.json must run through DimBlendMixinPlugin");
    }

    /**
     * Voidscape 是 required 依赖，所以其它 voidscape mixin 不用门控；这个新的按类存在性门控，
     * 防止 Voidscape 升级搬走 DefuserBlockEntity 时整个启动直接炸掉。
     */
    @Test
    void mixinPluginGatesTheDefuserByClassPresence() throws Exception {
        String plugin = Files.readString(
                TestSourceTree.mainFile("java/dimblend/mixin/DimBlendMixinPlugin.java"), StandardCharsets.UTF_8);
        assertTrue(plugin.contains("getModFileById(\"voidscape\")"), "must check the Voidscape mod file");
        assertTrue(
                plugin.contains("tamaized/voidscape/block/entity/DefuserBlockEntity.class"),
                "must probe the block entity class resource instead of Class.forName");
        assertFalse(plugin.contains("Class.forName("), "mixin config phase must not define mod classes");
        assertTrue(plugin.contains("DEFUSER_MIXIN"), "must special-case the defuser mixin");
    }

    /** 只有一个 getEntities 调用点，redirect 它才能完整复用原版 32 格循环（次数、进度、粒子）。 */
    @Test
    void defuserMixinRedirectsTheSingleDefuseScan() throws Exception {
        String mixin = Files.readString(
                TestSourceTree.mainFile("java/dimblend/mixin/voidscape/DefuserBlockEntityMixin.java"),
                StandardCharsets.UTF_8);
        assertTrue(mixin.contains(DEFUSER_TARGET), "must pin the exact getEntities descriptor");
        assertTrue(mixin.contains("@Redirect"), "the defuse scan must be redirected, not re-implemented");
        assertTrue(mixin.contains("require = 1"), "injection count must be pinned");
        assertTrue(mixin.contains("allow = 1"), "injection count must be pinned");
        assertTrue(mixin.contains("remap = false"), "Voidscape classes are not remapped");
    }

    @Test
    void globalDefuserHelperStaysOutsideTheMixinPackage() throws Exception {
        Path helper = TestSourceTree.mainFile("java/dimblend/compat/voidscape/VoidscapeGlobalDefuser.java");
        assertTrue(Files.exists(helper), "helper must live in a normal package, not dimblend.mixin");
        String source = Files.readString(helper, StandardCharsets.UTF_8);
        assertTrue(source.contains("withAllOnlinePlayers"), "mixin entry point");
        assertTrue(source.contains("getPlayerCount() == 0"), "empty servers must keep the plain scan");
    }

    /** 远程亡灵不再灌注：不许再碰 Insanity 的 addInfusion/setInfusion 或它的伤害来源。 */
    @Test
    void remoteUndeadAreMarkedButNeverInfused() throws Exception {
        String helper = Files.readString(
                TestSourceTree.mainFile("java/dimblend/compat/VoidscapeUndeadInfusion.java"),
                StandardCharsets.UTF_8);
        assertFalse(helper.contains("addInfusion"), "remote infusion must be gone");
        assertFalse(helper.contains("setInfusion"), "the 590 clamp existed only for infusion");
        assertFalse(helper.contains("ParticleTypeSpellCloud"), "no infusion particles left to send");
        assertTrue(helper.contains("putBoolean(MARK, true)"), "marking is the whole effect");
        assertTrue(helper.contains("onLivingDrops"), "the 10% essence drop hook stays");
    }
}
