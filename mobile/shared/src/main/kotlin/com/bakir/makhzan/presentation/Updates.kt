package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.updates.CorruptDownloadException
import com.bakir.makhzan.core.updates.ReleaseInfo
import com.bakir.makhzan.core.updates.UpdateCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

/** خدمة التحديث (تنفّذها كل منصة): بحث عن أحدث إصدار، ثم تنزيله وتثبيته (يفتح مثبّت النظام). */
interface UpdateService {
    val currentVersion: String
    suspend fun check(): UpdateCheck
    suspend fun downloadAndInstall(release: ReleaseInfo, onProgress: (Double) -> Unit)
}

enum class UpdateState { Idle, Checking, UpToDate, Available, Downloading, Error }

data class UpdateUi(
    val state: UpdateState = UpdateState.Idle,
    val message: String = "",
    val progress: Double = 0.0,
    val latestVersion: String = "",
    val notes: String = "",
) {
    val isAvailable: Boolean get() = state == UpdateState.Available
    val isDownloading: Boolean get() = state == UpdateState.Downloading
    val isBusy: Boolean get() = state == UpdateState.Checking || state == UpdateState.Downloading
}

/** زر «تحديث التطبيق»: يبحث عن أحدث إصدار على GitHub ثم ينزّله ويثبّته. مطابق لـ UpdateViewModel في ويندوز. */
class UpdateController(private val service: UpdateService) {
    private val _ui = MutableStateFlow(UpdateUi())
    val ui: StateFlow<UpdateUi> = _ui.asStateFlow()
    private var release: ReleaseInfo? = null

    val currentVersion: String get() = service.currentVersion

    suspend fun check() {
        if (_ui.value.isBusy) return
        _ui.value = UpdateUi(UpdateState.Checking, "جارٍ البحث عن تحديث…")
        try {
            val r = service.check()
            release = r.latest
            val l = r.latest
            _ui.value = if (r.isNewer && l != null) {
                UpdateUi(UpdateState.Available, "يتوفر إصدار جديد: ${l.version}", latestVersion = l.version, notes = l.notes)
            } else {
                UpdateUi(UpdateState.UpToDate, "أنت تستعمل أحدث إصدار", latestVersion = l?.version ?: "", notes = l?.notes ?: "")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _ui.value = UpdateUi(UpdateState.Error, "تعذّر البحث عن تحديث. تحقق من الاتصال بالإنترنت وحاول مجدداً.")
        }
    }

    suspend fun install() {
        val r = release ?: return
        if (_ui.value.state != UpdateState.Available) return
        val keep = _ui.value
        _ui.value = keep.copy(state = UpdateState.Downloading, progress = 0.0, message = "جارٍ تنزيل التحديث…")
        try {
            service.downloadAndInstall(r) { p -> _ui.value = _ui.value.copy(progress = p) }
            _ui.value = _ui.value.copy(message = "اكتمل التنزيل. اتبع شاشة التثبيت ثم افتح التطبيق.", state = UpdateState.Available, progress = 1.0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: CorruptDownloadException) {
            _ui.value = keep.copy(state = UpdateState.Error, message = "الملف المنزَّل تالف. حاول مجدداً.")
        } catch (e: IOException) {
            _ui.value = keep.copy(state = UpdateState.Error, message = "تعذّر تنزيل التحديث: ${e.message}")
        } catch (e: IllegalStateException) {
            _ui.value = keep.copy(state = UpdateState.Error, message = "تعذّر تنزيل التحديث: ${e.message}")
        }
    }
}
