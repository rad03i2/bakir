package com.bakir.makhzan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.ui.components.Ic
import com.bakir.makhzan.ui.components.MkField
import com.bakir.makhzan.ui.sheets.PrimaryButton
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph

/** شاشة الدخول: اسم المستخدم (أو البريد) وكلمة المرور. الحسابات يُنشئها مدير المحل فقط. */
@Composable
fun LoginScreen(message: String?, busy: Boolean, onLogin: (String, String) -> Unit, modifier: Modifier = Modifier) {
    val c = Mk.c
    var login by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    Box(modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding().imePadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(24.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val shape = RoundedCornerShape(26.dp)
            Box(
                Modifier.size(84.dp).shadow(14.dp, shape, ambientColor = c.heroMid, spotColor = c.heroMid).clip(shape)
                    .background(Brush.linearGradient(listOf(c.heroStart, c.heroMid, c.heroEnd))),
                contentAlignment = Alignment.Center,
            ) { Ic(Ph.StorefrontFill, size = 44.dp, tint = Color.White) }
            Text("المخزن", style = MaterialTheme.typography.headlineLarge, color = c.ink)
            Text("سجّل الدخول للوصول إلى بيانات المحل", style = MaterialTheme.typography.bodyMedium, color = c.inkSoft)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MkField(login, { login = it }, "اسم المستخدم أو البريد", leading = Ph.User, numeric = true, keyboard = KeyboardOptions(keyboardType = KeyboardType.Email))
                MkField(password, { password = it }, "كلمة المرور", leading = Ph.LockKey, numeric = true, visual = PasswordVisualTransformation(), keyboard = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
            message?.let {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.negSoft).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic(Ph.WarningCircle, size = 22.dp, tint = c.neg)
                    Text(it, Modifier.padding(start = 10.dp), color = c.ink, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (busy) CircularProgressIndicator(color = c.brand) else PrimaryButton("تسجيل الدخول", Ph.LockKey, { onLogin(login, password) })
            Text(
                "لا يوجد تسجيل ذاتي: الحسابات يُنشئها مدير المحل. للمساعدة اطلب منه إعادة تعيين كلمة المرور.",
                style = MaterialTheme.typography.bodySmall, color = c.inkSoft, textAlign = TextAlign.Center,
            )
        }
    }
}
