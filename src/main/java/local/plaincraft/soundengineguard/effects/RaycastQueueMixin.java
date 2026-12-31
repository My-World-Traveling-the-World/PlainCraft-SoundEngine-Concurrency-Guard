package local.plaincraft.soundengineguard.effects;

import java.util.ArrayList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "com.redsmods.sound_physics_perfected.RaycastingHelper", remap = false)
abstract class RaycastQueueMixin {
    // 每条射线的异步任务可能写入同一刻的 ArrayList。消费端已用这个列表作锁。
    @Redirect(method = "queueSound", at = @At(value = "INVOKE",
            target = "Ljava/util/ArrayList;add(Ljava/lang/Object;)Z"))
    private static boolean plaincraft$enqueue(ArrayList<Object> batch, Object sound) {
        synchronized (batch) {
            return batch.add(sound);
        }
    }
}
