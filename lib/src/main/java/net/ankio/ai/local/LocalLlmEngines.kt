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

package net.ankio.ai.local

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference

/**
 * 本地 LLM 引擎缓存：同一模型路径复用已加载的 [LlmInference]，避免重复加载权重。
 * 供 [LocalLlmProvider] 与 lib 的 LocalBackend 共用。
 */
object LocalLlmEngines {

    private val cache = HashMap<String, LlmInference>()

    /** 获取（或加载）[modelPath] 对应的引擎；[maxTokens] 为生成上限。 */
    @Synchronized
    fun obtain(context: Context, modelPath: String, maxTokens: Int = 2048): LlmInference {
        cache[modelPath]?.let { return it }
        val options = LlmInference.LlmInferenceOptions.builder()
            .setModelPath(modelPath)
            .setMaxTokens(maxTokens)
            .build()
        return LlmInference.createFromOptions(context, options)
            .also { cache[modelPath] = it }
    }
}
