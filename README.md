# ai

AutoAccounting 的 AI 子模块：**在线 LLM + 本地 LLM** 的统一 provider 注册表。
从主工程 `:server` 的 `org.ezbook.server.ai` 拆出，供宿主（server/app）复用。

## 内容

- `net.ankio.ai.AiManager` —— provider 注册表（ChatGPT / DeepSeek / Gemini / Kimi / 智谱清言 /
  OpenRouter / 通义千问 / 硅基流动 / 小米MiMo / **本地模型**），按宿主配置选择当前 provider。
- `net.ankio.ai.AiConfigSource` —— 配置抽象（provider/key/uri/model/本地模型路径/context），
  由宿主注入，模块不感知存储实现。
- `providers/` —— OpenAI 兼容与 Gemini/智谱各家实现（原 server 内代码）。
- **关闭思考模式**（参考 moon `ai/client.lua`）：每家 provider 认的关思考参数互不通用，
  按 provider 表发送（OpenAI `reasoning_effort=minimal`、DeepSeek/智谱/Kimi
  `thinking.type=disabled`、OpenRouter `reasoning.enabled=false`、通义/硅基
  `enable_thinking=false`、Gemini 原生 `thinkingConfig.thinkingBudget=0`）；
  端点不认（400/422）时去参重试并在本进程内记住；正文只保留 `</think>` 之后的部分
  （`removeThink`，moon `dropThinking` 语义）。开关在 AI 设置页。
- `local/LocalLlmProvider` —— 端侧推理：MediaPipe LLM Inference（LiteRT 引擎），
  加载 `.litertlm` 模型（如 0.5B 级小模型），无网络、无 API Key，可作在线 AI 的离线兜底。
  默认模型路径 `filesDir/llm/model.litertlm`，可在 AI 设置页配置。

## 宿主接入

Git 子模块，源码在 `ai/lib`；宿主构建脚本 `gradle/submodules/ai.gradle.kts`
（与 theme/shell/xposedlib 同一约定）：

```kotlin
include(":ai")
project(":ai").projectDir = file("ai/lib")
project(":ai").buildFileName = "../../gradle/submodules/ai.gradle.kts"
```

```kotlin
val manager = AiManager(myConfigSource)   // 实现 AiConfigSource
manager.getProviderNames()                // 含「本地模型」
manager.request(system, user)             // 按当前配置调用
```

## 本地模型

把 `.litertlm` 模型放到 `filesDir/llm/model.litertlm`（或在 AI 设置页填写路径）即可离线使用。
模型转换参考 Google AI Edge（Gemma 3n / Qwen 等 small 模型均有 litertlm 产物）。
