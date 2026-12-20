package com.almizan.accounting.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.almizan.accounting.data.local.entity.UserEntity
import com.almizan.accounting.data.local.entity.UserRole
import com.almizan.accounting.ui.theme.EmeraldDeep
import com.almizan.accounting.ui.theme.EmeraldPrimary
import com.almizan.accounting.ui.theme.GoldAccent
import com.almizan.accounting.ui.theme.LossRed

@Composable
fun PinLockScreen(
    companyName: String,
    users: List<UserEntity>,
    initialUser: UserEntity?,
    onVerifyPin: (UserEntity, String) -> Boolean
) {
    val activeUsers = remember(users) { users.filter { it.isActive } }
    var selectedUser by remember(initialUser, activeUsers) {
        mutableStateOf(initialUser ?: activeUsers.firstOrNull())
    }
    var pin by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(EmeraldDeep, EmeraldPrimary, Color(0xFF073632))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.White.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.AccountBalance, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(36.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = "نظام الميزان للمحاسبة",
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = companyName,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFCCFBF1)
            )

            Spacer(Modifier.height(22.dp))

            // User selector chips
            if (activeUsers.size > 1) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 18.dp)
                ) {
                    items(activeUsers) { user ->
                        val isSelected = selectedUser?.id == user.id
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = if (isSelected) GoldAccent else Color.White.copy(alpha = 0.14f),
                            modifier = Modifier.clickable {
                                selectedUser = user
                                pin = ""
                                errorText = null
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Person, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "${user.fullName} (${UserRole.labelAr(user.role)})",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = Color(0xFFFDE68A), modifier = Modifier.size(16.dp))
                Text(
                    text = "أدخل رمز المرور (PIN) لـ ${selectedUser?.fullName ?: "المستخدم"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White
                )
            }

            Spacer(Modifier.height(16.dp))

            // PIN dots
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(4) { idx ->
                    val filled = idx < pin.length
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(if (filled) GoldAccent else Color.White.copy(alpha = 0.25f))
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = errorText ?: "الرمز الافتراضي للمدير: 1234",
                style = MaterialTheme.typography.bodySmall,
                color = if (errorText != null) Color(0xFFFCA5A5) else Color.White.copy(alpha = 0.65f)
            )

            Spacer(Modifier.height(22.dp))

            // Numeric Keypad
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("C", "0", "DEL")
            )
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        row.forEach { key ->
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .clickable {
                                        errorText = null
                                        when (key) {
                                            "C" -> pin = ""
                                            "DEL" -> if (pin.isNotEmpty()) pin = pin.dropLast(1)
                                            else -> {
                                                if (pin.length < 4) {
                                                    pin += key
                                                    if (pin.length == 4 && selectedUser != null) {
                                                        val ok = onVerifyPin(selectedUser!!, pin)
                                                        if (!ok) {
                                                            errorText = "رمز المرور غير صحيح، حاول مرة أخرى"
                                                            pin = ""
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (key == "DEL") {
                                    Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "حذف", tint = Color.White)
                                } else {
                                    Text(
                                        text = if (key == "C") "مسح" else key,
                                        color = if (key == "C") Color(0xFFFDE68A) else Color.White,
                                        fontSize = if (key == "C") 14.sp else 24.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
