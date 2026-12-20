package org.angelauramc.preview.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.angelauramc.preview.InventoryPreview;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.class_1007", remap = false)
abstract class PlayerRendererMixin {
    // Skip velocity-dependent pitch and banking only for the inventory avatar.
    @ModifyExpressionValue(method = "method_4212", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/class_742;method_6128()Z"))
    private boolean amethyst$standUpright(boolean flying) {
        return InventoryPreview.showFlight(flying);
    }
}
