package local.plaincraft.soundengineguard.mixin;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.stream.Stream;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;

/**
 * SoundEngine 并发安全护栏。
 *
 * <h2>背景</h2>
 * 玩家（1.6.2 整合包 + {@code sound_physics_perfected 1.17.0-alpha}）游玩约 3 分钟后客户端崩溃：
 * <pre>
 * java.util.ConcurrentModificationException
 *   at java.util.ArrayList$Itr.checkForComodification(ArrayList.java:1096)
 *   at java.util.ArrayList$Itr.next(ArrayList.java:1050)
 *   at net.minecraft.client.sounds.SoundEngine.tickNonPaused(SoundEngine.java:259)
 *   at net.minecraft.client.sounds.SoundEngine.tick(SoundEngine.java:247)
 *   at net.minecraft.client.sounds.SoundManager.tick(SoundManager.java:283)
 *   at net.minecraft.client.Minecraft.tick(Minecraft.java:1966)
 * </pre>
 * 崩溃前日志刷了 <b>1953 次</b>
 * {@code "Error in player bouncing ray entity detection: Cannot read field \"next\" because \"this.next\" is null"}
 * —— 该文本出自 {@code com.redsmods.sound_physics_perfected.RaycastingHelper} 的 catch 块
 * （已在本机 jar 内定位到字符串），说明子模组的射线逻辑在崩溃前已长时间异常。
 *
 * <h2>根因（对 {@code SoundEngine} 全量字节码核对得出）</h2>
 * 原版 {@code SoundEngine} 假定**所有公有入口只在客户端主线程（渲染线程）调用**，
 * 因此内部集合全部用非并发实现：
 * <pre>
 *   instanceToChannel    = Maps.newHashMap()          // ordinal 0
 *   tickingSounds        = Lists.newArrayList()       // ordinal 0
 *   queuedSounds         = Maps.newHashMap()          // ordinal 1
 *   soundDeleteTime      = Maps.newHashMap()          // ordinal 2
 *   listeners            = Lists.newArrayList()       // ordinal 1
 *   queuedTickableSounds = Lists.newArrayList()       // ordinal 2
 *   preloadQueue         = Lists.newArrayList()       // ordinal 3
 * </pre>
 *
 * <p>而 {@code play(SoundInstance)} 一次会写 <b>五个</b>集合：
 * {@code soundDeleteTime.put}(off 450) → {@code instanceToChannel.put}(off 471) →
 * {@code instanceBySource.put}(off 484) → {@code queuedSounds.put} →
 * {@code tickingSounds.add}(off 587)。</p>
 *
 * <p>同时 {@code tickNonPaused()} 会遍历其中四个：
 * {@code queuedTickableSounds.stream()}(off 14)+{@code clear()}(off 44)、
 * {@code tickingSounds.iterator()}(off 53)、
 * {@code instanceToChannel.entrySet().iterator()}(off 202，含 {@code Iterator.remove()} off 281)、
 * {@code queuedSounds.entrySet().iterator()}(off 448，含 {@code Iterator.remove()} off 528，
 * 且循环体内还会回调 {@code play()} off 524)。</p>
 *
 * <p>Sound Physics Perfected 用
 * {@code CompletableFuture.runAsync(..., soundProcessingExecutor)} 在**自己的工作线程**
 * 播放处理后的声音（其 {@code RaycastingHelper} 持有 {@code ExecutorService raycastExecutor}
 * 与 {@code soundProcessingExecutor}），于是从非主线程调用 {@code play()}，
 * 与渲染线程的 {@code tickNonPaused()} 并发 → 破坏 {@code ArrayList} 的 modCount → 崩溃。</p>
 *
 * <h2>修法（两层）</h2>
 * <ol>
 *   <li><b>主修：把公有入口编组回客户端主线程。</b>
 *       在 {@code play / stop / stopAll / queueTickingSound / requestPreload /
 *       updateCategoryVolume / playDelayed} 的 HEAD 判断线程，若非主线程则
 *       {@code Minecraft.execute()} 排队后 cancel。这从根上恢复原版的前提
 *       「这些方法只在主线程跑」，一次覆盖全部 7 个集合的读写竞争。</li>
 *   <li><b>兜底：纯读遍历改快照。</b>
 *       {@code tickingSounds.iterator()} 与 {@code queuedTickableSounds.stream()}
 *       这两个位置**没有** {@code Iterator.remove()}（已核对：类内三处
 *       {@code Iterator.remove()} 全部属于上面两个 {@code entrySet()} 迭代器），
 *       因此可安全改为基于 {@code new ArrayList<>(list)} 的遍历。即使将来还有别的
 *       模组绕过第 1 层直接改集合，也不会再抛 CME。</li>
 * </ol>
 *
 * <p><b>为什么不对 {@code instanceToChannel}/{@code queuedSounds} 也做快照：</b>
 * 它们的循环体调用 {@code Iterator.remove()}，删除必须回写原 Map，快照会导致
 * 「已播完的声音永远留在队列里」的行为差异。第 1 层已让写入只发生在主线程，
 * 故无需改动。</p>
 *
 * <p><b>为什么不用 {@code CopyOnWriteArrayList} 替换集合类型：</b>
 * 构造器里 4 次 {@code Lists.newArrayList()} 与 3 次 {@code Maps.newHashMap()} 交错，
 * {@code @Redirect} 只能按 ordinal 区分，可读性与稳健性都差；且
 * {@code @Redirect} 返回类型必须与原调用兼容。编组方案改动面更小、语义更贴近原版。</p>
 *
 * <h2>兼容性</h2>
 * 主线程调用时行为<b>完全不变</b>（{@code isSameThread()} 为真直接放行，零额外开销）。
 * 仅在子模组跨线程调用时引入「延后到下一个客户端 tick 执行」的差异 ——
 * 对声音播放而言这最多是一个 tick（约 50ms）的延迟，远优于崩溃。
 */
@Mixin(SoundEngine.class)
public abstract class SoundEngineConcurrencyMixin {

    /** 取客户端实例；启动早期可能为 null。 */
    private static Minecraft plaincraft$client() {
        try {
            return Minecraft.getInstance();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * 判断是否需要把本次调用编组到主线程。返回 true 表示「已排队，调用方应 cancel」。
     *
     * <p>用 {@code execute()}（非阻塞入队）而不是 {@code executeBlocking()}：
     * 后者会让工作线程等待主线程，一旦主线程正等待该工作线程的结果就会死锁。</p>
     */
    private static boolean plaincraft$marshal(Runnable task) {
        Minecraft client = plaincraft$client();
        if (client == null) {
            // 客户端还没起来：无从编组，保持原语义直接执行。
            return false;
        }
        if (client.isSameThread()) {
            return false;
        }
        try {
            client.execute(task);
            return true;
        } catch (Throwable ignored) {
            // 入队失败（如队列拒绝）：退化为原语义，至少不吞掉调用。
            return false;
        }
    }

    // ==================== 第 1 层：公有入口编组 ====================

    // 动态环绕在默认顺序（1000）直接丢弃异步音效。先把请求转交客户端，再让它按正常流程处理。
    @Inject(method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)V",
            at = @At("HEAD"), cancellable = true, order = 900)
    private void plaincraft$marshalPlay(SoundInstance instance, CallbackInfo ci) {
        SoundEngine self = (SoundEngine) (Object) this;
        if (plaincraft$marshal(() -> self.play(instance))) {
            ci.cancel();
        }
    }

    @Inject(method = "playDelayed(Lnet/minecraft/client/resources/sounds/SoundInstance;I)V",
            at = @At("HEAD"), cancellable = true)
    private void plaincraft$marshalPlayDelayed(SoundInstance instance, int delay, CallbackInfo ci) {
        SoundEngine self = (SoundEngine) (Object) this;
        if (plaincraft$marshal(() -> self.playDelayed(instance, delay))) {
            ci.cancel();
        }
    }

    @Inject(method = "stop(Lnet/minecraft/client/resources/sounds/SoundInstance;)V",
            at = @At("HEAD"), cancellable = true)
    private void plaincraft$marshalStop(SoundInstance instance, CallbackInfo ci) {
        SoundEngine self = (SoundEngine) (Object) this;
        if (plaincraft$marshal(() -> self.stop(instance))) {
            ci.cancel();
        }
    }

    @Inject(method = "stop(Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/sounds/SoundSource;)V",
            at = @At("HEAD"), cancellable = true)
    private void plaincraft$marshalStopByEvent(ResourceLocation location, SoundSource source, CallbackInfo ci) {
        SoundEngine self = (SoundEngine) (Object) this;
        if (plaincraft$marshal(() -> self.stop(location, source))) {
            ci.cancel();
        }
    }

    @Inject(method = "stopAll()V", at = @At("HEAD"), cancellable = true)
    private void plaincraft$marshalStopAll(CallbackInfo ci) {
        SoundEngine self = (SoundEngine) (Object) this;
        if (plaincraft$marshal(self::stopAll)) {
            ci.cancel();
        }
    }

    @Inject(method = "queueTickingSound(Lnet/minecraft/client/resources/sounds/TickableSoundInstance;)V",
            at = @At("HEAD"), cancellable = true)
    private void plaincraft$marshalQueueTickingSound(TickableSoundInstance sound, CallbackInfo ci) {
        SoundEngine self = (SoundEngine) (Object) this;
        if (plaincraft$marshal(() -> self.queueTickingSound(sound))) {
            ci.cancel();
        }
    }

    @Inject(method = "updateCategoryVolume(Lnet/minecraft/sounds/SoundSource;F)V",
            at = @At("HEAD"), cancellable = true)
    private void plaincraft$marshalUpdateCategoryVolume(SoundSource source, float volume, CallbackInfo ci) {
        SoundEngine self = (SoundEngine) (Object) this;
        if (plaincraft$marshal(() -> self.updateCategoryVolume(source, volume))) {
            ci.cancel();
        }
    }

    // requestPreload 的入参类型是 net.minecraft.client.resources.sounds.Sound（与 SoundInstance 不同）
    @Inject(method = "requestPreload(Lnet/minecraft/client/resources/sounds/Sound;)V",
            at = @At("HEAD"), cancellable = true)
    private void plaincraft$marshalRequestPreload(net.minecraft.client.resources.sounds.Sound sound,
                                                  CallbackInfo ci) {
        SoundEngine self = (SoundEngine) (Object) this;
        if (plaincraft$marshal(() -> self.requestPreload(sound))) {
            ci.cancel();
        }
    }

    // ==================== 第 2 层：纯读遍历快照（兜底） ====================

    /**
     * {@code tickNonPaused()} 里 offset 53 的 {@code tickingSounds.iterator()}（即崩溃点）。
     *
     * <p>{@code ordinal = 0} 成立：已全量核对，该方法内只有这一处
     * {@code List.iterator()}；后面两个迭代器分别来自
     * {@code instanceToChannel.entrySet()} 与 {@code queuedSounds.entrySet()}，
     * 目标描述符是 {@code Set.iterator()}，不会误匹配。</p>
     *
     * <p>快照安全：{@code tickingSounds} 上没有任何 {@code Iterator.remove()}
     * （循环内对它的删除是 off 425 的 {@code List.remove(Object)}，作用于原集合）。</p>
     */
    @Redirect(
            method = "tickNonPaused()V",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/List;iterator()Ljava/util/Iterator;",
                    ordinal = 0
            )
    )
    private Iterator<?> plaincraft$snapshotIterator(List<?> list) {
        return new ArrayList<>(list).iterator();
    }

    /**
     * {@code tickNonPaused()} 里 offset 14 的 {@code queuedTickableSounds.stream()}。
     *
     * <p>紧随其后 off 44 的 {@code clear()} 作用于原集合，不受快照影响。
     * {@code ordinal = 0} 成立：该方法内只有这一处 {@code List.stream()}。</p>
     */
    @Redirect(
            method = "tickNonPaused()V",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/List;stream()Ljava/util/stream/Stream;",
                    ordinal = 0
            )
    )
    private Stream<?> plaincraft$snapshotStream(List<?> list) {
        return new ArrayList<>(list).stream();
    }
}
