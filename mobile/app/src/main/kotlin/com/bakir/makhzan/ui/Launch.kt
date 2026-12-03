package com.bakir.makhzan.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri

/** أفعال النظام: فتح رابط (واتساب أو المتصفح) ونسخ نص إلى الحافظة. */
object Launch {
    /** يفتح الرابط. https://wa.me/… يفتح واتساب مباشرة إن كان مثبّتاً وإلا المتصفح. false إن تعذّر. */
    fun openUrl(context: Context, url: String): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    fun copy(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("المخزن", text))
    }
}
