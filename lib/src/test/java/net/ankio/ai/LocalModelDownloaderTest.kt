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

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 本地模型在线下载：流式写入、进度回调、partial 改名、失败清理、重复下载缓存。 */
class LocalModelDownloaderTest {

    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()

    private lateinit var downloader: net.ankio.ai.local.LocalModelDownloader

    @Before fun start() {
        server.start()
        downloader = net.ankio.ai.local.LocalModelDownloader(OkHttpClient(), tmp.root)
    }

    @After fun stop() = server.shutdown()

    private fun entry(body: String) = net.ankio.ai.local.LocalModelEntry(
        id = "t", label = "T", url = server.url("/model.litertlm").toString(), sizeBytes = 0
    ).also { server.enqueue(MockResponse().setBody(body)) }

    @Test fun downloadsRenamesAndReportsProgress() = runBlocking {
        val e = entry("x".repeat(2048))
        var lastReceived = -1L
        val file = downloader.download(e) { received, _ -> lastReceived = received }.getOrThrow()
        assertTrue(file.exists())
        assertEquals(2048L, file.length())
        assertEquals(file, downloader.targetFile(e))
        assertEquals(2048L, lastReceived)
        assertFalse(File(tmp.root, "t.litertlm.partial").exists())
    }

    @Test fun secondDownloadUsesCache() = runBlocking {
        val e = entry("abc")
        downloader.download(e).getOrThrow()
        // 无新入队响应：命中缓存不应发起请求
        val again = downloader.download(e).getOrThrow()
        assertEquals(1, server.requestCount)
        assertTrue(again.exists())
    }

    @Test fun retryAfterFailureSucceeds() = runBlocking {
        // 首次 500 → 自动重试（partial 保留）→ 第二次成功
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setBody("retry-ok"))
        val e = net.ankio.ai.local.LocalModelEntry(
            id = "t", label = "T", url = server.url("/model.litertlm").toString(), sizeBytes = 0
        )
        val file = downloader.download(e).getOrThrow()
        assertEquals("retry-ok", file.readText())
        assertEquals(2, server.requestCount)
    }

    @Test fun failureRemovesPartial() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))
        val e = net.ankio.ai.local.LocalModelEntry(
            id = "t", label = "T", url = server.url("/model.litertlm").toString(), sizeBytes = 0
        )
        assertTrue(downloader.download(e).isFailure)
        assertFalse(File(tmp.root, "t.litertlm.partial").exists())
        assertFalse(File(tmp.root, "t.litertlm").exists())
    }
}
