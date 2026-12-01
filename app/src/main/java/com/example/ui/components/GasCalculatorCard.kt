package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.preferences.BusinessSettings
import com.example.domain.GasCylinderType
import com.example.domain.PricingCalculator

val OVEN_TEMP_PRESETS = listOf(150, 180, 200, 220, 250)
val GAS_CONSUMPTION_PRESETS_180 = listOf(150.0, 200.0, 250.0)

@Composable
fun GasCalculationFichaCard(
    recipeId: Long,
    initialGasMinutes: Int,
    initialOvenTempCelsius: Int,
    settings: BusinessSettings,
    onApplyGasUpdate: (
        gasMinutes: Int,
        ovenTempCelsius: Int,
        cylinderType: GasCylinderType,
        cylinderPrice: Double,
        gramsPer30MinAt180: Double
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedCylinder by remember(settings.gasCylinderType) {
        mutableStateOf(settings.gasCylinderType)
    }
    var cylinderPriceText by remember(settings.gasCylinderPrice) {
        mutableStateOf(
            if (settings.gasCylinderPrice % 1.0 == 0.0) {
                settings.gasCylinderPrice.toLong().toString()
            } else {
                settings.gasCylinderPrice.toString()
            }
        )
    }
    var baseGramsAt180 by remember(settings.gasGramsPer30MinAt180) {
        mutableDoubleStateOf(settings.gasGramsPer30MinAt180)
    }
    var ovenTempText by remember(recipeId, initialOvenTempCelsius) {
        mutableStateOf(initialOvenTempCelsius.toString())
    }
    var gasMinutesText by remember(recipeId, initialGasMinutes) {
        mutableStateOf(initialGasMinutes.toString())
    }

    val parsedPrice = cylinderPriceText.replace(',', '.').toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val parsedTemp = ovenTempText.toIntOrNull()?.coerceIn(100, 320) ?: 180
    val parsedMinutes = gasMinutesText.toIntOrNull()?.coerceAtLeast(0) ?: 0

    val preview = PricingCalculator.calculateGasConsumption(
        cylinderPrice = parsedPrice,
        cylinderType = selectedCylinder,
        ovenTempCelsius = parsedTemp,
        minutes = parsedMinutes,
        baseGramsPer30MinAt180 = baseGramsAt180
    )

    val hasPendingChanges =
        selectedCylinder != settings.gasCylinderType ||
            kotlin.math.abs(parsedPrice - settings.gasCylinderPrice) > 0.001 ||
            kotlin.math.abs(baseGramsAt180 - settings.gasGramsPer30MinAt180) > 0.1 ||
            parsedTemp != initialOvenTempCelsius ||
            parsedMinutes != initialGasMinutes

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("gas_calculation_card")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.LocalFireDepartment,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = "Consumo de Gás de Cozinha",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Referência forno a 180°C: 150g a 250g a cada 30 min",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Tipo de botijão no mercado", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(GasCylinderType.entries) { type ->
                        val selected = type == selectedCylinder
                        FilterChip(
                            selected = selected,
                            onClick = { selectedCylinder = type },
                            label = { Text(type.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.testTag("cylinder_chip_${type.code}")
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = cylinderPriceText,
                    onValueChange = { cylinderPriceText = it },
                    label = { Text("Valor do botijão (R$)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1.2f)
                        .testTag("ficha_cylinder_price_input")
                )
                OutlinedTextField(
                    value = gasMinutesText,
                    onValueChange = { gasMinutesText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Uso do gás (min)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ficha_gas_minutes_input")
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Temperatura do forno (°C)", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "${PricingCalculator.formatQuantity(preview.gramsPer30Min)}g / 30 min",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(OVEN_TEMP_PRESETS) { preset ->
                            FilterChip(
                                selected = parsedTemp == preset,
                                onClick = { ovenTempText = preset.toString() },
                                label = { Text("${preset}°C") },
                                modifier = Modifier.testTag("ficha_temp_chip_$preset")
                            )
                        }
                    }
                    OutlinedTextField(
                        value = ovenTempText,
                        onValueChange = { ovenTempText = it.filter { ch -> ch.isDigit() }.take(3) },
                        label = { Text("°C") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .width(78.dp)
                            .testTag("ficha_oven_temp_input")
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Média de consumo a 180°C (em 30 min)", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GAS_CONSUMPTION_PRESETS_180.forEach { grams ->
                        val label = when (grams.toInt()) {
                            150 -> "150g (Econ.)"
                            200 -> "200g (Médio)"
                            else -> "250g (Alto)"
                        }
                        FilterChip(
                            selected = kotlin.math.abs(baseGramsAt180 - grams) < 1.0,
                            onClick = { baseGramsAt180 = grams },
                            label = { Text(label) }
                        )
                    }
                }
            }

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Consumo estimado: ${PricingCalculator.formatQuantity(preview.gramsConsumed)} g",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        val kgPrice = if (selectedCylinder.weightKg > 0) parsedPrice / selectedCylinder.weightKg else 0.0
                        Text(
                            text = "${selectedCylinder.code}: ${PricingCalculator.formatBrl(kgPrice)}/kg  •  ${parsedTemp}°C por $parsedMinutes min",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Custo do gás", style = MaterialTheme.typography.labelSmall)
                        MoneyText(
                            amount = preview.totalCost,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (hasPendingChanges) {
                Button(
                    onClick = {
                        onApplyGasUpdate(
                            parsedMinutes,
                            parsedTemp,
                            selectedCylinder,
                            parsedPrice,
                            baseGramsAt180
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("apply_gas_calculation_btn")
                ) {
                    Text("Aplicar novo cálculo na ficha")
                }
            }
        }
    }
}

@Composable
fun GasCylinderQuickConfigDialog(
    settings: BusinessSettings,
    onDismiss: () -> Unit,
    onSave: (GasCylinderType, Double, Double) -> Unit
) {
    var cylinderType by remember { mutableStateOf(settings.gasCylinderType) }
    var priceText by remember {
        mutableStateOf(
            if (settings.gasCylinderPrice % 1.0 == 0.0) {
                settings.gasCylinderPrice.toLong().toString()
            } else {
                settings.gasCylinderPrice.toString()
            }
        )
    }
    var baseGrams by remember { mutableDoubleStateOf(settings.gasGramsPer30MinAt180) }
    val parsedPrice = priceText.replace(',', '.').toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Botijão de Gás Atual") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Tipo de botijão", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(GasCylinderType.entries) { type ->
                        FilterChip(
                            selected = type == cylinderType,
                            onClick = { cylinderType = type },
                            label = { Text(type.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it },
                    label = { Text("Valor pago no botijão (R$)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Consumo a 180°C (por 30 min)", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GAS_CONSUMPTION_PRESETS_180.forEach { grams ->
                        FilterChip(
                            selected = kotlin.math.abs(baseGrams - grams) < 1.0,
                            onClick = { baseGrams = grams },
                            label = { Text("${grams.toInt()}g") }
                        )
                    }
                }
                val est30 = PricingCalculator.calculateGasConsumption(
                    cylinderPrice = parsedPrice,
                    cylinderType = cylinderType,
                    ovenTempCelsius = 180,
                    minutes = 30,
                    baseGramsPer30MinAt180 = baseGrams
                )
                Text(
                    text = "A 180°C: ${PricingCalculator.formatBrl(est30.totalCost)} a cada 30 min (${baseGrams.toInt()}g)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(cylinderType, parsedPrice, baseGrams)
                    onDismiss()
                }
            ) {
                Text("Salvar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}
