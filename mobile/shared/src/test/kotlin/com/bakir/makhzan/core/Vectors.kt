package com.bakir.makhzan.core

import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.storage.MakhzanJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.math.BigDecimal

/** المتجهات الذهبية (spec/vectors.json) المشتركة بين Kotlin و C#. */
object Vectors {
    val root: JsonObject by lazy {
        val path = checkNotNull(System.getProperty("vectors.path")) { "vectors.path غير معرّف" }
        Json.parseToJsonElement(File(path).readText()).jsonObject
    }

    fun section(name: String): JsonArray = root.getValue(name).jsonArray
    fun db(e: JsonElement): Database = MakhzanJson.deserialize(e.toString())
    fun named(name: String): Database =
        section("compute").first { it.jsonObject.getValue("name").str() == name }.jsonObject.getValue("db").let(::db)
}

fun JsonElement.str(): String = (this as JsonPrimitive).content
fun JsonElement.dec(): BigDecimal = BigDecimal((this as JsonPrimitive).content)
fun JsonElement.isNull(): Boolean = this is kotlinx.serialization.json.JsonNull
