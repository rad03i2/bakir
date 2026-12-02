package com.bakir.makhzan.core.storage

import com.bakir.makhzan.core.model.Database
import kotlinx.serialization.SerializationException
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.util.UUID

/** ملف البيانات موجود لكن لا يمكن قراءته. لا نكتب فوقه أبداً حمايةً لبيانات المستخدم. */
class DataCorruptedException(val path: String, cause: Throwable) : Exception("تعذّر قراءة ملف البيانات: $path", cause)

interface DatabaseStore {
    /** يُرجع null إن لم يوجد ملف بعد (أول تشغيل). يرمي [DataCorruptedException] إن كان تالفاً. */
    fun load(): Database?

    fun save(db: Database)
}

/**
 * تخزين في ملف JSON: كتابة ذرّية (ملف مؤقت ثم استبدال)، ونسخة احتياطية يومية
 * (أول كتابة في اليوم تنسخ الحالة السابقة إلى backups/، ويُحتفظ بآخر [KEEP_BACKUPS] يوماً).
 */
class FileDatabaseStore(
    private val directory: File,
    private val today: () -> LocalDate = { LocalDate.now() },
) : DatabaseStore {
    val dataFile: File get() = File(directory, "data.json")
    val backupsDirectory: File get() = File(directory, "backups")
    private val lock = Any()

    override fun load(): Database? = synchronized(lock) {
        if (!dataFile.exists()) return null
        try {
            MakhzanJson.deserialize(dataFile.readText(Charsets.UTF_8))
        } catch (e: SerializationException) {
            throw DataCorruptedException(dataFile.path, e)
        } catch (e: IllegalArgumentException) {
            throw DataCorruptedException(dataFile.path, e)
        } catch (e: IOException) {
            throw DataCorruptedException(dataFile.path, e)
        }
    }

    override fun save(db: Database) {
        val json = MakhzanJson.serialize(db)
        synchronized(lock) {
            directory.mkdirs()
            dailyBackup()
            val tmp = File(directory, "data-${UUID.randomUUID()}.tmp")
            try {
                tmp.outputStream().use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                    out.fd.sync()
                }
                try {
                    Files.move(tmp.toPath(), dataFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tmp.toPath(), dataFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                tmp.delete()
            }
        }
    }

    private fun dailyBackup() {
        try {
            if (!dataFile.exists() || dataFile.length() == 0L) return
            backupsDirectory.mkdirs()
            val dst = File(backupsDirectory, "data-${today()}.json")
            if (dst.exists()) return
            dataFile.copyTo(dst)
            val old = backupsDirectory.listFiles { f -> f.name.startsWith("data-") && f.name.endsWith(".json") }
                ?.sortedBy { it.name }.orEmpty()
            old.take((old.size - KEEP_BACKUPS).coerceAtLeast(0)).forEach { it.delete() }
        } catch (_: IOException) {
            // النسخة الاحتياطية ثانوية: لا تُفشل الحفظ الأساسي.
        }
    }

    companion object {
        const val KEEP_BACKUPS = 30
    }
}
