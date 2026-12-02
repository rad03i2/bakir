package com.bakir.makhzan.core.storage

import com.bakir.makhzan.core.logic.Normalizer
import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.core.model.Database
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encodeToString
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral
import java.math.BigDecimal
import java.time.LocalDate

/** إعدادات JSON المشتركة: تتجاهل الحقول المجهولة وتقبل أرقاماً كنصوص وتاريخاً بصيغة yyyy-MM-dd. */
object MakhzanJson {
    val format: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        isLenient = true
        explicitNulls = false
    }

    fun serialize(db: Database): String = format.encodeToString(db)

    /** يقرأ ثم ينظّف. يرمي [kotlinx.serialization.SerializationException] إن لم يكن النص JSON صالحاً. */
    fun deserialize(json: String): Database = Normalizer.normalize(format.decodeFromString<Database>(json.removePrefix("﻿")))
}

/** decimal: يُكتب بلا أصفار زائدة (100 لا 100.00) ويُقرأ من رقم أو نص عربي/لاتيني. */
@OptIn(ExperimentalSerializationApi::class)
object DecimalSerializer : KSerializer<BigDecimal> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Decimal", PrimitiveKind.DOUBLE)

    override fun deserialize(decoder: Decoder): BigDecimal {
        val el = (decoder as JsonDecoder).decodeJsonElement()
        if (el !is JsonPrimitive) return BigDecimal.ZERO
        return if (el.isString) Numbers.parse(el.content) else el.content.toBigDecimalOrNull() ?: BigDecimal.ZERO
    }

    override fun serialize(encoder: Encoder, value: BigDecimal) {
        (encoder as JsonEncoder).encodeJsonElement(JsonUnquotedLiteral(Numbers.plain(value)))
    }
}

/** طابع الوقت (مللي ثانية): يقبل رقماً صحيحاً أو عشرياً أو نصاً. */
object LenientLongSerializer : KSerializer<Long> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("LenientLong", PrimitiveKind.LONG)

    override fun deserialize(decoder: Decoder): Long {
        val el = (decoder as JsonDecoder).decodeJsonElement()
        if (el !is JsonPrimitive) return 0L
        return if (el.isString) Numbers.parse(el.content).toLong() else el.content.toDoubleOrNull()?.toLong() ?: 0L
    }

    override fun serialize(encoder: Encoder, value: Long) = encoder.encodeLong(value)
}

/** التاريخ: يقبل "2026-12-02" أو "2026-12-02T10:00:00Z" (أول 10 محارف)، وغير ذلك يصبح اليوم. */
object LenientDateSerializer : KSerializer<LocalDate> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("LenientDate", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): LocalDate {
        val el = (decoder as JsonDecoder).decodeJsonElement()
        val s = (el as? JsonPrimitive)?.takeIf { it.isString }?.content
        return runCatching { LocalDate.parse(s!!.take(10)) }.getOrDefault(LocalDate.now())
    }

    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
}
