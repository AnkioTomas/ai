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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ankio.ai.aiRunCatching
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.Inet4Address
import java.util.concurrent.TimeUnit

/**
 * 本地模型在线下载器：把 [LocalModelEntry] 的 `.litertlm` 直链流式下载到
 * `filesDir/llm/<id>.litertlm`。
 *
 * - 先写 `<id>.litertlm.partial`，完成后改名，避免半截文件被引擎加载；
 * - 已下载（存在且非空）时直接返回，不重复下载；
 * - [onProgress] 回调 `(received, total)`，total 为 -1 表示长度未知；节流约 250ms 一次。
 */
class LocalModelDownloader(
    private val client: OkHttpClient = defaultClient(),
    private val targetDir: File,
) {

    /** 目标文件；已存在且非空视为已下载。 */
    fun targetFile(entry: LocalModelEntry): File = File(targetDir, "${entry.id}.litertlm")

    fun downloaded(entry: LocalModelEntry): File? =
        targetFile(entry).takeIf { it.exists() && it.length() > 0 }

    suspend fun download(
        entry: LocalModelEntry,
        onProgress: ((received: Long, total: Long) -> Unit)? = null,
    ): Result<File> = withContext(Dispatchers.IO) {
        aiRunCatching {
            downloaded(entry)?.let { return@aiRunCatching it }
            targetDir.mkdirs()
            val partial = File(targetDir, "${entry.id}.litertlm.partial")
            try {
                client.newCall(Request.Builder().url(entry.url).build())
                    .execute().use { response ->
                        if (!response.isSuccessful) error("HTTP ${response.code}")
                        val body = response.body ?: error("empty response body")
                        val total = body.contentLength()
                        var received = 0L
                        var lastReport = 0L
                        partial.outputStream().use { out ->
                            body.byteStream().use { input ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    out.write(buffer, 0, n)
                                    received += n
                                    val now = System.currentTimeMillis()
                                    if (onProgress != null &&
                                        (now - lastReport > 250 || received == total)
                                    ) {
                                        lastReport = now
                                        onProgress(received, total)
                                    }
                                }
                            }
                        }
                        if (received == 0L) error("downloaded 0 bytes")
                    }
                if (!partial.renameTo(targetFile(entry))) {
                    partial.copyTo(targetFile(entry), overwrite = true)
                    partial.delete()
                }
                targetFile(entry)
            } catch (e: Throwable) {
                partial.delete()
                throw e
            }
        }
    }

    companion object {
        /**
         * 默认客户端：DNS 优先 IPv4。
         * 不少设备/模拟器对 IPv6 直连不通（Failed to connect … [2001:2::…]:443），
         * HuggingFace 双栈解析下先试 IPv4 可避免下载失败。
         */
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(object : Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> {
                    val addresses = Dns.SYSTEM.lookup(hostname)
                    val v4 = addresses.filterIsInstance<Inet4Address>()
                    return if (v4.isNotEmpty()) v4 else addresses
                }
            })
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.MINUTES)
            .build()
    }
}