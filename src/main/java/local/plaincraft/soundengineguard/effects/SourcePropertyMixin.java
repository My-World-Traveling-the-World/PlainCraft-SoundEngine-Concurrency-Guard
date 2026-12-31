package local.plaincraft.soundengineguard.effects;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "org.orecruncher.dsurround.runtime.audio.effects.SourcePropertyFloat", remap = false)
abstract class SourcePropertyMixin {
    @Inject(method = "setValue(F)V", at = @At("HEAD"), cancellable = true)
    private void plaincraft$keepLastValidValue(float value, CallbackInfo ci) {
        if (!Float.isFinite(value)) ci.cancel();
    }
}
