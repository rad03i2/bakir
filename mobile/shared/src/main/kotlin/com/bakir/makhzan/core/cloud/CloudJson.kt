package com.bakir.makhzan.core.cloud

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy

/** JSON الخاص بالخادم: snake_case، يكتب null صراحةً (لتفريغ الأعمدة)، ويقبل null للأرقام المخفية. */
@OptIn(ExperimentalSerializationApi::class)
object CloudJson {
    val format: Json = Json {
        namingStrategy = JsonNamingStrategy.SnakeCase
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        isLenient = true
        explicitNulls = true
    }
}
