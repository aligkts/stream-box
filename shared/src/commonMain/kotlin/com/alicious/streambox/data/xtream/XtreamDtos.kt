package com.alicious.streambox.data.xtream

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

@Serializable
data class XtreamAuthResponse(
    @SerialName("user_info") val userInfo: XtreamUserInfo? = null,
    @SerialName("server_info") val serverInfo: XtreamServerInfo? = null,
)

@Serializable
data class XtreamUserInfo(
    val auth: JsonElement? = null,
    val status: String? = null,
    val username: String? = null,
    val message: String? = null,
) {
    fun isAuthorized(): Boolean {
        val authValue = auth.asLooseString()?.trim()
        if (authValue == "1" || authValue.equals("true", ignoreCase = true)) return true
        val statusValue = status?.trim().orEmpty()
        return statusValue.equals("Active", ignoreCase = true)
    }
}

@Serializable
data class XtreamServerInfo(
    val url: String? = null,
    val port: String? = null,
    @SerialName("https_port") val httpsPort: String? = null,
    @SerialName("server_protocol") val serverProtocol: String? = null,
)

@Serializable
data class XtreamLiveCategoryDto(
    @SerialName("category_id") val categoryId: JsonElement? = null,
    @SerialName("category_name") val categoryName: String? = null,
    @SerialName("parent_id") val parentId: JsonElement? = null,
)

@Serializable
data class XtreamLiveStreamDto(
    val name: String? = null,
    @SerialName("stream_id") val streamId: JsonElement? = null,
    @SerialName("stream_icon") val streamIcon: String? = null,
    @SerialName("category_id") val categoryId: JsonElement? = null,
    @SerialName("stream_type") val streamType: String? = null,
)

internal fun JsonElement?.asLooseString(): String? = when (this) {
    null -> null
    is JsonPrimitive -> contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    else -> toString().trim().removeSurrounding("\"").takeIf { it.isNotEmpty() }
}
