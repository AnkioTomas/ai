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

/**
 * 可在线下载的本地 LLM 模型（LiteRT `.litertlm`，托管在 HuggingFace litert-community）。
 * 体积为发布方标注的近似值，仅用于展示；下载进度以响应头 content-length 为准。
 */
data class LocalModelEntry(
    val id: String,
    val label: String,
    /** 下载地址（HuggingFace resolve/main 直链） */
    val url: String,
    val sizeBytes: Long,
    val note: String = "",
) {
    /** 人类可读体积，如 "614 MB" / "3.6 GB"。 */
    fun sizeText(): String {
        val gb = sizeBytes / 1_000_000_000.0
        return if (gb >= 1) {
            String.format("%.1f GB", gb)
        } else {
            "${sizeBytes / 1_000_000} MB"
        }
    }
}

/** 下载目录默认值：filesDir/llm/<id>.litertlm。 */
object LocalModelCatalog {

    val MODELS: List<LocalModelEntry> = listOf(
        LocalModelEntry(
            id = "qwen3-0.6b",
            label = "Qwen3-0.6B",
            url = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
            sizeBytes = 614_000_000,
            note = "0.5B 级通用模型，推荐",
        ),
        LocalModelEntry(
            id = "qwen3-0.6b-int4",
            label = "Qwen3-0.6B (int4)",
            url = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
            sizeBytes = 343_000_000,
            note = "量化版，体积更小",
        ),
        LocalModelEntry(
            id = "smolvlm2-500m",
            label = "SmolVLM2-500M",
            url = "https://huggingface.co/litert-community/SmolVLM2-500M/resolve/main/SmolVLM2-500M.litertlm",
            sizeBytes = 363_000_000,
            note = "视觉语言小模型",
        ),
        LocalModelEntry(
            id = "gemma3-270m",
            label = "Gemma3-270M",
            url = "https://huggingface.co/litert-community/gemma-3-270m-it/resolve/main/gemma3-270m-it-q8.litertlm",
            sizeBytes = 304_000_000,
            note = "最小最快",
        ),
        LocalModelEntry(
            id = "gemma3-1b",
            label = "Gemma3-1B",
            url = "https://huggingface.co/lotapa/gemma3-1b-it-int4.litertlm/resolve/main/gemma3-1b-it-int4.litertlm",
            sizeBytes = 584_000_000,
            note = "均衡",
        ),
        LocalModelEntry(
            id = "gemma-3n-e2b",
            label = "Gemma-3n-E2B",
            url = "https://huggingface.co/bhrum108/gemma-3n-E2B-it-litertlm/resolve/main/gemma-3n-E2B-it-int4.litertlm",
            sizeBytes = 3_656_000_000,
            note = "多模态，体积大",
        ),
    )

    fun byId(id: String): LocalModelEntry? = MODELS.firstOrNull { it.id == id }
}
