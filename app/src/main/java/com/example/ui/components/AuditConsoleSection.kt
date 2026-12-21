package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.AuditLogEntry
import com.example.engine.AuditSeverity
import com.example.ui.theme.ApexColors
import com.example.ui.theme.MonoTabularStyle
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneOffset.UTC)

private fun severityColor(sev: AuditSeverity): Color = when (sev) {
    AuditSeverity.CRITICAL -> ApexColors.CrimsonSoft
    AuditSeverity.WARNING -> ApexColors.GoldPrimary
    AuditSeverity.EXECUTION -> ApexColors.EmeraldText
    AuditSeverity.SIGNAL -> ApexColors.ZincText
    AuditSeverity.INFO -> ApexColors.ZincMuted
}

@Composable
fun AuditConsoleSection(
    logs: List<AuditLogEntry>,
    modifier: Modifier = Modifier
) {
    var filterSeverity by remember { mutableStateOf<AuditSeverity?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    val filtered = remember(logs, filterSeverity, searchQuery) {
        val q = searchQuery.trim().lowercase()
        logs.filter { entry ->
            if (filterSeverity != null && entry.severity != filterSeverity) return@filter false
            if (q.isNotEmpty() &&
                !entry.symbol.lowercase().contains(q) &&
                !entry.category.lowercase().contains(q) &&
                !entry.message.lowercase().contains(q)
            ) {
                return@filter false
            }
            true
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ApexColors.MahoganySurface,
        border = BorderStroke(1.dp, ApexColors.BorderCard),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Consola de Auditoría en Vivo",
                    style = MaterialTheme.typography.titleMedium,
                    color = ApexColors.GoldPrimary
                )
                Text(
                    text = "Registro de rupturas, rechazos, Toxic Flow, TP1 cachín, Trailing Stop y alertas STALE",
                    style = MaterialTheme.typography.bodySmall,
                    color = ApexColors.ZincMuted
                )

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Filtrar símbolo o evento...", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ApexColors.BrassAccent,
                        unfocusedBorderColor = ApexColors.BorderInput,
                        focusedContainerColor = ApexColors.ObsidianBg,
                        unfocusedContainerColor = ApexColors.ObsidianBg,
                        focusedTextColor = ApexColors.ZincText,
                        unfocusedTextColor = ApexColors.ZincText,
                        focusedPlaceholderColor = ApexColors.ZincDim,
                        unfocusedPlaceholderColor = ApexColors.ZincDim
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audit_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val options: List<Pair<AuditSeverity?, String>> = listOf(
                        null to "Todos",
                        AuditSeverity.EXECUTION to "EXECUTION",
                        AuditSeverity.SIGNAL to "SIGNAL",
                        AuditSeverity.WARNING to "WARNING",
                        AuditSeverity.CRITICAL to "CRITICAL"
                    )
                    options.forEach { (sev, label) ->
                        FilterChip(
                            selected = filterSeverity == sev,
                            onClick = { filterSeverity = sev },
                            label = {
                                Text(
                                    text = label,
                                    style = MonoTabularStyle.copy(fontSize = 11.sp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ApexColors.CrimsonBg,
                                selectedLabelColor = Color.White,
                                containerColor = ApexColors.ObsidianBg,
                                labelColor = ApexColors.ZincMuted
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = filterSeverity == sev,
                                borderColor = ApexColors.BorderSubtle,
                                selectedBorderColor = ApexColors.CrimsonBg
                            ),
                            modifier = Modifier.testTag("audit_filter_${label.lowercase()}")
                        )
                    }
                }
            }

            HorizontalDivider(color = ApexColors.BorderDivider)

            if (filtered.isEmpty()) {
                Text(
                    text = "Sin eventos registrados para el filtro seleccionado.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ApexColors.ZincDim,
                    modifier = Modifier.padding(24.dp)
                )
            } else {
                Column(modifier = Modifier.fillMaxWidth()) {
                    filtered.forEachIndexed { idx, entry ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (idx % 2 == 0) ApexColors.MahoganySurface else Color(0xFF171014)
                                )
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = timeFormatter.format(Instant.ofEpochMilli(entry.timestamp)),
                                    style = MonoTabularStyle.copy(fontSize = 10.5.sp),
                                    color = ApexColors.ZincDim
                                )
                                Text(
                                    text = entry.symbol,
                                    style = MonoTabularStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                    color = ApexColors.GoldPrimary
                                )
                                Text(
                                    text = entry.category,
                                    style = MonoTabularStyle.copy(fontSize = 10.5.sp),
                                    color = ApexColors.ZincMuted,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = entry.severity.name,
                                    style = MonoTabularStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                    color = severityColor(entry.severity)
                                )
                            }
                            Text(
                                text = entry.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = ApexColors.ZincText
                            )
                        }
                        if (idx < filtered.lastIndex) {
                            HorizontalDivider(color = ApexColors.RowDivider)
                        }
                    }
                }
            }
        }
    }
}
