package com.almizan.accounting.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.almizan.accounting.data.local.entity.CompanySettingsEntity
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.ui.theme.EmeraldDeep
import com.almizan.accounting.ui.theme.EmeraldPrimary
import com.almizan.accounting.util.QrCodeGenerator

/**
 * Compact scannable Telegram / Channel QR tile displayed at the top of the app header.
 * Tapping opens a crisp full-size scannable QR modal for customers at the counter.
 */
@Composable
fun TopChannelQrBadge(
    settings: CompanySettingsEntity,
    onConfigureClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showFullQr by remember { mutableStateOf(false) }
    val normalizedUrl = remember(settings.qrChannelUrl) {
        AccountingCalculator.normalizeChannelUrl(settings.qrChannelUrl)
    }
    val qrBitmap = remember(normalizedUrl) {
        if (normalizedUrl.isNotBlank()) QrCodeGenerator.generateQrBitmap(normalizedUrl, 280) else null
    }

    if (qrBitmap != null) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color.White,
            shadowElevation = 3.dp,
            modifier = modifier.clickable { showFullQr = true }
        ) {
            Column(
                modifier = Modifier.padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    bitmap = qrBitmap.asImageBitmap(),
                    contentDescription = settings.qrChannelLabel,
                    modifier = Modifier.size(54.dp)
                )
                Text(
                    text = settings.qrChannelLabel.ifBlank { "التلغرام" },
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldDeep,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    } else {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color.White.copy(alpha = 0.14f),
            modifier = modifier.clickable(onClick = onConfigureClick)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.QrCode2, contentDescription = null, tint = Color(0xFFFDE68A), modifier = Modifier.size(26.dp))
                Text(
                    text = "QR التلغرام",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    if (showFullQr && qrBitmap != null) {
        AlertDialog(
            onDismissRequest = { showFullQr = false },
            title = {
                Text(
                    text = settings.qrChannelLabel.ifBlank { "قناة التلغرام" },
                    fontWeight = FontWeight.Bold,
                    color = EmeraldPrimary
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = settings.companyName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(12.dp)
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR Code",
                            modifier = Modifier.size(220.dp)
                        )
                    }
                    Text(
                        text = normalizedUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            },
            confirmButton = {
                Button(onClick = { showFullQr = false }) { Text("إغلاق") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showFullQr = false
                    onConfigureClick()
                }) {
                    Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تعديل الرابط")
                }
            }
        )
    }
}
