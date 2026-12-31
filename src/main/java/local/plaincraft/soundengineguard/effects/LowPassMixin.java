package local.plaincraft.soundengineguard.effects;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "org.orecruncher.dsurround.runtime.audio.effects.LowPassData", remap = false)
abstract class LowPassMixin {
    @ModifyVariable(method = "clamp(F)F", at = @At("HEAD"), argsOnly = true)
    private static float plaincraft$finiteGain(float gain) {
        // 无效增益按原声直通，避免把 NaN 提交给 OpenAL。
        return Float.isFinite(gain) ? gain : 1.0f;
    }
}
