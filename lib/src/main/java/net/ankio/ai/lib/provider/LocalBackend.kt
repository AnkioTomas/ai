/*
 * Copyright (C) 2026 ankio(ankio@ankio.net)
 * Licensed under the Apache License, Version 3.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-3.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package net.ankio.ai.lib.provider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ankio.ai.lib.core.runCatchingExceptCancel
import net.ankio.ai.local.LocalLlmEngines
import net.ankio.ai.local.LocalModelCatalog
import java.io.File

/**
 * 本地 LLM 后端：MediaPipe/LiteRT 端侧推理 `.litertlm` 模型。
 *
 * - 无 HTTP、无 API Key、不走代理；
 * - 模型路径来自设置（settings.model 为文件路径），未设置时取
 *   `filesDir/llm/` 下第一个已下载文件；
 * - [Context] 由宿主经 [Ai] 注入，缺失时报错提示；
 * - 视觉输入暂不支持（image 忽略）。
 */
internal class LocalBackend : ProviderBackend {

    override val def: ProviderDef = AiProviders.LOCAL

    /** 已下载的模型即“可用模型”。 */
    override suspend fun models(ctx: AiCtx): List<String> = withContext(Dispatchers.IO) {
        val context = ctx.context ?: return@withContext emptyList()
        LocalModelCatalog.MODELS
            .filter { llmFile(context, it.id).exists() }
            .map { it.label }
    }

    override suspend fun chatOnce(
        ctx: AiCtx,
        system: String,
        user: String,
        image: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatchingExceptCancel { generate(ctx, system, user) }
    }

    /** 本地引擎一次成形：流式即“整段回调一次”。 */
    override suspend fun chatStream(
        ctx: AiCtx,
        system: String,
        user: String,
        image: String,
        onChunk: (String) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingExceptCancel {
            onChunk(generate(ctx, system, user))
        }
    }

    private fun generate(ctx: AiCtx, system: String, user: String): String {
        val context = ctx.context ?: error("宿主未注入 Context，本地模型不可用")
        val engine = LocalLlmEngines.obtain(context, resolveModelPath(ctx, context))
        val prompt = if (system.isBlank()) user else "$system\n\n$user"
        return engine.generateResponse(prompt)
    }

    /** 生效模型路径：settings.model（文件路径）优先，否则第一个已下载文件。 */
    private fun resolveModelPath(ctx: AiCtx, context: android.content.Context): String {
        val model = ctx.model
        if (model.isNotBlank() && File(model).exists()) return model
        val llmDir = File(context.filesDir, "llm")
        return llmDir.listFiles()
            ?.firstOrNull { it.name.endsWith(".litertlm") && it.length() > 0 }
            ?.absolutePath
            ?: error("本地模型尚未下载，请在设置页下载")
    }

    private fun llmFile(context: android.content.Context, id: String): File =
        File(context.filesDir, "llm/$id.litertlm")
}
