package com.rota.copiloto.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rota.copiloto.core.FuelLog
import com.rota.copiloto.core.MaintenanceCalculator
import com.rota.copiloto.core.RideCalculator
import com.rota.copiloto.data.RideRepository
import java.time.LocalDate
import java.util.Locale

@Composable
fun FuelTab(repo: RideRepository) {
    val ptBr = Locale("pt", "BR")
    val logs by repo.fuelLogs.collectAsState()
    val summary by repo.fuelSummary.collectAsState()
    val settings by repo.settings.collectAsState()
    val activeLogs = logs.filter { !it.deleted }
    val currentOdo = MaintenanceCalculator.currentOdometer(logs, settings.currentOdometerFallbackKm)
    val maintenanceStatuses = MaintenanceCalculator.evaluate(settings.maintenanceItems, currentOdo)

    var showDialog by remember { mutableStateOf(false) }

    val fuelCostPerKm = if (settings.consumptionKmPerL > 0.0) {
        settings.fuelPricePerL / settings.consumptionKmPerL
    } else 0.0

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(8.dp)) }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "Combustível",
                        color = RotaColors.TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Consumo e preço calculados pelos abastecimentos",
                        color = RotaColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Button(onClick = { showDialog = true }) {
                    Text("+ Abastecer")
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = RotaColors.GreenSoft),
                border = BorderStroke(1.dp, RotaColors.Green.copy(alpha = 0.6f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        if (summary.averageKmPerL != null)
                            "Consumo real (${summary.validIntervals} intervalo(s))"
                        else
                            "Consumo real (tanques cheios: ${summary.fullTankCount}/2)",
                        color = Color(0xFFA7F3D0),
                        fontSize = 12.sp
                    )
                    Text(
                        summary.averageKmPerL?.let { "%.2f km/L".format(ptBr, it) }
                            ?: "Pendente",
                        color = Color.White,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (summary.averageKmPerL == null) {
                        Text(
                            "Enquanto não houver 2 abastecimentos de tanque cheio com hodômetro, o app usa %.1f km/L.".format(
                                ptBr,
                                settings.consumptionKmPerL
                            ),
                            color = Color(0xFFD1FAE5),
                            fontSize = 11.5.sp
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        FuelMiniStat(
                            "Último R$/L",
                            summary.latestPricePerLiter?.let { "R$ %.3f".format(ptBr, it) }
                                ?: "R$ %.2f*".format(ptBr, settings.fuelPricePerL)
                        )
                        FuelMiniStat(
                            "Custo/km",
                            "R$ %.2f".format(ptBr, fuelCostPerKm)
                        )
                        FuelMiniStat(
                            "Último tanque",
                            summary.lastTankKmPerL?.let { "%.1f km/L".format(ptBr, it) } ?: "—"
                        )
                    }
                }
            }
        }

        if (activeLogs.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = RotaColors.Surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        FuelMiniStat("Total gasto", brl(summary.totalSpent))
                        FuelMiniStat("Litros", "%.1f L".format(ptBr, summary.totalLiters))
                        FuelMiniStat("Km medidos", "%.0f km".format(ptBr, summary.totalTrackedKm))
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = RotaColors.Surface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Manutenção por hodômetro" + if (currentOdo > 0.0) " (atual: %.0f km)".format(ptBr, currentOdo) else "",
                        color = RotaColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    maintenanceStatuses.forEach { st ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(st.item.name, color = RotaColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    when {
                                        currentOdo <= 0.0 -> "A cada %.0f km (informe hodômetro no abastecimento)".format(ptBr, st.item.intervalKm)
                                        st.overdue -> "Vencida há %.0f km (alvo %.0f km)".format(ptBr, -st.remainingKm, st.nextDueKm)
                                        st.dueSoon -> "Faltam %.0f km (próxima em %.0f km)".format(ptBr, st.remainingKm, st.nextDueKm)
                                        else -> "Faltam %.0f km (próxima em %.0f km)".format(ptBr, st.remainingKm, st.nextDueKm)
                                    },
                                    color = when {
                                        st.overdue -> RotaColors.Red
                                        st.dueSoon -> RotaColors.Yellow
                                        else -> RotaColors.TextSecondary
                                    },
                                    fontSize = 11.5.sp
                                )
                            }
                            if (currentOdo > 0.0) {
                                TextButton(onClick = { repo.markMaintenanceDone(st.item.id, currentOdo) }) {
                                    Text("Feito agora", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                "Histórico de abastecimentos",
                color = RotaColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (activeLogs.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = RotaColors.Surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(18.dp)) {
                        Text(
                            "Nenhum abastecimento ainda",
                            color = RotaColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Registre seu abastecimento com hodômetro e preço/L. O app atualiza o preço automaticamente no primeiro registro e calcula o km/L real assim que você completar o 2º tanque cheio.",
                            color = RotaColors.TextSecondary,
                            fontSize = 12.5.sp
                        )
                    }
                }
            }
        } else {
            items(activeLogs, key = { it.id }) { log ->
                val interval = summary.intervalsByLogId[log.id]
                Card(
                    colors = CardDefaults.cardColors(containerColor = RotaColors.Surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${log.fillDate} · ${if (log.fullTank) "Tanque cheio" else "Parcial"}",
                                color = RotaColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            Text(
                                brl(log.totalAmount),
                                color = Color(0xFF86EFAC),
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "%.0f km · %.2f L · R$ %.3f/L".format(
                                ptBr,
                                log.odometerKm,
                                log.liters,
                                log.pricePerLiter
                            ) + if (log.station.isNotBlank()) " · ${log.station}" else "",
                            color = RotaColors.TextSecondary,
                            fontSize = 12.sp
                        )
                        if (interval != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Intervalo: +%.0f km / %.1f L = %.2f km/L".format(
                                    ptBr,
                                    interval.kmDriven,
                                    interval.litersUsed,
                                    interval.kmPerLiter
                                ),
                                color = RotaColors.Green,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (log.synced) "sincronizado" else "salvo local",
                                color = RotaColors.TextSecondary,
                                fontSize = 11.sp
                            )
                            TextButton(onClick = { repo.deleteFuelLog(log.id) }) {
                                Text("Excluir", color = RotaColors.Red)
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showDialog) {
        AddFuelDialog(
            defaultPrice = summary.latestPricePerLiter ?: settings.fuelPricePerL,
            onDismiss = { showDialog = false },
            onSave = { log ->
                repo.saveFuelLog(log)
                showDialog = false
            }
        )
    }
}

@Composable
private fun FuelMiniStat(label: String, value: String) {
    Column {
        Text(label, color = Color(0xFFA7F3D0), fontSize = 11.sp)
        Text(value, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
    }
}

@Composable
private fun AddFuelDialog(
    defaultPrice: Double,
    onDismiss: () -> Unit,
    onSave: (FuelLog) -> Unit
) {
    val ptBr = Locale("pt", "BR")
    var odometer by remember { mutableStateOf("") }
    var pricePerL by remember { mutableStateOf("%.2f".format(ptBr, defaultPrice)) }
    var totalPaid by remember { mutableStateOf("") }
    var liters by remember { mutableStateOf("") }
    var fullTank by remember { mutableStateOf(true) }
    var station by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Novo abastecimento") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Hodômetro atual (km)", odometer, { odometer = it }, Modifier.fillMaxWidth())
                NumField(
                    "Preço do litro (R$/L)",
                    pricePerL,
                    {
                        pricePerL = it
                        val p = parseNum(it)
                        val t = parseNum(totalPaid)
                        if (p > 0.0 && t > 0.0) liters = "%.2f".format(ptBr, t / p)
                    },
                    Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumField(
                        "Total pago (R$)",
                        totalPaid,
                        {
                            totalPaid = it
                            val t = parseNum(it)
                            val p = parseNum(pricePerL)
                            if (t > 0.0 && p > 0.0) liters = "%.2f".format(ptBr, t / p)
                        },
                        Modifier.weight(1f)
                    )
                    NumField(
                        "Litros",
                        liters,
                        {
                            liters = it
                            val l = parseNum(it)
                            val p = parseNum(pricePerL)
                            if (l > 0.0 && p > 0.0) totalPaid = "%.2f".format(ptBr, l * p)
                        },
                        Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Tanque cheio", color = RotaColors.TextPrimary, fontSize = 13.sp)
                        Text(
                            "Necessário para calcular o km/L real",
                            color = RotaColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    Switch(checked = fullTank, onCheckedChange = { fullTank = it })
                }
                OutlinedTextField(
                    value = station,
                    onValueChange = { station = it },
                    label = { Text("Posto (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error.isNotBlank()) {
                    Text(error, color = RotaColors.Red, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = RotaColors.Green),
                onClick = {
                    val p = parseNum(pricePerL)
                    val l = parseNum(liters)
                    val t = parseNum(totalPaid)
                    val odo = parseNum(odometer)
                    val finalLiters = if (l > 0.0) l else if (p > 0.0 && t > 0.0) t / p else 0.0
                    val finalTotal = if (t > 0.0) t else RideCalculator.roundMoney(finalLiters * p)
                    if (p <= 0.0 || finalLiters <= 0.0) {
                        error = "Informe o preço do litro e o valor total (ou litros)."
                        return@Button
                    }
                    onSave(
                        FuelLog(
                            fillDate = LocalDate.now().toString(),
                            odometerKm = odo.coerceAtLeast(0.0),
                            liters = finalLiters,
                            pricePerLiter = p,
                            totalAmount = finalTotal,
                            fullTank = fullTank,
                            station = station.trim()
                        )
                    )
                }
            ) {
                Text("Salvar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}
