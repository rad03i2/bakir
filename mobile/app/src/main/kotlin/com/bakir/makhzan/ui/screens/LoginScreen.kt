package com.bakir.makhzan.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.res.painterResource
import com.bakir.makhzan.R
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.presentation.ReceiptBrand
import com.bakir.makhzan.ui.components.Ic
import com.bakir.makhzan.ui.components.MkField
import com.bakir.makhzan.ui.sheets.PrimaryButton
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph

/**
 * شاشة الدخول (إلزامية عند أول تشغيل ولكل مدير أو مشرف): رأس بتدرّج الهوية وشعار المخزن واسم «مخزن ئاڤا»، وتحته بطاقة بحقلين:
 * اسم المستخدم (أو البريد) وكلمة المرور مع عين لإظهارها. لا تسجيل خروج في التطبيق، والحسابات يُنشئها المالك (باكر) فقط.
 * ≡ LoginView.axaml في ويندوز.
 */
@Composable
fun LoginScreen(message: String?, busy: Boolean, onLogin: (String, String) -> Unit, modifier: Modifier = Modifier) {
    val c = Mk.c
    var login by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var visible by rememberSaveable { mutableStateOf(false) }
    val submit = { if (!busy) onLogin(login, password) }

    Box(modifier.fillMaxSize().background(c.bg).imePadding()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            // ---------------------------------------------------------------- الرأس
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 44.dp, bottomEnd = 44.dp))
                    .background(Brush.linearGradient(listOf(c.heroStart, c.heroMid, c.heroEnd))),
            ) {
                Canvas(Modifier.matchParentSize()) {
                    val soft = Color.White.copy(alpha = 0.09f)
                    drawCircle(soft, radius = size.width * 0.42f, center = Offset(size.width * 0.05f, size.height * 0.12f))
                    drawCircle(soft, radius = size.width * 0.30f, center = Offset(size.width * 0.95f, size.height * 0.95f))
                    drawCircle(Color.White.copy(alpha = 0.06f), radius = size.width * 0.18f, center = Offset(size.width * 0.78f, size.height * 0.10f))
                }
                Column(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(top = 36.dp, bottom = 78.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Image(
                        painterResource(R.drawable.ava_logo),
                        contentDescription = null,
                        modifier = Modifier.size(92.dp).shadow(18.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black, spotColor = Color.Black),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(ReceiptBrand.NAME, style = MaterialTheme.typography.headlineLarge, color = Color.White, fontWeight = FontWeight.Bold)
                    Text("توزيع المياه والمشروبات", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
                }
            }

            // ---------------------------------------------------------------- بطاقة الدخول (تتداخل مع الرأس)
            val card = RoundedCornerShape(28.dp)
            Column(
                Modifier.padding(horizontal = 20.dp).offset(y = (-44).dp).fillMaxWidth()
                    .shadow(16.dp, card, ambientColor = c.heroMid.copy(alpha = 0.4f), spotColor = c.heroMid.copy(alpha = 0.4f)).clip(card).background(c.surface).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("تسجيل الدخول", style = MaterialTheme.typography.titleLarge, color = c.ink, fontWeight = FontWeight.Bold)
                Text("أدخل اسم المستخدم وكلمة المرور لفتح بيانات المحل", style = MaterialTheme.typography.bodyMedium, color = c.inkSoft)
                Spacer(Modifier.height(2.dp))
                MkField(
                    login, { login = it }, "اسم المستخدم", Modifier.testTag("login"), leading = Ph.User, numeric = true,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                )
                MkField(
                    password, { password = it }, "كلمة المرور", Modifier.testTag("password"), leading = Ph.LockKey, numeric = true,
                    visual = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    trailing = {
                        Box(Modifier.padding(end = 6.dp).size(40.dp).clip(CircleShape).clickable { visible = !visible }.testTag("toggle-password"), contentAlignment = Alignment.Center) {
                            Ic(if (visible) Ph.EyeSlash else Ph.Eye, size = 22.dp, tint = c.inkSoft)
                        }
                    },
                )
                message?.let {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.negSoft).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Ic(Ph.WarningCircle, size = 22.dp, tint = c.neg)
                        Text(it, Modifier.padding(start = 10.dp), color = c.ink, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                    if (busy) CircularProgressIndicator(color = c.brand, modifier = Modifier.size(36.dp)) else PrimaryButton("دخول", Ph.LockKey, { submit() })
                }
            }
            Text(
                "لا يوجد تسجيل ذاتي: الحسابات يُنشئها مالك المحل. إن نسيت كلمة المرور فاطلب منه إعادة تعيينها.",
                Modifier.padding(horizontal = 36.dp).offset(y = (-22).dp).navigationBarsPadding(),
                style = MaterialTheme.typography.bodySmall, color = c.inkSoft, textAlign = TextAlign.Center,
            )
        }
    }
}
