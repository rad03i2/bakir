package com.bakir.makhzan

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.bakir.makhzan.core.cloud.CloudJson
import com.bakir.makhzan.core.cloud.SessionInfo
import com.bakir.makhzan.core.cloud.SessionStore
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * يحفظ جلسة الدخول مشفّرة بمفتاح AES-GCM داخل Android Keystore (لا يخرج المفتاح من الجهاز) في files/session.bin.
 * تلف الملف أو فقدان المفتاح (مسح بيانات التطبيق مثلاً) = طلب تسجيل الدخول من جديد.
 */
class KeystoreSessionStore(private val dir: File) : SessionStore {
    private val file get() = File(dir, "session.bin")

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    @Synchronized
    override fun load(): SessionInfo? = try {
        if (!file.exists()) {
            null
        } else {
            val raw = Base64.decode(file.readText(), Base64.NO_WRAP)
            val iv = raw.copyOfRange(0, 12)
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
            CloudJson.format.decodeFromString(SessionInfo.serializer(), String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8))
        }
    } catch (_: Exception) {
        null // ملف تالف أو مفتاح مفقود: يُطلب الدخول من جديد
    }

    @Synchronized
    override fun save(session: SessionInfo) {
        try {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
            val body = c.doFinal(CloudJson.format.encodeToString(SessionInfo.serializer(), session).toByteArray(Charsets.UTF_8))
            dir.mkdirs()
            val tmp = File(dir, "session.tmp")
            tmp.writeText(Base64.encodeToString(c.iv + body, Base64.NO_WRAP))
            if (!tmp.renameTo(file)) throw IOException("rename failed")
        } catch (_: GeneralSecurityException) {
            // لا نخزّن الجلسة إن تعذّر التشفير (يُطلب الدخول عند التشغيل التالي)
        } catch (_: IOException) {
        }
    }

    @Synchronized
    override fun clear() {
        file.delete()
    }

    private companion object {
        const val ALIAS = "makhzan_session"
    }
}
