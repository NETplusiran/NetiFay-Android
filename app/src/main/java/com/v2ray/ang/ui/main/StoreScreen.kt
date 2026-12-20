package com.v2ray.ang.ui.main

import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlin.math.sin
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R

@Composable
internal fun StoreScreen(modifier: Modifier, onPurchase: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Surface(shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                StoreArtwork()
                Text(stringResource(R.string.net_shop_title), fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(stringResource(R.string.net_shop_info), Modifier.padding(vertical = 14.dp),
                    color = colors.onSurfaceVariant, textAlign = TextAlign.Center, lineHeight = 26.sp)
                Button(onClick = onPurchase, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    shape = RoundedCornerShape(16.dp)) { Text(stringResource(R.string.net_shop_bot)) }
                Text("@" + AppConfig.NETIFAY_STORE_URL.substringAfterLast('/'), Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        Text(stringResource(R.string.shop_faq), Modifier.padding(horizontal = 6.dp),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Surface(shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth()) {
                storeQuestions.forEachIndexed { index, (question, answer) ->
                    if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                        color = colors.outlineVariant.copy(alpha = .5f))
                    var open by rememberSaveable { mutableStateOf(false) }
                    val angle by animateFloatAsState(if (open) 180f else 0f, label = "FAQ arrow")
                    val status = stringResource(if (open) R.string.shop_open else R.string.shop_closed)
                    Row(Modifier.fillMaxWidth().semantics { stateDescription = status }
                        .clickable(role = Role.Button) { open = !open }
                        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(question), Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Icon(painterResource(R.drawable.ic_srv_expand), null,
                            Modifier.padding(start = 8.dp).size(20.dp).graphicsLayer { rotationZ = angle },
                            tint = colors.primary)
                    }
                    AnimatedVisibility(visible = open) {
                        Text(stringResource(answer), Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp),
                            style = MaterialTheme.typography.bodyMedium, lineHeight = 24.sp,
                            color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private val storeQuestions = listOf(
    R.string.shop_quality to R.string.shop_quality_info,
    R.string.shop_uses to R.string.shop_uses_info,
    R.string.shop_ip to R.string.shop_ip_info,
    R.string.shop_trial to R.string.shop_trial_info,
    R.string.net_shop_help to R.string.net_shop_steps,
    R.string.shop_usage to R.string.shop_usage_info,
    R.string.shop_refresh to R.string.shop_refresh_info
)

// Alternating sides, with each destination visited once per cycle.
private val storeApps = listOf(
    R.drawable.ic_shop_instagram, R.drawable.ic_shop_gpt,
    R.drawable.ic_shop_claude, R.drawable.ic_telegram_24dp,
    R.drawable.ic_shop_coin, R.drawable.ic_shop_game
)
private val storeRows = listOf(-1, 1, 0, -1, 1, 0)

private fun arrival(phase: Float, index: Int): Float {
    val t = ((phase + storeApps.size - index - .68f) % storeApps.size / .48f).coerceIn(0f, 1f)
    return sin(t * 3.1415927f).coerceAtLeast(0f)
}

@Composable
private fun StoreArtwork() {
    val dark = com.v2ray.ang.ui.compose.LocalDarkTheme.current
    val blue = if (dark) Color(0xFF66CFFF) else Color(0xFF1474F5)
    val tile = if (dark) Color(0xFF142941) else Color.White
    val ink = if (dark) Color(0xFFE0EEFF) else Color(0xFF162B45)
    val motion = rememberInfiniteTransition(label = "NetiFay connections")
    val phase by motion.animateFloat(0f, storeApps.size.toFloat(),
        infiniteRepeatable(tween(7200, easing = LinearEasing)), label = "Outgoing light")
    BoxWithConstraints(Modifier.widthIn(max = 440.dp).fillMaxWidth().height(196.dp),
        contentAlignment = Alignment.Center) {
        val spread = (maxWidth / 2 - 28.dp).coerceAtLeast(0.dp)
        val logoSize = (maxWidth * .26f).coerceIn(48.dp, 80.dp)
        val tileSize = (maxWidth * .145f).coerceIn(32.dp, 42.dp)
        val pitch = 55.dp
        Box(Modifier.matchParentSize().drawWithCache {
            val hub = Offset(size.width / 2f, size.height / 2f)
            val halo = Brush.radialGradient(listOf(blue.copy(alpha = .21f), blue.copy(alpha = 0f)),
                hub, logoSize.toPx() * 1.18f)
            val start = logoSize.toPx() * .46f
            val end = (spread.toPx() - tileSize.toPx() / 2 - 3.dp.toPx()).coerceAtLeast(start)
            // Sample the same cubic curve for the stationary wire and moving light.
            fun point(i: Int, t: Float): Offset {
                val side = if (i % 2 == 0) -1 else 1
                val row = storeRows[i]
                val smooth = t * t * (3f - 2f * t)
                return hub + Offset(side * (start + (end - start) * t),
                    row * (logoSize.toPx() * .22f * (1f - smooth) + pitch.toPx() * smooth))
            }
            val paths = storeApps.indices.map { i ->
                Path().apply {
                    val a = point(i, 0f)
                    val b = point(i, 1f)
                    moveTo(a.x, a.y)
                    cubicTo(a.x + (b.x - a.x) / 3, a.y, b.x - (b.x - a.x) / 3, b.y, b.x, b.y)
                }
            }
            val wire = Stroke(1.dp.toPx())
            onDrawBehind {
                drawCircle(halo, logoSize.toPx() * 1.18f)
                val frame = phase
                paths.forEachIndexed { i, path ->
                    drawPath(path, blue.copy(alpha = if (dark) .32f else .22f), style = wire)
                    drawCircle(blue.copy(alpha = .7f), 1.8.dp.toPx(), point(i, 1f))
                    val hit = arrival(frame, i)
                    if (hit > 0f) drawCircle(blue.copy(alpha = .15f * hit), tileSize.toPx() * .73f,
                        Offset(hub.x + (if (i % 2 == 0) -spread.toPx() else spread.toPx()),
                            hub.y + storeRows[i] * pitch.toPx()))
                }
                val lane = frame.toInt() % paths.size
                val t = (frame % 1f / .84f).coerceAtMost(1f)
                val fade = minOf(1f, t * 10f, (1f - t) * 10f)
                if (fade > 0f) {
                    for (step in 1..16) {
                        val tail = (t - (17 - step) * .022f).coerceAtLeast(0f)
                        drawLine(blue.copy(alpha = fade * step / 18f), point(lane, tail),
                            point(lane, minOf(t, tail + .024f)), 2.dp.toPx())
                    }
                    val head = point(lane, t)
                    drawCircle(blue.copy(alpha = .16f * fade), 7.dp.toPx(), head)
                    drawCircle(blue.copy(alpha = fade), 3.5.dp.toPx(), head)
                    drawCircle(Color.White.copy(alpha = fade), 1.6.dp.toPx(), head)
                }
            }
        })
        storeApps.forEachIndexed { i, icon ->
            val shape = RoundedCornerShape(30)
            Box(Modifier.absoluteOffset(if (i % 2 == 0) -spread else spread, pitch * storeRows[i])
                .size(tileSize).graphicsLayer {
                    val scale = 1f + .085f * arrival(phase, i)
                    scaleX = scale
                    scaleY = scale
                }.shadow(4.dp, shape).background(tile, shape)
                .drawBehind {
                    val hit = arrival(phase, i)
                    if (hit > 0f) drawRoundRect(blue.copy(alpha = hit * .16f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * .3f))
                }.border(1.dp, blue.copy(alpha = .12f), shape),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), null, Modifier.fillMaxSize(.58f), tint = ink)
            }
        }
        val shape = RoundedCornerShape(28)
        Box(Modifier.size(logoSize).shadow(9.dp, shape, ambientColor = blue, spotColor = blue)
            .background(Brush.verticalGradient(listOf(Color(0xFF54C6FF), Color(0xFF177BFF), Color(0xFF0748D9))), shape)
            .border(1.dp, Color.White.copy(alpha = .55f), shape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_shop_netifay), null, Modifier.fillMaxSize(.67f), tint = Color.White)
        }
    }
}
