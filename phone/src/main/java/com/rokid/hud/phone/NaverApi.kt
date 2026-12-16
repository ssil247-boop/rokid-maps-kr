package com.rokid.hud.phone

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Shared helpers for NAVER Cloud Platform Maps (NCP) REST APIs.
 *
 * Authentication uses the two application keys issued by the NCP console:
 *  - `x-ncp-apigw-api-key-id`     : Client ID
 *  - `x-ncp-apigw-api-key`        : Client Secret
 * Requests are always made by the phone; the keys never reach the glasses or the APK.
 */
internal object NaverApi {

    const val BASE = "https://maps.apigw.ntruss.com"
    const val USER_AGENT = "RokidHudMaps-KR/2.1"

    fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    /**
     * GET a JSON body from an NCP Maps endpoint.
     * @throws IOException on network failure, [NaverApiException] on a non-2xx answer.
     */
    fun getJson(pathAndQuery: String, clientId: String, clientSecret: String): String =
        request(pathAndQuery, clientId, clientSecret, "application/json")

    /** GET raw bytes (used for the Static Map raster). Binary safe. */
    fun getBytes(pathAndQuery: String, clientId: String, clientSecret: String): ByteArray? {
        val conn = open(pathAndQuery, clientId, clientSecret, "image/png")
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.readText()?.take(200) ?: ""
                throw NaverApiException(describeError(code, err), code)
            }
            conn.inputStream.readBytes()
        } finally {
            conn.disconnect()
        }
    }

    private fun open(
        pathAndQuery: String,
        clientId: String,
        clientSecret: String,
        accept: String
    ): HttpURLConnection {
        if (clientId.isBlank() || clientSecret.isBlank()) {
            throw NaverApiException("네이버 지도 Client ID/Secret이 없습니다. '경로 API 설정'에서 입력해 주세요.", 0)
        }
        return (URL(BASE + pathAndQuery).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("x-ncp-apigw-api-key-id", clientId.trim())
            setRequestProperty("x-ncp-apigw-api-key", clientSecret.trim())
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", USER_AGENT)
            connectTimeout = 8000
            readTimeout = 12000
        }
    }

    private fun request(
        pathAndQuery: String,
        clientId: String,
        clientSecret: String,
        accept: String
    ): String {
        val conn = open(pathAndQuery, clientId, clientSecret, accept)
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.readText()?.take(200) ?: ""
                throw NaverApiException(describeError(code, err), code)
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
        } finally {
            conn.disconnect()
        }
    }

    private fun describeError(code: Int, body: String): String {
        val detail = try {
            val j = JSONObject(body)
            val nested = j.optJSONObject("error")?.optString("message", "") ?: ""
            j.optString("message").ifBlank {
                j.optString("errorMessage").ifBlank {
                    nested.ifBlank { body }
                }
            }
        } catch (_: Exception) { body }
        val hint = when (code) {
            401, 403 -> " (키가 맞지 않거나 Maps 이용 신청·권한이 없습니다)"
            429 -> " (호출 한도 초과)"
            else -> ""
        }
        return "네이버 지도 API HTTP $code$hint${if (detail.isBlank()) "" else ": $detail"}"
    }
}

class NaverApiException(message: String, val httpCode: Int) : RuntimeException(message)
