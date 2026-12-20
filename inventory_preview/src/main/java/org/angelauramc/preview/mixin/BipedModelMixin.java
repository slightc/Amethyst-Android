package org.angelauramc.preview.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.angelauramc.preview.InventoryPreview;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.class_572", remap = false)
abstract class BipedModelMixin {
    // Biped and armour models independently use the gliding tick count for head pitch.
    @ModifyExpressionValue(method = "method_17087", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/class_1309;method_6003()I"))
    private int amethyst$previewFlightTicks(int ticks) {
        return ticks > 0 && InventoryPreview.glidingPreview() ? 0 : ticks;
    }
}
