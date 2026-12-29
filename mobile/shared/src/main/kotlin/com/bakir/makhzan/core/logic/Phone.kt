package com.bakir.makhzan.core.logic

import java.net.URLEncoder

/** أرقام الهاتف وروابط واتساب. مطابق لـ `app.normalize_phone` في الخادم وللمرجع JavaScript. */
object Phone {
    /**
     * رقم دولي بلا «+» (للعراق: 0770… و770… و+964… و00964… كلها ← 964770…). تُقبل الأرقام العربية والفارسية.
     * النتيجة الفارغة = رقم غير صالح.
     */
    private fun digits(phone: String?): String {
        if (phone.isNullOrEmpty()) return ""
        val sb = StringBuilder(phone.length)
        for (c in phone) {
            when (c) {
                in '0'..'9' -> sb.append(c)
                in '٠'..'٩' -> sb.append('0' + (c - '٠'))
                in '۰'..'۹' -> sb.append('0' + (c - '۰'))
                else -> Unit
            }
        }
        return sb.toString()
    }

    /** Keep the stored digit order, even in RTL text. Only complete Iraqi mobile numbers change prefix. */
    fun local(phone: String?): String {
        val d = digits(phone)
        val n = normalize(d)
        return if (n.length == 13 && n.startsWith("9647")) "0" + n.drop(3) else d
    }

    fun normalize(phone: String?): String {
        var d = digits(phone)
        if (d.isEmpty()) return ""
        if (d.startsWith("00")) d = d.substring(2)
        d = when {
            d.startsWith("9640") -> "964" + d.substring(4)
            d.startsWith("964") -> d
            d.startsWith("0") -> "964" + d.substring(1)
            d.startsWith("7") && d.length == 10 -> "964$d"
            else -> d
        }
        return if (d.length < 10 || d.length > 15) "" else d
    }

    /** رابط فتح محادثة واتساب بنص جاهز، أو فارغ إن كان الرقم غير صالح. */
    fun waLink(phone: String?, text: String): String {
        val n = normalize(phone)
        return if (n.isEmpty()) "" else "https://wa.me/$n?text=" + URLEncoder.encode(text, "UTF-8").replace("+", "%20")
    }
}
