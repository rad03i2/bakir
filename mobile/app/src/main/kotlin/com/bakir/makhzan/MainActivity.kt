package com.bakir.makhzan

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import android.view.WindowManager
import com.bakir.makhzan.ui.AppLock
import com.bakir.makhzan.ui.AppLockGate
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.bakir.makhzan.ui.MakhzanApp

class MainActivity : ComponentActivity() {
    private val locked = mutableStateOf(false)
    private var lastBackground = 0L
    private val vm: MakhzanViewModel get() = (application as MakhzanApplication).vm

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AndroidNotifier.ensureChannels(this)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        handleIntent(intent)
        locked.value=AppLock.enabled(this)
        if(locked.value) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent { AppLockGate(locked.value, { locked.value=false }) { MakhzanApp(vm, (application as MakhzanApplication).sounds) } }
    }

    /** نقر على إشعار وتطبيقٌ مفتوح: ننتقل للصفحة المعنية. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(AndroidNotifier.EXTRA_TARGET)?.let {
            vm.openTarget(it)
            intent.removeExtra(AndroidNotifier.EXTRA_TARGET) // لا يتكرر عند إعادة الإنشاء
        }
    }

    override fun onStart() {
        super.onStart()
        if(AppLock.enabled(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            if(lastBackground!=0L && android.os.SystemClock.elapsedRealtime()-lastBackground>=30_000L)locked.value=true
        } else {window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);locked.value=false}
        AppForeground.visible = true
        AndroidNotifier.clearChanges(this) // ما وصل قبل الفتح صار ظاهراً في التطبيق؛ الجديد بعده يظهر دائماً
        vm.refreshNow() // عند العودة للتطبيق: التقط ما فات فوراً
    }

    override fun onStop() {
        lastBackground=android.os.SystemClock.elapsedRealtime()
        AppForeground.visible = false
        super.onStop()
    }
}
