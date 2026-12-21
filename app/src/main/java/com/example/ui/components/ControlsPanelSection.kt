package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.EngineConfig
import com.example.ui.theme.ApexColors
import com.example.ui.theme.MonoTabularStyle

@Composable
fun ControlsPanelSection(
    config: EngineConfig,
    statusBanner: String?,
    onSave: (
        riskPct: Double,
        maxOpenPositions: Int,
        maxTotalRiskPct: Double,
        breakoutAtrMult: Double,
        rvolMin: Double,
        deltaOiMinPct: Double,
        pullbackExpirationBars: Int,
        barrierCooldownBars: Int
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    var riskPct by remember { mutableStateOf(config.riskPct.toString()) }
    var maxOpenPositions by remember { mutableStateOf(config.maxOpenPositions.toString()) }
    var maxTotalRiskPct by remember { mutableStateOf(config.maxTotalRiskPct.toString()) }
    var breakoutAtrMult by remember { mutableStateOf(config.breakoutAtrMult.toString()) }
    var rvolMin by remember { mutableStateOf(config.rvolMin.toString()) }
    var deltaOiMinPct by remember { mutableStateOf(config.deltaOiMinPct.toString()) }
    var pullbackExp by remember { mutableStateOf(config.pullbackExpirationBars.toString()) }
    var barrierCooldown by remember { mutableStateOf(config.barrierCooldownBars.toString()) }

    LaunchedEffect(config) {
        riskPct = config.riskPct.toString()
        maxOpenPositions = config.maxOpenPositions.toString()
        maxTotalRiskPct = config.maxTotalRiskPct.toString()
        breakoutAtrMult = config.breakoutAtrMult.toString()
        rvolMin = config.rvolMin.toString()
        deltaOiMinPct = config.deltaOiMinPct.toString()
        pullbackExp = config.pullbackExpirationBars.toString()
        barrierCooldown = config.barrierCooldownBars.toString()
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ApexColors.MahoganySurface,
        border = BorderStroke(1.dp, ApexColors.BorderCard),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Parámetros de Riesgo y Filtros Institucionales",
                    style = MaterialTheme.typography.headlineSmall,
                    color = ApexColors.GoldPrimary
                )
                Text(
                    text = "Todos los cambios se aplican atómicamente en el motor local y se persisten en almacenamiento del dispositivo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ApexColors.ZincMuted
                )
            }

            HorizontalDivider(color = ApexColors.BorderDivider)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ParamField("Riesgo por Trade (%)", riskPct, { riskPct = it }, true, "input_risk_pct", Modifier.weight(1f))
                ParamField("maxOpenPositions", maxOpenPositions, { maxOpenPositions = it }, false, "input_max_open_pos", Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ParamField("maxTotalRiskPct (%)", maxTotalRiskPct, { maxTotalRiskPct = it }, true, "input_max_total_risk", Modifier.weight(1f))
                ParamField("Umbral Ruptura (x ATR)", breakoutAtrMult, { breakoutAtrMult = it }, true, "input_breakout_atr", Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ParamField("Umbral RVOL mínimo", rvolMin, { rvolMin = it }, true, "input_rvol_min", Modifier.weight(1f))
                ParamField("Umbral ΔOI% mínimo (+%)", deltaOiMinPct, { deltaOiMinPct = it }, true, "input_delta_oi", Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ParamField("Expiración Pullback (velas)", pullbackExp, { pullbackExp = it }, false, "input_pullback_exp", Modifier.weight(1f))
                ParamField("Cooldown Barrera L (velas)", barrierCooldown, { barrierCooldown = it }, false, "input_barrier_cooldown", Modifier.weight(1f))
            }

            Text(
                text = statusBanner ?: "Filtros fijos de seguridad: Eficiencia cuerpo >= 60%, Short Squeeze < -0.5% ΔOI, Toxic Flow > 1.2x ATR.",
                style = MaterialTheme.typography.bodySmall,
                color = if (statusBanner != null) ApexColors.EmeraldText else ApexColors.ZincMuted
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        onSave(
                            riskPct.toDoubleOrNull() ?: config.riskPct,
                            maxOpenPositions.toIntOrNull() ?: config.maxOpenPositions,
                            maxTotalRiskPct.toDoubleOrNull() ?: config.maxTotalRiskPct,
                            breakoutAtrMult.toDoubleOrNull() ?: config.breakoutAtrMult,
                            rvolMin.toDoubleOrNull() ?: config.rvolMin,
                            deltaOiMinPct.toDoubleOrNull() ?: config.deltaOiMinPct,
                            pullbackExp.toIntOrNull() ?: config.pullbackExpirationBars,
                            barrierCooldown.toIntOrNull() ?: config.barrierCooldownBars
                        )
                    },
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ApexColors.CrimsonBg,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("save_parameters_button")
                ) {
                    Text(
                        text = "Guardar Parámetros",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun ParamField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    decimal: Boolean,
    tag: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = ApexColors.ZincLight
        )
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = MonoTabularStyle.copy(fontSize = 14.sp, color = Color.White),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ApexColors.BrassAccent,
                unfocusedBorderColor = ApexColors.BorderInput,
                focusedContainerColor = ApexColors.ObsidianBg,
                unfocusedContainerColor = ApexColors.ObsidianBg,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(tag)
        )
    }
}
