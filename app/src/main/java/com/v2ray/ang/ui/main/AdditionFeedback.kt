package com.v2ray.ang.ui.main

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import com.v2ray.ang.dto.LocateTarget

internal val LocalAddition = compositionLocalOf<LocateTarget?> { null }

@Composable
internal fun Modifier.additionPulse(server: String? = null, group: String? = null): Modifier {
    val target = LocalAddition.current ?: return this
    if (if (target.serverGuid.isEmpty()) group != target.groupId else server != target.serverGuid) return this
    val opacity = remember(target) { Animatable(0f) }
    val tint = MaterialTheme.colorScheme.primary
    LaunchedEffect(target) {
        repeat(3) {
            opacity.animateTo(.24f, tween(320))
            opacity.animateTo(0f, tween(680))
        }
    }
    return drawWithContent {
        drawContent()
        drawRect(tint.copy(alpha = opacity.value))
    }
}
