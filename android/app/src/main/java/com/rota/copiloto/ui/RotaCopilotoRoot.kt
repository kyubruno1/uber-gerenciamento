package com.rota.copiloto.ui

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rota.copiloto.core.FuelLog
import com.rota.copiloto.core.GoalProgress
import com.rota.copiloto.core.GoalProgressCalculator
import com.rota.copiloto.core.HourBucket
import com.rota.copiloto.core.HourlyStatsCalculator
import com.rota.copiloto.core.MaintenanceCalculator
import com.rota.copiloto.core.MaintenanceStatus
import com.rota.copiloto.core.OfferLogEntry
import com.rota.copiloto.core.PricingSettings
import com.rota.copiloto.core.RecordedRide
import com.rota.copiloto.core.RideCalculator
import com.rota.copiloto.core.RideOffer
import com.rota.copiloto.core.RideStatus
import com.rota.copiloto.core.TrafficRating
import com.rota.copiloto.core.UberOfferParser
import com.rota.copiloto.data.AppReleaseInfo
import com.rota.copiloto.data.AppUpdater
import com.rota.copiloto.data.RideRepository
import com.rota.copiloto.data.UpdateCheckResult
import kotlinx.coroutines.launch
import com.rota.copiloto.service.MapIntents
import com.rota.copiloto.service.OverlayController
import com.rota.copiloto.service.RideNotificationManager
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ptBr = Locale("pt", "BR")
private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun brl(value: Double): String = "R$ %.2f".format(ptBr, value)

fun ratingColor(rating: TrafficRating): Color = when (rating) {
    TrafficRating.GREEN -> RotaColors.Green
    TrafficRating.YELLOW -> RotaColors.Yellow
    TrafficRating.RED -> RotaColors.Red
}

fun ratingSoftColor(rating: TrafficRating): Color = when (rating) {
    TrafficRating.GREEN -> RotaColors.GreenSoft
    TrafficRating.YELLOW -> RotaColors.YellowSoft
    TrafficRating.RED -> RotaColors.RedSoft
}

fun isAccessibilityEnabledInSystem(context: Context): Boolean {
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabled.contains(context.packageName)
}

fun isBatteryOptimizationIgnored(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

@Composable
fun RotaCopilotoRoot(
    repo: RideRepository,
    openRideId: String?,
    onRideDialogClosed: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var editingRide by remember { mutableStateOf<RecordedRide?>(null) }
    var overlayAllowed by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var a11yAllowed by remember { mutableStateOf(isAccessibilityEnabledInSystem(context)) }
    var batteryOk by remember { mutableStateOf(isBatteryOptimizationIgnored(context)) }
    var availableUpdate by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var updateProgress by remember { mutableStateOf<Float?>(null) }
    var updateMessage by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        when (val res = AppUpdater.checkLatestRelease()) {
            is UpdateCheckResult.Found -> if (res.info.isUpdateAvailable) {
                availableUpdate = res.info
            }
            else -> Unit
        }
    }

    val settings by repo.settings.collectAsState()
    val rides by repo.rides.collectAsState()
    val fuelLogs by repo.fuelLogs.collectAsState()
    val offerLogs by repo.offerLogs.collectAsState()
    val session by repo.session.collectAsState()
    val syncMessage by repo.syncMessage.collectAsState()
    val a11yConnected by repo.accessibilityActive.collectAsState()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayAllowed = Settings.canDrawOverlays(context)
                a11yAllowed = isAccessibilityEnabledInSystem(context)
                batteryOk = isBatteryOptimizationIgnored(context)
                repo.refreshLocal()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(openRideId, rides) {
        if (openRideId != null) {
            rides.firstOrNull { it.id == openRideId }?.let {
                editingRide = it
            }
        }
    }

    Scaffold(
        containerColor = RotaColors.Bg,
        bottomBar = {
            NavigationBar(containerColor = RotaColors.Surface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Outlined.DirectionsCar, contentDescription = null) },
                    label = { Text("Hoje") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Outlined.History, contentDescription = null) },
                    label = { Text("Histórico") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Outlined.LocalGasStation, contentDescription = null) },
                    label = { Text("Gasolina") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Outlined.Calculate, contentDescription = null) },
                    label = { Text("Simular") }
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                    label = { Text("Ajustes") }
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(RotaColors.Bg)
        ) {
            when (selectedTab) {
                0 -> TodayTab(
                    rides = rides,
                    fuelLogs = fuelLogs,
                    settings = settings,
                    overlayAllowed = overlayAllowed,
                    a11yAllowed = a11yAllowed || a11yConnected,
                    batteryOk = batteryOk,
                    availableUpdate = availableUpdate,
                    updateProgress = updateProgress,
                    updateMessage = updateMessage,
                    onInstallUpdate = { info ->
                        scope.launch {
                            updateProgress = 0f
                            updateMessage = "Baixando ${info.versionTag}…"
                            val res = AppUpdater.downloadAndInstall(context, info.apkUrl) { p ->
                                updateProgress = p
                            }
                            updateProgress = null
                            updateMessage = res.fold(
                                onSuccess = { "Instalador aberto. Toque em Atualizar." },
                                onFailure = { it.localizedMessage ?: "Falha ao baixar atualização." }
                            )
                        }
                    },
                    cloudEmail = session?.email,
                    syncMessage = syncMessage,
                    onTogglePause = { repo.toggleReadingPaused() },
                    onToggleGoHome = { repo.toggleGoHomeMode() },
                    onMarkMaintenanceDone = { id, odo -> repo.markMaintenanceDone(id, odo) },
                    onOpenSettings = { selectedTab = 4 },
                    onConfirmRide = { repo.confirmRide(it.id) },
                    onEditRide = { editingRide = it },
                    onDiscardRide = { repo.discardRide(it.id) },
                    onTestOverlay = {
                        val sample = RideOffer(
                            grossFare = 27.50,
                            pickupKm = 1.4,
                            tripKm = 8.6,
                            pickupMinutes = 4.0,
                            tripMinutes = 19.0,
                            category = "UberX",
                            passengerRating = 4.87,
                            pickupAddress = "Av. Paulista, 1000 - São Paulo",
                            destinationAddress = "Parque Ibirapuera - São Paulo"
                        )
                        val eval = RideCalculator.evaluate(sample, settings)
                        OverlayController(context).show(sample, eval, settings)
                        if (settings.offerNotificationsEnabled) {
                            RideNotificationManager.showOfferNotification(context, sample, eval)
                        }
                    }
                )

                1 -> HistoryTab(
                    rides = rides,
                    offerLogs = offerLogs,
                    onConfirmRide = { repo.confirmRide(it.id) },
                    onEditRide = { editingRide = it },
                    onDiscardRide = { repo.discardRide(it.id) }
                )

                2 -> FuelTab(repo = repo)

                3 -> SimulatorTab(
                    settings = settings,
                    onShowOverlay = { offer, eval ->
                        OverlayController(context).show(offer, eval, settings)
                        if (settings.offerNotificationsEnabled) {
                            RideNotificationManager.showOfferNotification(context, offer, eval)
                        }
                    },
                    onSaveManualRide = { offer, eval ->
                        val ride = RecordedRide(
                            sourceApp = "uber",
                            status = RideStatus.CONFIRMED,
                            rideDate = LocalDate.now().toString(),
                            category = offer.category,
                            pickupAddress = offer.pickupAddress,
                            destinationAddress = offer.destinationAddress,
                            passengerRating = offer.passengerRating,
                            offeredFare = offer.grossFare,
                            finalFare = offer.grossFare,
                            pickupKm = offer.pickupKm,
                            tripKm = offer.tripKm,
                            totalKm = offer.totalKm,
                            durationMinutes = offer.totalMinutes,
                            estimatedCost = eval.totalCost,
                            netProfit = eval.netProfit,
                            rating = eval.rating,
                            notes = "Registrada manualmente pelo simulador"
                        )
                        repo.recordAcceptedRide(ride)
                    }
                )

                4 -> SettingsTab(
                    repo = repo,
                    overlayAllowed = overlayAllowed,
                    a11yAllowed = a11yAllowed || a11yConnected,
                    batteryOk = batteryOk
                )
            }
        }
    }

    editingRide?.let { ride ->
        AdjustRideDialog(
            ride = ride,
            onDismiss = {
                editingRide = null
                onRideDialogClosed()
            },
            onDiscard = {
                repo.discardRide(ride.id)
                editingRide = null
                onRideDialogClosed()
            },
            onSave = { fare, tips, tolls, km, mins, notes ->
                repo.adjustRide(
                    rideId = ride.id,
                    finalFare = fare,
                    tips = tips,
                    tolls = tolls,
                    totalKm = km,
                    durationMinutes = mins,
                    notes = notes,
                    status = RideStatus.CONFIRMED
                )
                editingRide = null
                onRideDialogClosed()
            }
        )
    }
}

@Composable
private fun TodayTab(
    rides: List<RecordedRide>,
    fuelLogs: List<FuelLog>,
    settings: PricingSettings,
    overlayAllowed: Boolean,
    a11yAllowed: Boolean,
    batteryOk: Boolean,
    availableUpdate: AppReleaseInfo? = null,
    updateProgress: Float? = null,
    updateMessage: String = "",
    onInstallUpdate: (AppReleaseInfo) -> Unit = {},
    cloudEmail: String?,
    syncMessage: String,
    onTogglePause: () -> Unit,
    onToggleGoHome: () -> Unit,
    onMarkMaintenanceDone: (String, Double) -> Unit,
    onOpenSettings: () -> Unit,
    onConfirmRide: (RecordedRide) -> Unit,
    onEditRide: (RecordedRide) -> Unit,
    onDiscardRide: (RecordedRide) -> Unit,
    onTestOverlay: () -> Unit
) {
    val today = LocalDate.now().toString()
    val todayRides = rides.filter { it.rideDate == today && it.status != RideStatus.DISCARDED }
    val gross = todayRides.sumOf { it.grossTotal }
    val costs = todayRides.sumOf { it.estimatedCost }
    val net = todayRides.sumOf { it.netProfit }
    val km = todayRides.sumOf { it.totalKm }
    val hours = todayRides.sumOf { it.durationMinutes } / 60.0
    val pendingCount = todayRides.count { it.status == RideStatus.ACCEPTED || it.status == RideStatus.COMPLETED }
    val goals = GoalProgressCalculator.calculate(rides, settings)
    val currentOdo = MaintenanceCalculator.currentOdometer(fuelLogs, settings.currentOdometerFallbackKm)
    val maintAlerts = MaintenanceCalculator.evaluate(settings.maintenanceItems, currentOdo)
        .filter { it.overdue || it.dueSoon }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(8.dp)) }
        val upd = availableUpdate
        if (upd != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0C2A3B)),
                    border = BorderStroke(1.dp, Color(0xFF38BDF8)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Atualização disponível: ${upd.versionTag}",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            "Instala por cima sem perder corridas, login nem permissões.",
                            color = Color(0xFFBAE6FD),
                            fontSize = 12.sp
                        )
                        if (updateProgress != null) {
                            LinearProgressIndicator(
                                progress = { updateProgress },
                                modifier = Modifier.fillMaxWidth(),
                                color = Color(0xFF38BDF8)
                            )
                        } else {
                            Button(
                                onClick = { onInstallUpdate(upd) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))
                            ) {
                                Text("Atualizar agora")
                            }
                        }
                        if (updateMessage.isNotBlank()) {
                            Text(updateMessage, color = RotaColors.TextSecondary, fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "Rota Copiloto",
                        color = RotaColors.TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Custo estimado: ${brl(settings.costPerKm())}/km",
                        color = RotaColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }
                OutlinedButton(
                    onClick = onTestOverlay,
                    enabled = overlayAllowed
                ) {
                    Text("Testar card")
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onTogglePause,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (settings.readingPaused) RotaColors.Yellow else RotaColors.SurfaceAlt
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        if (settings.readingPaused) "▶ Retomar leitura" else "⏸ Pausar leitura",
                        fontSize = 12.5.sp
                    )
                }
                Button(
                    onClick = onToggleGoHome,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (settings.goHomeMode) Color(0xFF0369A1) else RotaColors.SurfaceAlt
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        if (settings.goHomeMode) "🏠 Indo p/ casa: ON" else "🏠 Voltar p/ casa",
                        fontSize = 12.5.sp
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusPill("Leitura", a11yAllowed && !settings.readingPaused, Modifier.weight(1f), onOpenSettings)
                StatusPill("Card", overlayAllowed, Modifier.weight(1f), onOpenSettings)
                StatusPill("Bateria", batteryOk, Modifier.weight(1f), onOpenSettings)
                StatusPill("Nuvem", cloudEmail != null, Modifier.weight(1f), onOpenSettings)
            }
        }

        if (!a11yAllowed || !overlayAllowed || !batteryOk) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = RotaColors.YellowSoft),
                    border = BorderStroke(1.dp, RotaColors.Yellow),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            if (!a11yAllowed || !overlayAllowed)
                                "Ative as permissões para ler a Uber automaticamente"
                            else
                                "Libere a bateria (Sem restrições) para o Android não fechar o app",
                            color = RotaColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Abra Ajustes → Permissões para conferir Acessibilidade, Sobreposição e Economia de bateria.",
                            color = RotaColors.TextSecondary,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        TextButton(onClick = onOpenSettings) {
                            Text("Ir para Ajustes", color = RotaColors.Yellow)
                        }
                    }
                }
            }
        }

        if (maintAlerts.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (maintAlerts.any { it.overdue }) RotaColors.RedSoft else RotaColors.YellowSoft
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (maintAlerts.any { it.overdue }) RotaColors.Red else RotaColors.Yellow
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Manutenção do veículo",
                            color = RotaColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        maintAlerts.forEach { alert ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (alert.overdue)
                                        "${alert.item.name}: vencida há %.0f km".format(ptBr, -alert.remainingKm)
                                    else
                                        "${alert.item.name}: faltam %.0f km".format(ptBr, alert.remainingKm),
                                    color = RotaColors.TextPrimary,
                                    fontSize = 12.5.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { onMarkMaintenanceDone(alert.item.id, currentOdo) }) {
                                    Text("Feito", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (goals.daily.target > 0.0 || goals.weekly.target > 0.0 || goals.monthly.target > 0.0) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = RotaColors.Surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Metas (${if (goals.isGross) "ganhos brutos" else "lucro líquido"})",
                            color = RotaColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        if (goals.daily.target > 0.0) GoalProgressBar(goals.daily)
                        if (goals.weekly.target > 0.0) GoalProgressBar(goals.weekly)
                        if (goals.monthly.target > 0.0) GoalProgressBar(goals.monthly)
                    }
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
                    Text("Lucro líquido hoje", color = Color(0xFFA7F3D0), fontSize = 13.sp)
                    Text(
                        brl(net),
                        color = Color.White,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MiniStat("Bruto", brl(gross))
                        MiniStat("Custos", brl(costs))
                        MiniStat("Corridas", "${todayRides.size}")
                        MiniStat(
                            "Líq./km",
                            if (km > 0) brl(net / km) else "—"
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KpiCard(
                    title = "Distância hoje",
                    value = "%.1f km".format(ptBr, km),
                    subtitle = "$pendingCount pendente(s) de confirmar",
                    modifier = Modifier.weight(1f)
                )
                KpiCard(
                    title = "Líquido por hora",
                    value = if (hours > 0) brl(net / hours) else "—",
                    subtitle = "%.0f min em corrida".format(ptBr, hours * 60),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (syncMessage.isNotBlank()) {
            item {
                Text(syncMessage, color = RotaColors.TextSecondary, fontSize = 12.sp)
            }
        }

        item {
            Text(
                "Corridas de hoje",
                color = RotaColors.TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (todayRides.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = RotaColors.Surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "Nenhuma corrida registrada hoje",
                            color = RotaColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Quando você aceitar uma corrida na Uber com o serviço ativo, ela aparece aqui automaticamente.",
                            color = RotaColors.TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        } else {
            items(todayRides, key = { it.id }) { ride ->
                RideCard(
                    ride = ride,
                    onConfirm = { onConfirmRide(ride) },
                    onEdit = { onEditRide(ride) },
                    onDiscard = { onDiscardRide(ride) }
                )
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun HistoryTab(
    rides: List<RecordedRide>,
    offerLogs: List<OfferLogEntry>,
    onConfirmRide: (RecordedRide) -> Unit,
    onEditRide: (RecordedRide) -> Unit,
    onDiscardRide: (RecordedRide) -> Unit
) {
    var mode by remember { mutableIntStateOf(0) } // 0 = aceitas, 1 = pendentes, 2 = recusadas, 3 = horários
    val filteredRides = when (mode) {
        0 -> rides.filter { it.status != RideStatus.DISCARDED }
        1 -> rides.filter { it.status == RideStatus.ACCEPTED || it.status == RideStatus.COMPLETED }
        else -> emptyList()
    }
    val refused = offerLogs.filter { !it.accepted }
    val hourlyBuckets = remember(rides, offerLogs) { HourlyStatsCalculator.calculate(rides, offerLogs) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Spacer(Modifier.height(8.dp)) }
        item {
            Text(
                "Histórico",
                color = RotaColors.TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = mode == 0, onClick = { mode = 0 }, label = { Text("Aceitas", fontSize = 12.sp) })
                FilterChip(selected = mode == 1, onClick = { mode = 1 }, label = { Text("Pend.", fontSize = 12.sp) })
                FilterChip(selected = mode == 2, onClick = { mode = 2 }, label = { Text("Recus.", fontSize = 12.sp) })
                FilterChip(selected = mode == 3, onClick = { mode = 3 }, label = { Text("Horários", fontSize = 12.sp) })
            }
        }

        if (mode == 3) {
            if (hourlyBuckets.isEmpty()) {
                item {
                    Text(
                        "Ainda não há corridas ou ofertas suficientes para montar o mapa de horários.",
                        color = RotaColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }
            } else {
                items(hourlyBuckets, key = { it.hour }) { bucket ->
                    HourBucketCard(bucket)
                }
            }
        } else if (mode == 2) {
            if (refused.isEmpty()) {
                item {
                    Text(
                        "Nenhuma oferta recusada registrada ainda.",
                        color = RotaColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }
            } else {
                items(refused, key = { it.id }) { entry ->
                    OfferLogCard(entry)
                }
            }
        } else {
            if (filteredRides.isEmpty()) {
                item {
                    Text(
                        "Nenhuma corrida neste filtro.",
                        color = RotaColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }
            } else {
                items(filteredRides, key = { it.id }) { ride ->
                    RideCard(
                        ride = ride,
                        onConfirm = { onConfirmRide(ride) },
                        onEdit = { onEditRide(ride) },
                        onDiscard = { onDiscardRide(ride) }
                    )
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun SimulatorTab(
    settings: PricingSettings,
    onShowOverlay: (RideOffer, com.rota.copiloto.core.RideEvaluation) -> Unit,
    onSaveManualRide: (RideOffer, com.rota.copiloto.core.RideEvaluation) -> Unit
) {
    var fare by remember { mutableStateOf("24,50") }
    var pickupKm by remember { mutableStateOf("1,5") }
    var tripKm by remember { mutableStateOf("8,5") }
    var durationMin by remember { mutableStateOf("22") }
    var category by remember { mutableStateOf("UberX") }
    var passengerRating by remember { mutableStateOf("4,87") }
    var pickupAddr by remember { mutableStateOf("") }
    var destAddr by remember { mutableStateOf("") }
    var rawText by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }

    val offer = RideOffer(
        grossFare = parseNum(fare),
        pickupKm = parseNum(pickupKm),
        tripKm = parseNum(tripKm),
        pickupMinutes = 0.0,
        tripMinutes = parseNum(durationMin),
        category = category,
        pickupAddress = pickupAddr,
        destinationAddress = destAddr,
        passengerRating = parseNum(passengerRating).takeIf { it in 3.0..5.0 }
    )
    val eval = RideCalculator.evaluate(offer, settings)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Simulador e teste de leitura",
            color = RotaColors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = ratingSoftColor(eval.rating)),
            border = BorderStroke(1.5.dp, ratingColor(eval.rating)),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "${eval.rating.label.uppercase(ptBr)} · ${eval.reason}",
                    color = ratingColor(eval.rating),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Líquido ${brl(eval.netProfit)}",
                    color = Color.White,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Bruto ${brl(eval.grossFare)} · Custo ${brl(eval.totalCost)} · " +
                        "${eval.grossPerKm?.let { brl(it) } ?: "—"}/km · ${eval.netPerHour?.let { brl(it) } ?: "—"}/h líq.",
                    color = RotaColors.TextPrimary,
                    fontSize = 13.sp
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumField("Valor (R$)", fare, { fare = it }, Modifier.weight(1f))
            OutlinedTextField(
                value = category,
                onValueChange = { category = it },
                label = { Text("Categoria") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumField("Embarque (km)", pickupKm, { pickupKm = it }, Modifier.weight(1f))
            NumField("Viagem (km)", tripKm, { tripKm = it }, Modifier.weight(1f))
        }
        NumField("Tempo total (min)", durationMin, { durationMin = it }, Modifier.fillMaxWidth())
        NumField("Nota do passageiro (ex: 4,87)", passengerRating, { passengerRating = it }, Modifier.fillMaxWidth())
        OutlinedTextField(
            value = pickupAddr,
            onValueChange = { pickupAddr = it },
            label = { Text("Endereço embarque (opcional, para mapa)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = destAddr,
            onValueChange = { destAddr = it },
            label = { Text("Endereço desembarque (opcional, para mapa)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { onShowOverlay(offer, eval) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Mostrar card")
            }
            Button(
                onClick = {
                    if (offer.grossFare > 0.0) {
                        onSaveManualRide(offer, eval)
                        feedback = "Corrida salva no histórico e na fila de sincronização."
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Registrar")
            }
        }

        Spacer(Modifier.height(4.dp))
        Text(
            "Testar texto copiado da Uber",
            color = RotaColors.TextPrimary,
            fontWeight = FontWeight.SemiBold
        )
        OutlinedTextField(
            value = rawText,
            onValueChange = { rawText = it },
            label = { Text("Cole as linhas da oferta aqui") },
            minLines = 3,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedButton(
            onClick = {
                val parsed = UberOfferParser.parse(rawText.lines())
                if (parsed.offer != null) {
                    val o = parsed.offer
                    fare = "%.2f".format(ptBr, o.grossFare)
                    pickupKm = "%.2f".format(ptBr, o.pickupKm)
                    tripKm = "%.2f".format(ptBr, o.tripKm)
                    durationMin = "%.0f".format(ptBr, o.totalMinutes)
                    category = o.category
                    o.passengerRating?.let { passengerRating = "%.2f".format(ptBr, it) }
                    if (o.pickupAddress.isNotBlank()) pickupAddr = o.pickupAddress
                    if (o.destinationAddress.isNotBlank()) destAddr = o.destinationAddress
                    feedback = "Oferta detectada (${o.category})! Confira os valores acima."
                } else {
                    feedback = "Tela detectada como: ${parsed.kind.name}. Não foi encontrada oferta completa."
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Analisar texto")
        }

        if (feedback.isNotBlank()) {
            Text(feedback, color = RotaColors.Green, fontSize = 13.sp)
        }
    }
}

@Composable
private fun GoalProgressBar(goal: GoalProgress) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "${goal.label} (${goal.percent}%)",
                color = RotaColors.TextPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                if (goal.reached) "Meta batida! ${brl(goal.current)}"
                else "${brl(goal.current)} / ${brl(goal.target)} (faltam ${brl(goal.remaining)})",
                color = if (goal.reached) RotaColors.Green else RotaColors.TextSecondary,
                fontSize = 11.5.sp
            )
        }
        LinearProgressIndicator(
            progress = { goal.fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp),
            color = if (goal.reached) RotaColors.Green else Color(0xFF38BDF8),
            trackColor = RotaColors.SurfaceAlt
        )
    }
}

@Composable
private fun HourBucketCard(bucket: HourBucket) {
    Card(
        colors = CardDefaults.cardColors(containerColor = RotaColors.Surface),
        border = BorderStroke(
            1.dp,
            when {
                bucket.greenPercent >= 60 -> RotaColors.Green.copy(alpha = 0.7f)
                bucket.greenPercent >= 30 -> RotaColors.Yellow.copy(alpha = 0.6f)
                else -> RotaColors.Border
            }
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    "%02d:00 – %02d:59".format(bucket.hour, bucket.hour),
                    color = RotaColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Text(
                    "${bucket.offersCount} oferta(s) · ${bucket.acceptedCount} aceita(s) · ${bucket.greenPercent}% verdes",
                    color = RotaColors.TextSecondary,
                    fontSize = 11.5.sp
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    bucket.avgNetPerHour?.let { "${brl(it)}/h líq." } ?: "—/h",
                    color = Color(0xFF86EFAC),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp
                )
                Text(
                    bucket.avgGrossPerKm?.let { "${brl(it)}/km bruto" } ?: "—/km",
                    color = RotaColors.TextSecondary,
                    fontSize = 11.5.sp
                )
            }
        }
    }
}

@Composable
private fun StatusPill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = if (active) RotaColors.GreenSoft else RotaColors.RedSoft,
        border = BorderStroke(1.dp, if (active) RotaColors.Green else RotaColors.Red),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Text(
            text = "${if (active) "●" else "○"} $label",
            color = if (active) Color(0xFF86EFAC) else Color(0xFFFCA5A5),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun MiniStat(label: String, value: String) {
    Column {
        Text(label, color = Color(0xFFA7F3D0), fontSize = 11.sp)
        Text(value, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

@Composable
private fun KpiCard(
    title: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = RotaColors.Surface),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, color = RotaColors.TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            Text(value, color = RotaColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = RotaColors.TextSecondary, fontSize = 11.sp)
        }
    }
}

@Composable
private fun RideCard(
    ride: RecordedRide,
    onConfirm: () -> Unit,
    onEdit: () -> Unit,
    onDiscard: () -> Unit
) {
    val context = LocalContext.current
    val time = Instant.ofEpochMilli(ride.acceptedAtMs)
        .atZone(ZoneId.systemDefault())
        .toLocalTime()
        .format(timeFormatter)

    Card(
        colors = CardDefaults.cardColors(containerColor = RotaColors.Surface),
        border = BorderStroke(1.dp, ratingColor(ride.rating).copy(alpha = 0.5f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = ratingSoftColor(ride.rating),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            ride.rating.label.uppercase(ptBr),
                            color = ratingColor(ride.rating),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${ride.category} · $time" + (ride.passengerRating?.let { " · ★ %.2f".format(ptBr, it) } ?: ""),
                        color = RotaColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                }
                Text(
                    ride.status.label + if (ride.synced) " · nuvem" else " · local",
                    color = RotaColors.TextSecondary,
                    fontSize = 11.sp
                )
            }
            Spacer(Modifier.height(6.dp))
            if (ride.destinationAddress.isNotBlank()) {
                Text(
                    ride.destinationAddress,
                    color = RotaColors.TextSecondary,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(4.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Bruto ${brl(ride.grossTotal)} · %.1f km · %.0f min".format(
                        ptBr,
                        ride.totalKm,
                        ride.durationMinutes
                    ),
                    color = RotaColors.TextSecondary,
                    fontSize = 12.sp
                )
                Text(
                    "Líq. ${brl(ride.netProfit)}",
                    color = if (ride.netProfit >= 0) Color(0xFF86EFAC) else Color(0xFFFCA5A5),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
            Spacer(Modifier.height(6.dp))
            if (ride.pickupAddress.isNotBlank() || ride.destinationAddress.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ride.pickupAddress.isNotBlank()) {
                        OutlinedButton(
                            onClick = { MapIntents.openAddress(context, ride.pickupAddress) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Embarque", fontSize = 12.sp)
                        }
                    }
                    if (ride.destinationAddress.isNotBlank()) {
                        OutlinedButton(
                            onClick = { MapIntents.openAddress(context, ride.destinationAddress) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Desembarque", fontSize = 12.sp)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (ride.status != RideStatus.CONFIRMED) {
                    TextButton(onClick = onConfirm) { Text("Confirmar") }
                }
                TextButton(onClick = onEdit) { Text("Ajustar") }
                TextButton(onClick = onDiscard) {
                    Text("Descartar", color = RotaColors.Red)
                }
            }
        }
    }
}

@Composable
private fun OfferLogCard(entry: OfferLogEntry) {
    val time = Instant.ofEpochMilli(entry.timestampMs)
        .atZone(ZoneId.systemDefault())
        .toLocalTime()
        .format(timeFormatter)
    Card(
        colors = CardDefaults.cardColors(containerColor = RotaColors.Surface),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${entry.category} · $time · ${entry.rating.label}" +
                        (entry.passengerRating?.let { " · ★ %.2f".format(ptBr, it) } ?: ""),
                    color = ratingColor(entry.rating),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Text(
                    "%.1f km · %.0f min ${if (entry.destinationHint.isNotBlank()) "· ${entry.destinationHint}" else ""}".format(
                        ptBr,
                        entry.totalKm,
                        entry.totalMinutes
                    ),
                    color = RotaColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(brl(entry.grossFare), color = RotaColors.TextPrimary, fontWeight = FontWeight.Bold)
                Text("Líq. ${brl(entry.netProfit)}", color = RotaColors.TextSecondary, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun AdjustRideDialog(
    ride: RecordedRide,
    onDismiss: () -> Unit,
    onDiscard: () -> Unit,
    onSave: (Double, Double, Double, Double, Double, String) -> Unit
) {
    var fare by remember { mutableStateOf("%.2f".format(ptBr, ride.finalFare)) }
    var tips by remember { mutableStateOf("%.2f".format(ptBr, ride.tips)) }
    var tolls by remember { mutableStateOf("%.2f".format(ptBr, ride.tolls)) }
    var km by remember { mutableStateOf("%.1f".format(ptBr, ride.totalKm)) }
    var mins by remember { mutableStateOf("%.0f".format(ptBr, ride.durationMinutes)) }
    var notes by remember { mutableStateOf(ride.notes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajustar corrida") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Valor final da corrida (R$)", fare, { fare = it }, Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumField("Gorjeta", tips, { tips = it }, Modifier.weight(1f))
                    NumField("Pedágio", tolls, { tolls = it }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumField("Km total", km, { km = it }, Modifier.weight(1f))
                    NumField("Minutos", mins, { mins = it }, Modifier.weight(1f))
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Observação") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = RotaColors.Green),
                onClick = {
                    onSave(
                        parseNum(fare),
                        parseNum(tips),
                        parseNum(tolls),
                        parseNum(km),
                        parseNum(mins),
                        notes
                    )
                }
            ) {
                Text("Confirmar")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDiscard) {
                    Text("Descartar", color = RotaColors.Red)
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancelar")
                }
            }
        }
    )
}

@Composable
fun NumField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier
    )
}

fun parseNum(raw: String): Double =
    raw.trim().replace(".", "").replace(",", ".").toDoubleOrNull()
        ?: raw.trim().replace(",", ".").toDoubleOrNull()
        ?: 0.0
