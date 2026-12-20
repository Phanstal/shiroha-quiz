package com.fufu.quiz.ai

import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

internal object AiEndpointPolicy {
    /**
     * 支持任意用户配置的 HTTP / HTTPS 地址，包括公网自建接口。
     * HTTP 为明文传输，界面上必须提示用户仅在可信网络使用。
     */
    fun endpoint(value: String): HttpUrl {
        val url = value.trim().toHttpUrlOrNull()
            ?: throw IllegalStateException("请填写完整的 http:// 或 https:// API 地址。")
        check(url.username.isEmpty() && url.password.isEmpty()) { "API 地址不能包含用户名或密码。" }
        check(url.query == null && url.fragment == null) { "API 地址不能包含查询参数或片段。" }
        check(url.host != "0.0.0.0" && url.host != "::") { "API 地址不能使用未指定地址（0.0.0.0 / ::）。" }
        val path = url.encodedPath.trimEnd('/')
        // Cloud providers such as DeepSeek expose /chat/completions at the root.
        // HTTP 地址只填主机时默认按 OpenAI 兼容的 /v1 处理，和本地模型习惯保持一致。
        val base = if (path.isEmpty() && !url.isHttps) "/v1" else path
        val target = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        return url.newBuilder().encodedPath(target).build()
    }

    fun requiresApiKey(value: String): Boolean = endpoint(value).isHttps

    fun isConfigured(base: String, key: String, model: String): Boolean =
        model.isNotBlank() && runCatching { !requiresApiKey(base) || key.isNotBlank() }.getOrDefault(false)

    fun client(timeoutMillis: Long): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(minOf(timeoutMillis, 30_000), TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
            // 不跟随重定向：避免把 API Key 或题干内容转发到未配置的地址。
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

    fun request(url: HttpUrl, key: String): Request.Builder = Request.Builder().url(url)
        .header("Accept", "application/json")
        .apply { if (key.isNotBlank()) header("Authorization", "Bearer ${key.trim()}") }
}
