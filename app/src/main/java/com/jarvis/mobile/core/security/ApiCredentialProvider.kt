package com.jarvis.mobile.core.security

import com.jarvis.mobile.BuildConfig

/**
 * Hợp đồng cung cấp API credential ngắn hạn cho dịch vụ đám mây (Gemini / Tavily).
 *
 * - Bản `debug`: tạm thời đọc từ `BuildConfig` (`local.properties`, không commit).
 * - Bản `release`: `BuildConfig.*_API_KEY` để rỗng; triển khai backend token exchange
 *   (OAuth/PKCE hoặc proxy ngắn hạn) bằng cách cung cấp implementation khác cho [ApiCredentialProvider].
 */
interface ApiCredentialProvider {
    suspend fun getGeminiCredential(): String?
    suspend fun getTavilyCredential(): String?
}

object BuildConfigApiCredentialProvider : ApiCredentialProvider {
    override suspend fun getGeminiCredential(): String? =
        BuildConfig.GEMINI_API_KEY.takeIf { it.isNotBlank() }

    override suspend fun getTavilyCredential(): String? =
        BuildConfig.TAVILY_API_KEY.takeIf { it.isNotBlank() }
}
