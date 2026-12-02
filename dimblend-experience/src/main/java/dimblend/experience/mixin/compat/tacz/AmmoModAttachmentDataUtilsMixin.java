package dimblend.experience.mixin.compat.tacz;

import java.util.List;
import java.util.function.Consumer;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.experience.compat.gunsmith.GunsmithAccess;
import dimblend.experience.compat.tacz.ammomod.AmmoModAccess;
import dimblend.experience.compat.tacz.ammomod.AmmoModRules;
import dimblend.experience.compat.tacz.ammomod.AmmoModStorage;

@Pseudo
@Mixin(targets = "com.tacz.guns.util.AttachmentDataUtils", remap = false)
public abstract class AmmoModAttachmentDataUtilsMixin {

    private static final String GUN_DATA = "Lcom/tacz/guns/resource/pojo/data/gun/GunData;";
    private static final String STACK = "Lnet/minecraft/world/item/ItemStack;";
    private static final String ALL_DATA = "getAllAttachmentData(" + STACK + GUN_DATA + "Ljava/util/function/Consumer;)V";
    private static final String WEIGHT = "getWightWithAttachment(" + STACK + GUN_DATA + ")D";
    private static final String MODIFIERS = "getModifiers(" + STACK + GUN_DATA + "Ljava/lang/String;)Ljava/util/List;";
    private static final String BOOLEAN = "calcBooleanValue(" + STACK + GUN_DATA
            + "Ljava/lang/String;Ljava/lang/Class;Lcom/tacz/guns/util/AttachmentDataUtils$BooleanResolver;)Z";

    // Each descriptor has exactly one enum lookup. Append the effective ammo mod separately.
    @WrapOperation(method = {ALL_DATA, WEIGHT, MODIFIERS, BOOLEAN},
            at = @At(value = "INVOKE", target = "Lcom/tacz/guns/api/item/IGun;getAttachmentId("
                    + STACK + "Lcom/tacz/guns/api/item/attachment/AttachmentType;)Lnet/minecraft/resources/ResourceLocation;"),
            require = 4, allow = 4)
    private static ResourceLocation dimblend$skipLegacyEnumContribution(@Coerce Object gun,
            ItemStack stack, @Coerce Object type, Operation<ResourceLocation> original) {
        ResourceLocation id = original.call(gun, stack, type);
        if (GunsmithAccess.isExtendedMag(type) && id != null
                && AmmoModRules.shouldHideFromMagSlot(id.toString())) {
            return ResourceLocation.fromNamespaceAndPath("tacz", "empty");
        }
        return id;
    }

    @Inject(method = ALL_DATA, at = @At("TAIL"), require = 1, allow = 1)
    private static void dimblend$appendAmmoModData(
            ItemStack gunItem, @Coerce Object gunData, Consumer<Object> consumer, CallbackInfo ci) {
        Object attachmentData = dimblend$extraAttachmentData(gunItem, gunData);
        if (attachmentData != null) {
            consumer.accept(attachmentData);
        }
    }

    @Inject(method = WEIGHT, at = @At(value = "INVOKE",
            target = "Lcom/tacz/guns/resource/modifier/AttachmentPropertyManager;eval(Ljava/util/List;D)D"),
            require = 1, allow = 1)
    private static void dimblend$appendAmmoModWeight(ItemStack gunItem, @Coerce Object gunData,
            CallbackInfoReturnable<Double> cir, @Local List<Object> modifiers) {
        Object modifier = AmmoModAccess.weightModifier(dimblend$extraAttachmentData(gunItem, gunData));
        if (modifier != null) {
            modifiers.add(modifier);
        }
    }

    @Inject(method = MODIFIERS, at = @At("TAIL"), require = 1, allow = 1)
    @SuppressWarnings("unchecked")
    private static void dimblend$appendAmmoModModifiers(
            ItemStack gunItem, @Coerce Object gunData, String id, CallbackInfoReturnable<List<?>> cir) {
        Object attachmentData = dimblend$extraAttachmentData(gunItem, gunData);
        if (attachmentData == null) {
            return;
        }
        Object modifier = AmmoModAccess.modifierFor(attachmentData, id);
        if (modifier != null) {
            ((List<Object>) cir.getReturnValue()).add(modifier);
        }
    }

    @Inject(method = BOOLEAN, at = @At("TAIL"),
            cancellable = true, require = 1, allow = 1)
    private static void dimblend$appendAmmoModBoolean(
            ItemStack gunItem, @Coerce Object gunData, String id, Class<?> clazz,
            @Coerce Object resolver, CallbackInfoReturnable<Boolean> cir) {
        Object attachmentData = dimblend$extraAttachmentData(gunItem, gunData);
        if (attachmentData != null && AmmoModAccess.booleanModifier(attachmentData, id, clazz, resolver)) {
            cir.setReturnValue(true);
        }
    }

    /** 弹种不提供任何弹药容量等级：旧键里是弹种时一律 0，真扩容弹匣照旧。 */
    @Inject(method = "getMagExtendLevel(" + STACK + GUN_DATA + ")I", at = @At("HEAD"),
            cancellable = true, require = 1, allow = 1)
    private static void dimblend$zeroAmmoModMagLevel(
            ItemStack gunItem, @Coerce Object gunData, CallbackInfoReturnable<Integer> cir) {
        if (AmmoModRules.shouldHideFromMagSlot(AmmoModStorage.legacyIdString(gunItem))) {
            cir.setReturnValue(0);
        }
    }

    private static Object dimblend$extraAttachmentData(ItemStack gunItem, Object gunData) {
        String extraId = AmmoModRules.extraSlotIdFor(AmmoModStorage.independentIdString(gunItem),
                AmmoModStorage.legacyIdString(gunItem));
        if (extraId == null) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(extraId);
        return id == null ? null : AmmoModAccess.attachmentData(id, gunData);
    }
}
