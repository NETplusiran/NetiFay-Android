package com.v2ray.ang.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ServerSheet(
    title: String,
    dismiss: () -> Unit,
    visibleRows: Int,
    back: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    // Keep the expanded anchor independent of list remeasurement and submenu changes.
    val configuration = LocalConfiguration.current
    val rows = remember { visibleRows }
    val height = minOf(configuration.screenHeightDp.dp * .88f, 124.dp + 65.dp * rows)
    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = 480.dp,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = Color(0x55061A36),
        dragHandle = null
    ) {
        Column(Modifier.fillMaxWidth().height(height).navigationBarsPadding().padding(horizontal = 22.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 60.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (back != null) IconButton(onClick = back) {
                    Icon(painterResource(R.drawable.ic_arrow_back_24dp), stringResource(R.string.acc_back))
                }
                Text(title, Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = dismiss) {
                    Icon(painterResource(R.drawable.ic_add_24dp), stringResource(R.string.net_close),
                        Modifier.size(26.dp).rotate(45f))
                }
            }
            androidx.compose.runtime.key(title) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                    content = content)
            }
        }
    }
}

@Composable
internal fun SheetOption(
    label: Int, icon: Int? = null, danger: Boolean = false,
    checked: Boolean? = null, action: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    HorizontalDivider(color = colors.outlineVariant)
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = action)
        .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(22.dp),
            tint = if (danger) colors.error else colors.primary)
        Text(stringResource(label), Modifier.weight(1f), fontSize = 14.sp,
            color = if (danger) colors.error else colors.onSurface)
        if (checked != null) Switch(checked = checked, onCheckedChange = null)
        else Icon(painterResource(R.drawable.ic_net_forward), null, Modifier.size(20.dp),
            tint = if (danger) colors.error else colors.onSurfaceVariant)
    }
}
