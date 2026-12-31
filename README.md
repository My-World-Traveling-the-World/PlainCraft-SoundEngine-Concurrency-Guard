<div align="center">

# PlainCraft SoundEngine Concurrency Guard

**客户端音频引擎线程编组与快照遍历防崩护栏（Minecraft 1.21.1 · Fabric）**

![Minecraft 1.21.1](https://img.shields.io/badge/Minecraft-1.21.1-62B47A?style=flat-square)
![Fabric Loader](https://img.shields.io/badge/Loader-Fabric-DBD0B4?style=flat-square)
![Environment Client](https://img.shields.io/badge/Environment-Client-5B9BD5?style=flat-square)
![Java 21+](https://img.shields.io/badge/Java-21%2B-ED8B00?style=flat-square)
![License 未声明](https://img.shields.io/badge/License-%E6%9C%AA%E5%A3%B0%E6%98%8E-lightgrey?style=flat-square)
[![GitHub Stars](https://img.shields.io/github/stars/My-World-Traveling-the-World/PlainCraft-SoundEngine-Concurrency-Guard?style=flat-square)](https://github.com/My-World-Traveling-the-World/PlainCraft-SoundEngine-Concurrency-Guard/stargazers)
[![GitHub Issues](https://img.shields.io/github/issues/My-World-Traveling-the-World/PlainCraft-SoundEngine-Concurrency-Guard?style=flat-square)](https://github.com/My-World-Traveling-the-World/PlainCraft-SoundEngine-Concurrency-Guard/issues)

</div>

## 解决的问题

与动态环绕同时启用时，`play` 的 `HEAD` 注入顺序取 900。RuOK 等工作线程提交的播放请求先转交客户端线程，随后由动态环绕按正常流程处理。客户端线程直接播放。

解决 **Sound Physics Perfected**（如 `1.17.0-alpha`）等音频模组在后台工作线程异步调用 `SoundEngine.play()` 时，与渲染/客户端主线程的 `SoundEngine.tickNonPaused()` 并发读写非线程安全集合（如 `ArrayList` 类型的 `tickingSounds` 与 `queuedTickableSounds`）导致的 `ConcurrentModificationException` 客户端崩溃问题。

## 目标模组与运行端

| 项 | 值 |
| --- | --- |
| 模组 ID | `plaincraft_soundengine_concurrency_guard` |
| 当前版本 | `0.1.1-soundengine-concurrency-guard` |
| 目标范围 | 原版 `net.minecraft.client.sounds.SoundEngine`（针对跨线程调用声音播放的模组，如 `sound_physics_perfected`） |
| 运行端（`environment`） | `client`（仅客户端） |
| 许可证 | 未在 `fabric.mod.json` 中声明 |

## 实现机制

通过纯客户端 Mixin（`SoundEngineConcurrencyMixin`，`@Mixin(SoundEngine.class)`）建立双层并发护栏：

1. **第 1 层（主修 — 公有入口非阻塞主线程编组）**：
   - 在 `play(SoundInstance)`、`playDelayed(SoundInstance, int)`、`stop(SoundInstance)`、`stop(ResourceLocation, SoundSource)`、`stopAll()`、`queueTickingSound(TickableSoundInstance)`、`updateCategoryVolume(SoundSource, float)`、`requestPreload(Sound)` 共 8 个公有入口的 `HEAD` 检查 `Minecraft.getInstance().isSameThread()`。
   - 主线程调用直接放行（零额外调度开销）；非主线程调用时通过 `client.execute(...)` 非阻塞入队至客户端主线程并取消当前工作线程调用（刻意避免 `executeBlocking()` 引发工作线程与主线程互等死锁）。
2. **第 2 层（兜底 — 只读遍历快照化）**：
   - 在 `SoundEngine.tickNonPaused()` 中，将不涉及 `Iterator.remove()` 的两处只读遍历——`tickingSounds.iterator()`（`List.iterator()`, `ordinal = 0`）与 `queuedTickableSounds.stream()`（`List.stream()`, `ordinal = 0`）重定向为基于 `new ArrayList<>(list)` 的快照遍历，防止其他绕过入口的模组触发 `ConcurrentModificationException`；同时保留 `instanceToChannel` 与 `queuedSounds` 上依赖 `Iterator.remove()` 的写回语义。

```mermaid
flowchart TD
    A["SoundEngine 公有入口 (play / stop / queueTickingSound 等)"] --> B{"client.isSameThread()?"}
    B -->|"是 (主线程)"| C["零开销直接执行原逻辑"]
    B -->|"否 (工作线程)"| D["client.execute() 非阻塞入队至主线程并 cancel 当前调用"]
    E["SoundEngine.tickNonPaused()"] --> F["tickingSounds / queuedTickableSounds 通过 new ArrayList 快照遍历"]
```

## 0.1.1 音效兼容

Sound Physics Perfected 1.17.0-alpha 的异步播放队列在同一刻会有多个写入线程。写入时与消费端使用同一把列表锁。语音聊天重建 OpenAL 上下文时，旧混响槽和滤波器的编号失效，重新初始化时从空句柄开始。

Dynamic Surroundings 0.4.9 成功启用辅助发送通道时，由它处理游戏上下文的混响，Sound Physics Perfected 继续处理射线定位和遮挡。增强处理关闭后，后者恢复混响。低通增益、声源属性和混响参数会检查非有限数值。兼容注入使用独立的可选 Mixin 配置。

## 依赖关系

- `fabricloader`: `>=0.16.9`
- `minecraft`: `1.21.1`
- `java`: `>=21`

无需额外上游模组编译依赖。

## 构建方式

环境要求：JDK 21+，使用仓库自带 Gradle Wrapper。

```powershell
.\gradlew.bat build
```

构建产物输出至 `build/libs/`。

## 整合包当前状态

- 作为整合包客户端常驻音频并发稳定护栏启用。
---

## 🧩 云游四海生态

本项目属于 **[云游四海（PlainCraft）](https://github.com/My-World-Traveling-the-World)** Minecraft 1.21.1 Fabric 开源模组生态：

- 🌏 **[云游四海组织主页](https://github.com/My-World-Traveling-the-World)** — 全生态 44 个公开模组/组件索引与世界生成架构总览
- 🔌 **[PlainCraft-Worldgen-API](https://github.com/My-World-Traveling-the-World/PlainCraft-Worldgen-API)** — 公共世界生成与负载协同前置契约（`roadweaver_api`）
- 🌊 **[Streams-Reflowing](https://github.com/My-World-Traveling-the-World/Streams-Reflowing)** → 🏯 **[PlainCraft-Great-Wall](https://github.com/My-World-Traveling-the-World/PlainCraft-Great-Wall)** → 🛤️ **[Roadweaver-Remastered](https://github.com/My-World-Traveling-the-World/Roadweaver-Remastered)** — 主世界严格串行生成核心三部曲
