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
                // 断点续传：失败保留 partial，从已下载长度继续（最多 [MAX_ATTEMPTS] 次）；
                // 重试时轮换候选地址（原站 → hf-mirror 镜像，国内/模拟器直连更稳）。
                val urls = candidateUrls(entry)
                var attempt = 0
                while (true) {
                    attempt++
                    try {
                        fetchOnce(entry, urls[(attempt - 1).coerceAtMost(urls.size - 1)], partial, onProgress)
                        break
                    } catch (e: Throwable) {
                        if (attempt >= MAX_ATTEMPTS) throw e
                        Thread.sleep(500L * attempt)
                    }
                }
                if (!partial.renameTo(targetFile(entry))) {
                    partial.copyTo(targetFile(entry), overwrite = true)
                    partial.delete()
                }
                targetFile(entry)
            } catch (e: Throwable) {
                if (!targetFile(entry).exists()) partial.delete()
                throw e
            }
        }
    }

    /** 候选地址：原站在前，hf-mirror 镜像在后（模拟器/国内直连更稳）。 */
    private fun candidateUrls(entry: LocalModelEntry): List<String> {
        val mirror = entry.url.replace("huggingface.co", "hf-mirror.com")
        return if (mirror != entry.url) listOf(entry.url, mirror) else listOf(entry.url)
    }

    /**
     * 单次拉取：partial 已有内容时带 Range 头续传（206 追加写，200 重头写）。
     */
    private fun fetchOnce(
        entry: LocalModelEntry,
        url: String,
        partial: File,
        onProgress: ((received: Long, total: Long) -> Unit)?,
    ) {
        val existing = partial.length().coerceAtLeast(0)
        val request = Request.Builder().url(url).apply {
            if (existing > 0) addHeader("Range", "bytes=$existing-")
        }.build()
        client.newCall(request).execute().use { response ->
            val append = existing > 0 && response.code == 206
            if (!response.isSuccessful && response.code != 206) error("HTTP ${response.code}")
            val body = response.body ?: error("empty response body")
            val total = if (append) {
                // Content-Range: bytes <start>-<end>/<total>
                response.header("Content-Range")
                    ?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: -1L
            } else {
                body.contentLength()
            }
            var received = if (append) existing else 0L
            // 服务端不认 Range：删掉旧 partial 重头写
            if (!append && existing > 0) partial.delete()
            var lastReport = 0L
            val out =
                if (append) java.io.FileOutputStream(partial, true) else partial.outputStream()
            out.use { os ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        os.write(buffer, 0, n)
                        received += n
                        val now = System.currentTimeMillis()
                        if (onProgress != null &&
                            (now - lastReport > 250 || (total > 0 && received == total))
                        ) {
                            lastReport = now
                            onProgress(received, total)
                        }
                    }
                }
            }
            if (received == 0L && !append) error("downloaded 0 bytes")
            // HuggingFace 受限模型返回 140B 左右的提示页而非模型本体
            if (targetFile(entry).length() in 1 until 4096) {
                error("模型受限：需在 HuggingFace 登录并同意协议后下载")
            }
        }
    }

    companion object {

        /** 下载失败重试次数（配合 partial 断点续传）。 */
        private const val MAX_ATTEMPTS = 3

        /**
         * 默认客户端：DNS 优先 IPv4。
         * 不少设备/模拟器对 IPv6 直连不通（Failed to connect … [2001:2::…]:443），
         * HuggingFace 双栈解析下先试 IPv4 可避免下载失败。
         */
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            // 模拟器 slirp+TUN 链路上 h2 协商易被掐断，固定 HTTP/1.1
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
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