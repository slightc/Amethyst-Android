package org.angelauramc.preview.mixin;

import com.llamalad7.mixinextras.expression.Expression;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.angelauramc.preview.InventoryPreview;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.class_563", remap = false)
abstract class ElytraModelMixin {
    @ModifyExpressionValue(method = "method_17079", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/class_1309;method_6128()Z"))
    private boolean amethyst$foldWings(boolean flying) {
        return flying && !InventoryPreview.glidingPreview();
    }

    // Use the direct model angles instead of writing interpolated angles back to the player.
    @Expression("? instanceof ?")
    @ModifyExpressionValue(method = "method_17079", at = @At("MIXINEXTRAS:EXPRESSION"), allow = 1)
    private boolean amethyst$preserveWingAnimation(boolean clientPlayer) {
        return clientPlayer && !InventoryPreview.glidingPreview();
    }
}
