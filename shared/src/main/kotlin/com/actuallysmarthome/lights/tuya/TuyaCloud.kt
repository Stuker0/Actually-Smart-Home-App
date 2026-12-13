package com.actuallysmarthome.lights.tuya

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Minimal Tuya IoT platform client, used only when adding lights: it fetches each device's
 * local key so the app can then talk to it directly. Nothing else ever goes to the cloud.
 */
object TuyaCloud {
    data class Device(val id: String, val name: String, val key: String, val category: String)

    /** Region codes as used by the tinytuya wizard. */
    val regions = linkedMapOf(
        "us" to "Western America",
        "us-e" to "Eastern America",
        "eu" to "Central Europe",
        "eu-w" to "Western Europe",
        "in" to "India",
        "sg" to "Singapore",
        "cn" to "China",
    )

    private fun host(region: String) = when (region) {
        "us" -> "openapi.tuyaus.com"
        "us-e" -> "openapi-ueaz.tuyaus.com"
        "eu" -> "openapi.tuyaeu.com"
        "eu-w" -> "openapi-weaz.tuyaeu.com"
        "in" -> "openapi.tuyain.com"
        "sg" -> "openapi-sg.iotbing.com"
        else -> "openapi.tuyacn.com"
    }

    /** All devices linked to the developer project, with their local keys. Blocking. */
    fun fetchDevices(accessId: String, secret: String, region: String): List<Device> {
        val host = host(region)
        val token = request(host, accessId, secret, null, "/v1.0/token", sortedMapOf("grant_type" to "1"))
            .getJSONObject("result").getString("access_token")

        val devices = ArrayList<Device>()
        val query = sortedMapOf("size" to "50")
        repeat(20) { // 20 pages of 50 is far more than any home has
            val result = request(host, accessId, secret, token, "/v1.0/iot-01/associated-users/devices", query)
                .getJSONObject("result")
            val list = result.optJSONArray("devices") ?: return devices
            for (i in 0 until list.length()) {
                val d = list.getJSONObject(i)
                val id = d.optString("id")
                val key = d.optString("local_key")
                if (id.isNotEmpty() && key.length == 16) {
                    devices += Device(id, d.optString("name").ifBlank { id }, key, d.optString("category"))
                }
            }
            if (!result.optBoolean("has_more")) return devices
            query["last_row_key"] = result.optString("last_row_key")
        }
        return devices
    }

    private fun request(
        host: String,
        accessId: String,
        secret: String,
        token: String?,
        path: String,
        query: Map<String, String>,
    ): JSONObject {
        val t = System.currentTimeMillis().toString()
        // Signed over the un-encoded, alphabetically sorted query (Tuya's "new" signing scheme).
        val signedPath = path + "?" + query.entries.joinToString("&") { "${it.key}=${it.value}" }
        val emptyBodyHash = MessageDigest.getInstance("SHA-256").digest(ByteArray(0)).toHex()
        val stringToSign = "GET\n$emptyBodyHash\n\n$signedPath"
        val sign = TuyaCrypto.hmacSha256(
            secret.toByteArray(),
            (accessId + (token ?: "") + t + stringToSign).toByteArray(),
        ).toHex().uppercase()

        val encodedQuery = query.entries.joinToString("&") {
            "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}"
        }
        val conn = URL("https://$host$path?$encodedQuery").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("client_id", accessId)
            conn.setRequestProperty("sign", sign)
            conn.setRequestProperty("t", t)
            conn.setRequestProperty("sign_method", "HMAC-SHA256")
            if (token != null) conn.setRequestProperty("access_token", token)
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: throw IOException("Empty reply (${conn.responseCode})")
            val json = JSONObject(text)
            if (!json.optBoolean("success")) {
                throw IOException(explain(json.optInt("code"), json.optString("msg")))
            }
            return json
        } finally {
            conn.disconnect()
        }
    }

    private fun explain(code: Int, msg: String) = when (code) {
        1004 -> "Wrong Access ID or Secret"
        1106, 1100 -> "No permission: check the region, and that your Smart Life account is linked to the project"
        28841002, 28841101 -> "Your Tuya developer access has expired: renew it on iot.tuya.com"
        else -> "Tuya said: $msg ($code)"
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}
