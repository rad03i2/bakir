package com.bakir.makhzan.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.util.Base64
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.bakir.makhzan.ui.theme.MakhzanTheme
import com.bakir.makhzan.ui.theme.Mk
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Local UI lock. The PIN/password is never sent to the cloud or stored as text. */
internal object AppLock {
    private fun prefs(c: Context) = c.getSharedPreferences("local_app_lock", Context.MODE_PRIVATE)
    fun enabled(c: Context) = prefs(c).contains("verifier")
    private var failures = 0
    private var nextAttempt = 0L
    private fun derive(secret: String, salt: ByteArray): ByteArray {
        val spec=PBEKeySpec(secret.toCharArray(), salt, 150_000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }
    fun configure(c:Context, secret:String): Boolean {
        if(secret.length !in 6..128) return false
        val salt=ByteArray(24).also{SecureRandom().nextBytes(it)}
        return runCatching {
            prefs(c).edit().putString("verifier",Base64.encodeToString(salt,Base64.NO_WRAP)+":"+Base64.encodeToString(derive(secret,salt),Base64.NO_WRAP)).commit()
        }.getOrDefault(false)
    }
    fun check(c: Context, secret: String): String? {
        if(SystemClock.elapsedRealtime() < nextAttempt) return "انتظر قليلاً قبل إعادة المحاولة"
        val correct=runCatching {
            val parts=prefs(c).getString("verifier",null)?.split(":") ?: return "القفل غير مفعّل"
            MessageDigest.isEqual(derive(secret.take(128), Base64.decode(parts[0],Base64.NO_WRAP)),Base64.decode(parts[1],Base64.NO_WRAP))
        }.getOrDefault(false)
        if(correct){failures=0;nextAttempt=0;return null}
        failures++
        if(failures>=3) nextAttempt=SystemClock.elapsedRealtime()+((failures-2).coerceAtMost(12)*5_000L)
        return "كلمة المرور غير صحيحة"
    }
    fun disable(c:Context):Boolean=prefs(c).edit().remove("verifier").commit()
    fun protectRecents(c:Context) {
        activity(c)?.window?.let { w ->
            if(enabled(c)) w.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            else w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    @Suppress("DEPRECATION")
    fun canBiometric(c:Context):Boolean=runCatching { c.getSystemService(BiometricManager::class.java)?.canAuthenticate()==BiometricManager.BIOMETRIC_SUCCESS }.getOrDefault(false)
    private fun activity(c:Context):Activity?= when(c){is Activity->c;is ContextWrapper->if(c.baseContext===c)null else activity(c.baseContext);else->null}
    fun authenticate(c:Context,onUnlock:()->Unit,onError:(String)->Unit){
        val a=activity(c) ?: return
        runCatching {
            BiometricPrompt.Builder(a).setTitle("فتح مخزن ئاڤا").setSubtitle("تحقق بالبصمة أو استخدم كلمة مرور التطبيق")
                .setNegativeButton("كلمة المرور",a.mainExecutor){_,_->}
                .build().authenticate(CancellationSignal(),a.mainExecutor,object:BiometricPrompt.AuthenticationCallback(){
                    override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult?) { failures=0;nextAttempt=0;onUnlock() }
                    override fun onAuthenticationError(errorCode:Int,errString:CharSequence?) { onError("استخدم كلمة مرور التطبيق") }
                })
        }.onFailure{onError("البصمة غير متاحة الآن")}
    }
}

@Composable
internal fun AppLockSettings(onChanged:()->Unit={}) {
    val ctx=LocalContext.current
    var active by remember { mutableStateOf(AppLock.enabled(ctx)) }
    var dialog by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)){
            Text("قفل التطبيق",style=MaterialTheme.typography.titleSmall,color=Mk.c.ink)
            Text(if(active)"مفعّل على هذا الجهاز" else "رقم سري أو كلمة مرور، وبصمة الهاتف",style=MaterialTheme.typography.bodySmall,color=Mk.c.inkSoft)
        }
        Switch(active,onCheckedChange={dialog=true})
    }
    if(dialog){
        var secret by remember { mutableStateOf("") }
        var confirmation by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(onDismissRequest={dialog=false},title={Text(if(active)"إلغاء قفل التطبيق" else "تفعيل قفل التطبيق")},
            text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text(if(active)"أدخل كلمة مرور التطبيق لإلغاء القفل." else "أنشئ كلمة مرور أو رقمًا سريًا من 6 خانات على الأقل. احتفظ به في مكان آمن.")
                SecretField(secret,{secret=it;error=null},if(active)"كلمة المرور الحالية" else "كلمة المرور أو الرقم السري")
                if(!active)SecretField(confirmation,{confirmation=it;error=null},"تأكيد كلمة المرور")
                error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
            }},
            confirmButton={TextButton({
                if(active){
                    error=AppLock.check(ctx,secret)
                    if(error==null && AppLock.disable(ctx)){active=false;dialog=false;AppLock.protectRecents(ctx);onChanged()}
                    else if(error==null)error="تعذّر حفظ إعداد القفل"
                }else if(secret.length<6||secret!=confirmation){error="الرقم السري أو التأكيد غير صحيح"}
                else if(AppLock.configure(ctx,secret)){active=true;dialog=false;AppLock.protectRecents(ctx);onChanged()}else error="تعذّر حفظ إعداد القفل"
            }){Text(if(active)"إلغاء القفل" else "تفعيل")}},
            dismissButton={TextButton({dialog=false}){Text("رجوع")}})
    }
}

@Composable
private fun SecretField(value:String,onChange:(String)->Unit,label:String){
    OutlinedTextField(value,{onChange(it.take(128))},Modifier.fillMaxWidth(),singleLine=true,label={Text(label)},visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password))
}

@Composable
internal fun LockedAppScreen(onUnlock:()->Unit){
    MakhzanTheme {
        val ctx=LocalContext.current
        var secret by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        Surface(Modifier.fillMaxSize(),color=Mk.c.bg){
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp),contentAlignment=Alignment.Center){
                Card(Modifier.widthIn(max=420.dp)){
                    Column(Modifier.padding(26.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)){
                        Text("مخزن ئاڤا",style=MaterialTheme.typography.headlineSmall,color=Mk.c.brand)
                        Text("التطبيق مقفل",style=MaterialTheme.typography.titleLarge)
                        Text("أدخل كلمة المرور التي أنشأتها على هذا الجهاز.",textAlign=TextAlign.Center,color=Mk.c.inkSoft)
                        SecretField(secret,{secret=it;error=null},"كلمة المرور أو الرقم السري")
                        error?.let{Text(it,color=Mk.c.neg)}
                        Button(onClick={error=AppLock.check(ctx,secret);if(error==null)onUnlock()},modifier=Modifier.fillMaxWidth(),enabled=secret.isNotBlank()){Text("فتح التطبيق")}
                        if(AppLock.canBiometric(ctx))OutlinedButton(onClick={AppLock.authenticate(ctx,onUnlock){error=it}},modifier=Modifier.fillMaxWidth()){Text("فتح بالبصمة")}
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppLockGate(locked:Boolean,onUnlock:()->Unit,content:@Composable ()->Unit){
    var entered by remember { mutableStateOf(!locked) }
    if(entered)content()
    if(locked){
        Dialog(onDismissRequest={},properties=DialogProperties(dismissOnBackPress=false,dismissOnClickOutside=false,usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)){
            LockedAppScreen { entered=true;onUnlock() }
        }
    }
}
