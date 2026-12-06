package com.ttomoney.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object LedgerSpace {
    val tight = 4.dp
    val related = 8.dp
    val row = 12.dp
    val gutter = 20.dp
    val section = 24.dp
    val target = 48.dp
}

internal val LedgerDarkSurface = Color(0xFF161A17)

internal object LedgerType {
    val section = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
    val title = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val caption = TextStyle(fontSize = 12.sp, lineHeight = 18.sp)
    val amount = TextStyle(
        fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum",
    )
    val total = amount.copy(fontSize = 24.sp, lineHeight = 30.sp)
    val display = amount.copy(fontSize = 42.sp, lineHeight = 50.sp, letterSpacing = (-1).sp)
}

@Composable
internal fun LedgerChoices(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(modifier.selectableGroup()) {
        HorizontalDivider(Modifier.align(Alignment.BottomCenter))
        Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { index, label ->
                val selected = selectedIndex == index
                Column(
                    Modifier.weight(1f).selectable(selected, enabled = enabled, role = Role.Tab) { onSelect(index) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().heightIn(min = LedgerSpace.target - 2.dp)
                        .padding(horizontal = LedgerSpace.tight, vertical = LedgerSpace.tight),
                        contentAlignment = Alignment.Center) {
                        Text(label, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box(Modifier.fillMaxWidth().height(2.dp)
                        .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent))
                }
            }
        }
    }
}
