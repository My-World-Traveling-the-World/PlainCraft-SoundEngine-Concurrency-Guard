package local.plaincraft.soundengineguard.effects;

import local.plaincraft.soundengineguard.EffectOwner;
import org.lwjgl.openal.ALC10;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "org.orecruncher.dsurround.runtime.audio.EnhancedSoundProcessor", remap = false)
abstract class EnhancedAudioMixin {
    @Inject(method = "initialize(I)V", at = @At("RETURN"))
    private static void plaincraft$started(int sends, CallbackInfo ci) {
        EffectOwner.setGameReverb(sends > 0 ? ALC10.alcGetCurrentContext() : 0);
    }

    @Inject(method = "deinitialize()V", at = @At("HEAD"))
    private static void plaincraft$stopped(CallbackInfo ci) {
        EffectOwner.setGameReverb(0);
    }
}
