package com.v2ray.ang.ui.main

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.heightIn

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.HttpUtil
import kotlinx.coroutines.*
import org.json.JSONObject
import java.util.Locale

private data class ExitLocation(val ip: String, val place: String, val flag: String, val provider: String)

private fun lookupExit(locale: Locale): ExitLocation? {
    val url = MmkvManager.decodeSettingsString(AppConfig.PREF_IP_API_URL)
        .takeUnless { it.isNullOrBlank() } ?: AppConfig.IP_API_URL
    val data = JSONObject(HttpUtil.exitInfoJson(url, SettingsManager.getHttpPort(),
        SettingsManager.getSocksUsername(), SettingsManager.getSocksPassword()) ?: return null)
    fun field(vararg names: String) = names.firstNotNullOfOrNull { key ->
        (data.opt(key) as? String)?.trim()?.takeIf { it.isNotBlank() }?.take(100)
    }.orEmpty()
    val ip = field("ip", "clientIp", "ip_addr", "query")
    if (!android.util.Patterns.IP_ADDRESS.matcher(ip).matches()) return null
    val code = listOf(field("country_code"), field("countryCode"),
        data.optJSONObject("location")?.optString("country_code").orEmpty(), field("country"))
        .firstOrNull { it.matches(Regex("[a-zA-Z]{2}")) }?.uppercase(Locale.ROOT).orEmpty()
    val country = if (code.isEmpty()) field("country_name", "country")
        else Locale.Builder().setRegion(code).build().getDisplayCountry(locale)
    val flag = code.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
    val place = listOf(country, field("city", "city_name").ifBlank { field("region") })
        .filter { it.isNotBlank() }.distinct().joinToString(" · ")
    return ExitLocation(ip, place, flag, field("isp", "organization", "org", "asOrganization", "asn_organization"))
}

@Composable
internal fun ExitLocationCard(state: MainUiState) {
    val locale = LocalConfiguration.current.locales[0]
    val fa = locale.language == "fa"
    val active = state.isRunning && !state.connecting && !state.selectedGuid.isNullOrBlank()
    key(active, state.selectedGuid, state.networkRevision, locale) {
        var result by remember { mutableStateOf<ExitLocation?>(null) }
        var loading by remember { mutableStateOf(active) }
        var refresh by remember { mutableIntStateOf(0) }
        LaunchedEffect(refresh) {
            if (!active) return@LaunchedEffect
            if (refresh == 0) delay(700)
            result = withContext(Dispatchers.IO) {
                try { lookupExit(locale) } catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            }
            loading = false
        }

        Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp), shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.animateContentSize().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (fa) "موقعیت IP خروجی" else "Exit IP location", Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall)
                    if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else if (active) TextButton(onClick = { result = null; loading = true; refresh++ }) {
                        Text(if (fa) "تازه‌سازی" else "Refresh")
                    }
                }
                val info = result
                if (info != null) {
                    Text(info.flag + " " + info.place.ifBlank { if (fa) "موقعیت نامشخص" else "Unknown location" })
                    SelectionContainer { Text(info.ip, color = MaterialTheme.colorScheme.primary, fontSize = 17.sp) }
                    if (info.provider.isNotEmpty()) Text(info.provider, style = MaterialTheme.typography.bodySmall)
                } else Text(when {
                    !active -> if (fa) "پس از اتصال نمایش داده می‌شود" else "Available after connecting"
                    loading -> if (fa) "در حال دریافت…" else "Checking…"
                    else -> if (fa) "دریافت اطلاعات ممکن نشد" else "Lookup failed"
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
