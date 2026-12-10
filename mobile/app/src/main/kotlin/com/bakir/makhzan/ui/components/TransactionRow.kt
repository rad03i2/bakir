package com.bakir.makhzan.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.presentation.TransactionItem
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph

/**
 * صف حركة موحّد (الرئيسية وصفحة الحركات): أيقونة اتجاه (شراء نيلي ↙ / بيع أخضر ↗)،
 * المنتج والكمية × السعر، والإجمالي بإشارة (+ للبيع، − للشراء).
 */
@Composable
fun TransactionRow(item: TransactionItem, modifier: Modifier = Modifier, showDate: Boolean = false, onClick: (() -> Unit)? = null, showFinance: Boolean = true) {
    val masked = !showFinance && item.isBuy // سعر الشراء مخفي عمّن لا يملك finance.view
    val c = Mk.c
    val tint = if (item.isBuy) c.purchase else c.sale
    val soft = if (item.isBuy) c.purchaseSoft else c.saleSoft
    val icon = if (item.isBuy) Ph.ArrowDownLeft else Ph.ArrowUpRight
    Row(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon, tint, soft, size = 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(item.productName, style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = buildString {
                if (masked) append(item.qtyText) else append(item.qtyText).append(" × ").append(item.priceText)
                if (showDate) append("  ·  ").append(com.bakir.makhzan.presentation.Display.ltr(item.model.date.toString()))
                if (item.model.party.isNotBlank()) append("  ·  ").append(item.model.party)
            }
            Text(sub, style = MaterialTheme.typography.bodySmall, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            if (!masked) NumText(
                (if (item.isBuy) "−" else "+") + item.totalText, textAlign = TextAlign.Right,
                color = if (item.isBuy) c.ink else c.sale, fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(item.typeText, style = MaterialTheme.typography.labelSmall, color = tint)
        }
    }
}
