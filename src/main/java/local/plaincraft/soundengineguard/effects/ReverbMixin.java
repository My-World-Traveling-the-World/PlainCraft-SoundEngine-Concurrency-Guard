package local.plaincraft.soundengineguard.effects;

import local.plaincraft.soundengineguard.EffectOwner;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.redsmods.sound_physics_perfected.OpenALEffectsHandler", remap = false)
abstract class ReverbMixin {
    @Shadow private int auxFXSlot;
    @Shadow private int reverbEffect;
    @Shadow private int muffleFilter;
    @Shadow private int sendFilter;
    @Shadow private int directBlockFilter;
    @Shadow public boolean efxInitialized;
    @Unique private long plaincraft$context;

    @Unique
    private void plaincraft$forgetHandles() {
        efxInitialized = false;
        auxFXSlot = reverbEffect = muffleFilter = sendFilter = directBlockFilter = 0;
    }

    @Inject(method = "initializeReverb(JJ)V", at = @At("HEAD"))
    private void plaincraft$newContext(long context, long device, CallbackInfo ci) {
        // 无参游戏入口已清理当前资源。语音入口由 CreateOpenALContextEvent 直接调用，
        // 上次进档的资源随旧上下文销毁，旧编号在新上下文里可能已分配给别的模组。
        if (efxInitialized) plaincraft$forgetHandles();
        plaincraft$context = context;
    }

    @Inject(method = "cleanupEFXResources()V", at = @At("HEAD"), cancellable = true)
    private void plaincraft$cleanup(CallbackInfo ci) {
        if (efxInitialized && plaincraft$context != ALC10.alcGetCurrentContext()) {
            plaincraft$forgetHandles();
            ci.cancel();
        }
    }

    @Inject(method = {"applyReverbToSource", "applyLegacyReverbToSource", "applyInitalLegacyReverbToSource"},
            at = @At("HEAD"), cancellable = true)
    private void plaincraft$reverb(int source, CallbackInfo ci) {
        if (EffectOwner.handlesReverb(plaincraft$context) || !plaincraft$validSource(source)) ci.cancel();
    }

    @Inject(method = "applyMuffleToSource", at = @At("HEAD"), cancellable = true)
    private void plaincraft$muffle(int source, float strength, CallbackInfo ci) {
        if (!Float.isFinite(strength) || !plaincraft$validSource(source)) ci.cancel();
    }

    @Unique
    private boolean plaincraft$validSource(int source) {
        return efxInitialized && source > 0 && plaincraft$context != 0
                && plaincraft$context == ALC10.alcGetCurrentContext() && AL10.alIsSource(source);
    }

    @ModifyVariable(method = "clamp(FFF)F", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static float plaincraft$finite(float value) {
        // 原函数仍负责按每个混响参数的合法区间取值。
        return Float.isFinite(value) ? value : 0.0f;
    }
}
