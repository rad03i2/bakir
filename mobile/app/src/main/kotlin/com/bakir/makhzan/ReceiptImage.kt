package com.bakir.makhzan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.bakir.makhzan.presentation.ReceiptCard
import java.io.File

/**
 * يرسم «وصل الصورة» (بيع/قبض/تذكير/كشف حساب) بصيغة PNG عرضها 1080 بكسل بخط IBM Plex Sans Arabic وألوان الهوية: رأس بتدرّج teal
 * بالعلامة «مخزن ئاڤا»، بيانات الزبون، الأسطر أو جدول القيود، مربّع بارز للمبلغ، وتذييل. الارتفاع يتبع المحتوى (قياس ثم رسم).
 * نفس المحتوى ([ReceiptCard]) يرسمه ويندوز بـ Avalonia؛ لا اعتماد على Compose كي يعمل من أي خيط.
 */
object ReceiptImage {
    private const val W = 1080
    private const val PAD = 54f // هامش الصفحة
    private const val IN = 56f // هامش داخل البطاقة

    private val BG = Color.parseColor("#EAF1EF")
    private val INK = Color.parseColor("#0F172A")
    private val SOFT = Color.parseColor("#64748B")
    private val LINE = Color.parseColor("#E2E8F0")
    private val TEAL_A = Color.parseColor("#0A5651")
    private val TEAL_B = Color.parseColor("#16988D")
    private val NEG = Color.parseColor("#E11D48")
    private val NEG_SOFT = Color.parseColor("#FFE4EA")
    private val POS = Color.parseColor("#059669")
    private val POS_SOFT = Color.parseColor("#DCF7EB")

    private class Fonts(private val context: Context) {
        private fun f(id: Int): Typeface = ResourcesCompat.getFont(context, id) ?: Typeface.DEFAULT
        val regular = f(R.font.ibm_plex_sans_arabic_regular)
        val medium = f(R.font.ibm_plex_sans_arabic_medium)
        val bold = f(R.font.ibm_plex_sans_arabic_bold)
    }

    fun render(context: Context, card: ReceiptCard): Bitmap {
        val fonts = Fonts(context)
        val height = Painter(null, fonts).draw(card)
        val bmp = Bitmap.createBitmap(W, height, Bitmap.Config.ARGB_8888)
        Painter(Canvas(bmp), fonts).draw(card)
        return bmp
    }

    /** يحفظ الوصل PNG داخل cache/receipts (يمسح القديم) ويعيد الملف لمشاركته عبر FileProvider. */
    fun savePng(context: Context, card: ReceiptCard, name: String): File {
        val dir = File(context.cacheDir, "receipts").apply { mkdirs() }
        dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 6 * 3600_000L) it.delete() }
        val safe = name.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "receipt" }
        val file = File(dir, "$safe.png")
        val bmp = render(context, card)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return file
    }

    private class Painter(private val canvas: Canvas?, private val fonts: Fonts) {
        private val right = W - PAD - IN // حافة النص اليمنى داخل البطاقة
        private val left = PAD + IN
        private val inner = right - left

        private fun tp(color: Int, size: Float, face: Typeface) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; textSize = size; typeface = face
        }

        /** يرسم نصاً داخل [x, x+width] ويعيد ارتفاعه. align: 0 = بداية (يمين) · 1 = وسط · 2 = نهاية (يسار). */
        private fun text(s: String, paint: TextPaint, x: Float, y: Float, width: Float, align: Int = 0, ltr: Boolean = false): Int {
            val a = when (align) { 1 -> Layout.Alignment.ALIGN_CENTER; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
            val layout = StaticLayout.Builder.obtain(s, 0, s.length, paint, width.toInt())
                .setAlignment(a).setTextDirection(if (ltr) TextDirectionHeuristics.LTR else TextDirectionHeuristics.RTL).setIncludePad(false).build()
            canvas?.let { c -> c.save(); c.translate(x, y); layout.draw(c); c.restore() }
            return layout.height
        }

        private fun textWidth(s: String, paint: TextPaint): Float = paint.measureText(s)

        fun draw(card: ReceiptCard): Int {
            val c = canvas
            val cardLeft = PAD
            val cardRight = W - PAD
            var y = PAD

            // ---------- رأس البطاقة (تدرّج teal)
            val headerH = 300f
            val bodyTop = y + headerH
            // نقيس الجسم أولاً بمرور رسم بلا Canvas: نحسب الارتفاع ثم نرسم البطاقة بخلفيتها
            val bodyH = body(card, bodyTop, measureOnly = true)
            val cardBottom = bodyTop + bodyH
            c?.let {
                it.drawColor(BG)
                val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(22, 15, 118, 110) }
                it.drawRoundRect(RectF(cardLeft, y + 8, cardRight, cardBottom + 8), 44f, 44f, shadow)
                val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
                it.drawRoundRect(RectF(cardLeft, y, cardRight, cardBottom), 44f, 44f, white)
                // الرأس: مستطيل بزوايا علوية فقط
                val head = Path().apply {
                    addRoundRect(RectF(cardLeft, y, cardRight, y + headerH + 44f), floatArrayOf(44f, 44f, 44f, 44f, 0f, 0f, 0f, 0f), Path.Direction.CW)
                }
                it.save(); it.clipRect(cardLeft, y, cardRight, y + headerH)
                val hp = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(cardLeft, y, cardRight, y + headerH, TEAL_A, TEAL_B, Shader.TileMode.CLAMP) }
                it.drawPath(head, hp)
                // زخرفة: دوائر شفافة
                val deco = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(26, 255, 255, 255) }
                it.drawCircle(cardLeft + 90f, y + 60f, 190f, deco)
                it.drawCircle(cardLeft + 330f, y + headerH + 30f, 130f, deco)
                it.restore()
                // شعار: دائرة بيضاء + قطرة ماء
                val cx = right - 62f; val cy = y + 100f
                it.drawCircle(cx, cy, 62f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
                drop(it, cx, cy + 4f, 34f)
            }
            text(card.brand, tp(Color.WHITE, 66f, fonts.bold), left, y + 62f, inner - 150f)
            text("توزيع المياه والمشروبات", tp(Color.argb(210, 255, 255, 255), 30f, fonts.regular), left, y + 144f, inner - 150f)
            // شارة نوع الوصل
            val chipP = tp(Color.WHITE, 40f, fonts.bold)
            val chipW = textWidth(card.title, chipP) + 80f
            val chipY = y + headerH - 112f
            c?.drawRoundRect(RectF(right - chipW, chipY, right, chipY + 78f), 39f, 39f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(46, 255, 255, 255) })
            text(card.title, chipP, right - chipW, chipY + 14f, chipW, 1)
            // رقم الوصل والتاريخ (يسار الرأس)
            val metaP = tp(Color.argb(235, 255, 255, 255), 32f, fonts.medium)
            val numLine = if (card.number.isNotEmpty()) "رقم ${card.number}" else ""
            if (numLine.isNotEmpty()) text(numLine, metaP, left, chipY - 4f, 380f, 2)
            text(card.date, metaP, left, chipY + (if (numLine.isNotEmpty()) 36f else 14f), 380f, 2)

            body(card, bodyTop, measureOnly = false)
            return (cardBottom + PAD).toInt()
        }

        private fun drop(c: Canvas, cx: Float, cy: Float, r: Float) {
            val p = Path().apply {
                moveTo(cx, cy - r * 1.45f)
                cubicTo(cx + r * 0.2f, cy - r * 1.0f, cx + r * 1.0f, cy - r * 0.35f, cx + r * 1.0f, cy + r * 0.25f)
                cubicTo(cx + r * 1.0f, cy + r * 0.85f, cx + r * 0.55f, cy + r * 1.2f, cx, cy + r * 1.2f)
                cubicTo(cx - r * 0.55f, cy + r * 1.2f, cx - r * 1.0f, cy + r * 0.85f, cx - r * 1.0f, cy + r * 0.25f)
                cubicTo(cx - r * 1.0f, cy - r * 0.35f, cx - r * 0.2f, cy - r * 1.0f, cx, cy - r * 1.45f)
                close()
            }
            c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(cx, cy - r, cx, cy + r * 1.2f, TEAL_B, TEAL_A, Shader.TileMode.CLAMP) })
        }

        /** جسم البطاقة تحت الرأس؛ يعيد ارتفاعه. [measureOnly] يقيس بلا رسم. */
        private fun body(card: ReceiptCard, top: Float, measureOnly: Boolean): Float {
            val c = if (measureOnly) null else canvas
            val self = if (measureOnly) Painter(null, fonts) else this
            return self.bodyImpl(card, top, c)
        }

        private fun bodyImpl(card: ReceiptCard, top: Float, c: Canvas?): Float {
            var y = top + 52f
            fun t(s: String, p: TextPaint, x: Float, yy: Float, w: Float, al: Int = 0, ltr: Boolean = false): Int =
                if (c != null) text(s, p, x, yy, w, al, ltr) else StaticLayout.Builder.obtain(s, 0, s.length, p, w.toInt()).setTextDirection(TextDirectionHeuristics.RTL).setIncludePad(false).build().height

            // الزبون
            t("الزبون", tp(SOFT, 30f, fonts.regular), left, y, inner)
            y += 40f
            val nameH = t(card.customer.ifEmpty { "—" }, tp(INK, 54f, fonts.bold), left, y, inner)
            y += nameH + 10f
            if (card.code.isNotEmpty()) {
                val codeP = tp(SOFT, 32f, fonts.medium)
                t("رمز الحساب: ${card.code}", codeP, left, y, inner)
                y += 48f
            }
            y += 22f
            c?.drawLine(left, y, right, y, Paint().apply { color = LINE; strokeWidth = 3f })
            y += 34f

            // الأسطر
            for (ln in card.lines) {
                val lp = tp(SOFT, 34f, fonts.regular)
                val vp = tp(INK, if (ln.strong) 44f else 38f, if (ln.strong) fonts.bold else fonts.medium)
                // العنوان يميناً (بداية السطر) والقيمة يساراً
                val h = maxOf(t(ln.label, lp, right - inner * 0.30f, y + 4f, inner * 0.30f), 40)
                val vh = t(ln.value, vp, left, y, inner * 0.68f, 2)
                y += maxOf(h, vh) + 26f
            }
            if (card.lines.isNotEmpty()) y += 6f

            // جدول القيود (كشف الحساب)
            if (card.entries.isNotEmpty()) {
                val hp = tp(SOFT, 28f, fonts.medium)
                t("التاريخ", hp, left + inner * 0.62f, y, inner * 0.38f)
                t("النوع", hp, left + inner * 0.30f, y, inner * 0.30f, 1)
                t("المبلغ", hp, left, y, inner * 0.28f, 2)
                y += 46f
                c?.drawLine(left, y, right, y, Paint().apply { color = LINE; strokeWidth = 3f })
                y += 12f
                card.entries.forEachIndexed { i, e ->
                    if (i % 2 == 0) c?.drawRoundRect(RectF(left - 18f, y - 4f, right + 18f, y + 62f), 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F6F9F8") })
                    t(e.date, tp(INK, 33f, fonts.regular), left + inner * 0.62f, y + 8f, inner * 0.38f, 2, ltr = true)
                    t(e.title, tp(INK, 33f, fonts.medium), left + inner * 0.30f, y + 8f, inner * 0.30f, 1)
                    t(e.amount, tp(if (e.credit) POS else NEG, 34f, fonts.bold), left, y + 6f, inner * 0.28f, 0, ltr = true)
                    y += 70f
                }
                y += 14f
            }

            // مربّع المبلغ البارز
            if (card.hasHighlight) {
                val neg = card.highlightTone == "neg"
                val bg = if (neg) NEG_SOFT else POS_SOFT
                val fg = if (neg) NEG else POS
                val boxH = 196f
                c?.drawRoundRect(RectF(left - 18f, y, right + 18f, y + boxH), 34f, 34f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg })
                c?.drawRoundRect(RectF(right + 18f - 14f, y + 30f, right + 18f, y + boxH - 30f), 7f, 7f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fg })
                t(card.highlightLabel, tp(fg, 34f, fonts.medium), left, y + 32f, inner - 10f, 1)
                t(card.highlightValue, tp(fg, 78f, fonts.bold), left, y + 80f, inner - 10f, 1)
                y += boxH + 40f
            } else {
                y += 6f
            }

            // التذييل
            c?.drawLine(left, y, right, y, Paint().apply { color = LINE; strokeWidth = 3f; pathEffect = android.graphics.DashPathEffect(floatArrayOf(14f, 12f), 0f) })
            y += 30f
            val footH = t(card.footer.ifEmpty { "شكراً لتعاملكم" }, tp(SOFT, 32f, fonts.medium), left, y, inner, 1)
            y += footH + 16f
            t(card.brand, tp(Color.parseColor("#0F766E"), 28f, fonts.bold), left, y, inner, 1)
            y += 40f + 36f
            return y - top
        }
    }
}
