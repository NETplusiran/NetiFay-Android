package com.v2ray.ang.ui.main

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R

@Composable
internal fun EmptyServerStore(onPurchase: () -> Unit) {
    val fa = LocalConfiguration.current.locales[0].language == "fa"
    Surface(Modifier.fillMaxWidth().padding(vertical = 12.dp), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(R.drawable.ic_net_servers), null, Modifier.size(36.dp),
                tint = MaterialTheme.colorScheme.primary)
            Text(if (fa) "هنوز سروری اضافه نکرده‌اید" else "No servers yet",
                style = MaterialTheme.typography.titleMedium)
            Text(if (fa) "برای افزودن کانفیگ یا لینک سرور خود، روی دکمهٔ «+» بالای صفحه بزنید.\n\nهمچنین می‌توانید از بخش فروشگاه، سرور اختصاصی خود را دریافت کنید."
                else "Tap + at the top of the screen to add your configuration or server link.\n\nYou can also get a dedicated server from the Store.",
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onPurchase, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                shape = RoundedCornerShape(16.dp)) {
                Icon(painterResource(R.drawable.ic_store_24dp), null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (fa) "ربات خرید و تست سرور پرسرعت" else "Try or buy a server", textAlign = TextAlign.Center)
            }
        }
    }
}
