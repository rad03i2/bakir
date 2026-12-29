package com.bakir.makhzan.ui.sheets

import com.bakir.makhzan.core.logic.Phone
import androidx.compose.ui.text.style.TextDirection
import android.Manifest
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class PhoneContact(val name: String, val number: String)

@Composable
internal fun ContactPhonePicker(onSelect: (String) -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var contacts by remember { mutableStateOf<List<PhoneContact>?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        open = granted
    }
    TextButton(onClick = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) { open = true; denied = false }
        else permission.launch(Manifest.permission.READ_CONTACTS)
    }) { Text("جلب من جهات الاتصال") }
    if (denied) Text("لم يُسمح بالوصول إلى جهات الاتصال. يمكنك إدخال الرقم يدوياً.", style = MaterialTheme.typography.bodySmall)
    if (open) {
        LaunchedEffect(Unit) {
            query = ""
            contacts = withContext(Dispatchers.IO) {
                runCatching {
                    val rows = mutableListOf<PhoneContact>()
                    context.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,ContactsContract.CommonDataKinds.Phone.NUMBER),
                        null,null,ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME+" ASC")?.use { cursor ->
                        while(cursor.moveToNext()) {
                            val number=Phone.local(cursor.getString(1)?.substringBefore(',')?.substringBefore(';'))
                            if(number.isNotBlank()) rows.add(PhoneContact(cursor.getString(0).orEmpty(),number))
                        }
                    }
                    rows.distinct()
                }.getOrDefault(emptyList())
            }
        }
        AlertDialog(onDismissRequest = { open = false; contacts = null }, title = { Text("جهات الاتصال") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("بحث بالاسم أو الرقم")})
                val numberQuery=Phone.local(query)
                val list=contacts?.filter { it.name.contains(query,ignoreCase=true)||numberQuery.isNotEmpty()&&it.number.contains(numberQuery) }
                if(list==null) CircularProgressIndicator()
                else if(list.isEmpty()) Text("لا توجد جهات اتصال مطابقة")
                else LazyColumn(Modifier.heightIn(max=340.dp)) {
                    items(list) { contact ->
                        Column(Modifier.fillMaxWidth().clickable { onSelect(contact.number); open=false; contacts=null }.padding(vertical=10.dp)) {
                            Text(contact.name.ifBlank { "بدون اسم" },style=MaterialTheme.typography.titleSmall)
                            Text(contact.number,style=MaterialTheme.typography.bodySmall.copy(textDirection=TextDirection.Ltr))
                        }
                        HorizontalDivider()
                    }
                }
            } }, confirmButton={ TextButton({open=false;contacts=null}) {Text("إغلاق")} })
    }
}
