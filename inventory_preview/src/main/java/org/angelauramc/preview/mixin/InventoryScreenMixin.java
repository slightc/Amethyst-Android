package org.angelauramc.preview.mixin;

import org.angelauramc.preview.InventoryPreview;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(targets = "net.minecraft.class_490", remap = false)
abstract class InventoryScreenMixin {
    // Keep the vanilla cursor rotation, lighting and pose stack intact.
    @ModifyArg(method = "method_48472", index = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;runAsFancy(Ljava/lang/Runnable;)V"))
    private static Runnable amethyst$scopePreview(Runnable draw) {
        return InventoryPreview.wrap(draw);
    }
}
