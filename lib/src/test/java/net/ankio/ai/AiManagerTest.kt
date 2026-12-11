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

package net.ankio.ai

import android.content.Context
import net.ankio.ai.local.LocalLlmProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** AiManager 注册表测试：在线 provider 齐全、本地模型在列、按配置选择。 */
class AiManagerTest {

    private class FakeSource(
        private val provider: String,
        private val key: String = "sk-x",
        private val thinkingOff: Boolean = true,
    ) : AiConfigSource {
        override suspend fun providerName(): String = provider
        override suspend fun apiKey(): String = key
        override suspend fun apiUri(fallback: String): String = fallback
        override suspend fun apiModel(fallback: String): String = fallback
        override suspend fun localModelPath(): String = ""
        override suspend fun thinkingOff(): Boolean = thinkingOff
        override val context: Context get() = throw UnsupportedOperationException("test stub")
    }

    @Test fun onlineProvidersRegistered() {
        val names = AiManager(FakeSource("DeepSeek")).getProviderNames()
        listOf("ChatGPT", "DeepSeek", "Gemini", "Kimi", "智谱清言", "OpenRouter", "通义千问", "硅基流动", "小米MiMo")
            .forEach { assertTrue("缺少 provider：$it", it in names) }
    }

    @Test fun localProviderRegistered() {
        val manager = AiManager(FakeSource(LOCAL_PROVIDER_NAME))
        assertTrue(LOCAL_PROVIDER_NAME in manager.getProviderNames())
        val provider = manager.getProvider(LOCAL_PROVIDER_NAME)
        assertTrue(provider is LocalLlmProvider)
        // 本地小模型不支持视觉
        assertEquals(false, provider.supportsVision)
        assertEquals("", provider.createKeyUri)
    }

    @Test fun currentProviderFollowsConfig() {
        val manager = AiManager(FakeSource("ChatGPT"))
        assertEquals("chatgpt", kotlinx.coroutines.runBlocking { manager.getCurrentProvider().name })
    }

    @Test fun unknownProviderFallsBackToDeepSeek() {
        val manager = AiManager(FakeSource("不存在"))
        assertEquals("deepseek", manager.getProvider("不存在").name)
    }
}
