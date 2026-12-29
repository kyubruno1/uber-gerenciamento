package com.rota.copiloto.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.rota.copiloto.BuildConfig
import com.rota.copiloto.core.RideCalculator
import com.rota.copiloto.core.RideOffer
import com.rota.copiloto.data.ApiResult
import com.rota.copiloto.data.AppReleaseInfo
import com.rota.copiloto.data.AppUpdater
import com.rota.copiloto.data.RideRepository
import com.rota.copiloto.data.UpdateCheckResult
import com.rota.copiloto.service.OverlayController
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsTab(
    repo: RideRepository,
    overlayAllowed: Boolean,
    a11yAllowed: Boolean,
    batteryOk: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ptBr = Locale("pt", "BR")

    val settings by repo.settings.collectAsState()
    val fuelSummary by repo.fuelSummary.collectAsState()
    val session by repo.session.collectAsState()
    val syncMessage by repo.syncMessage.collectAsState()
    val diagnostics by repo.diagnostics.collectAsState()

    var notifGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> notifGranted = granted }

    // Auth fields
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var otpCode by remember { mutableStateOf("") }
    var authFeedback by remember { mutableStateOf("") }

    // Editable pricing fields
    var consumption by remember(settings.consumptionKmPerL) {
        mutableStateOf("%.2f".format(ptBr, settings.consumptionKmPerL))
    }
    var fuelPrice by remember(settings.fuelPricePerL) {
        mutableStateOf("%.3f".format(ptBr, settings.fuelPricePerL))
    }
    var maintRate by remember(settings.maintenancePerKm) {
        mutableStateOf("%.2f".format(ptBr, settings.maintenancePerKm))
    }
    var tiresRate by remember(settings.tiresPerKm) {
        mutableStateOf("%.2f".format(ptBr, settings.tiresPerKm))
    }
    var greenKm by remember(settings.greenMinPerKm) {
        mutableStateOf("%.2f".format(ptBr, settings.greenMinPerKm))
    }
    var yellowKm by remember(settings.yellowMinPerKm) {
        mutableStateOf("%.2f".format(ptBr, settings.yellowMinPerKm))
    }
    var greenH by remember(settings.greenMinPerHour) {
        mutableStateOf("%.0f".format(ptBr, settings.greenMinPerHour))
    }
    var yellowH by remember(settings.yellowMinPerHour) {
        mutableStateOf("%.0f".format(ptBr, settings.yellowMinPerHour))
    }
    var greenNet by remember(settings.greenMinNetProfit) {
        mutableStateOf("%.2f".format(ptBr, settings.greenMinNetProfit))
    }
    var passGreen by remember(settings.passengerGreenMinRating) {
        mutableStateOf("%.2f".format(ptBr, settings.passengerGreenMinRating))
    }
    var passYellow by remember(settings.passengerYellowMinRating) {
        mutableStateOf("%.2f".format(ptBr, settings.passengerYellowMinRating))
    }
    var avoidAreas by remember(settings.avoidAreas) { mutableStateOf(settings.avoidAreas) }
    var homeAreas by remember(settings.homeAreas) { mutableStateOf(settings.homeAreas) }
    var goalDaily by remember(settings.dailyGoalAmount) { mutableStateOf("%.0f".format(ptBr, settings.dailyGoalAmount)) }
    var goalWeekly by remember(settings.weeklyGoalAmount) { mutableStateOf("%.0f".format(ptBr, settings.weeklyGoalAmount)) }
    var goalMonthly by remember(settings.monthlyGoalAmount) { mutableStateOf("%.0f".format(ptBr, settings.monthlyGoalAmount)) }
    var odoFallback by remember(settings.currentOdometerFallbackKm) {
        mutableStateOf(if (settings.currentOdometerFallbackKm > 0.0) "%.0f".format(ptBr, settings.currentOdometerFallbackKm) else "")
    }
    var oilInterval by remember(settings.maintenanceItems) {
        val v = settings.maintenanceItems.firstOrNull { it.id == "oil" }?.intervalKm ?: 10_000.0
        mutableStateOf("%.0f".format(ptBr, v))
    }
    var tiresInterval by remember(settings.maintenanceItems) {
        val v = settings.maintenanceItems.firstOrNull { it.id == "tires" }?.intervalKm ?: 10_000.0
        mutableStateOf("%.0f".format(ptBr, v))
    }
    var serviceInterval by remember(settings.maintenanceItems) {
        val v = settings.maintenanceItems.firstOrNull { it.id == "service" }?.intervalKm ?: 20_000.0
        mutableStateOf("%.0f".format(ptBr, v))
    }
    var saveFeedback by remember { mutableStateOf("") }
    var updateInfo by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var updateStatus by remember { mutableStateOf("") }
    var updateProgress by remember { mutableStateOf<Float?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            "Ajustes",
            color = RotaColors.TextPrimary,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )

        // 1. Permissions checklist
        SectionCard("1. Permissões obrigatórias") {
            PermissionRow(
                title = "Acessibilidade (leitura da Uber)",
                subtitle = if (a11yAllowed) "Ativa (somente leitura)" else "Necessária para ler ofertas e aceitar",
                ok = a11yAllowed,
                actionLabel = "Abrir",
                onAction = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            )
            PermissionRow(
                title = "Sobreposição de tela (card flutuante)",
                subtitle = if (overlayAllowed) "Liberada" else "Necessária para o semáforo por cima da Uber",
                ok = overlayAllowed,
                actionLabel = "Liberar",
                onAction = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                }
            )
            PermissionRow(
                title = "Notificações",
                subtitle = if (notifGranted) "Liberadas" else "Para alertas com mapas e confirmar corridas",
                ok = notifGranted,
                actionLabel = "Permitir",
                onAction = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            )
            PermissionRow(
                title = "Economia de bateria (Sem restrições)",
                subtitle = if (batteryOk) "Liberada (não fecha em 2º plano)" else "Importante para Samsung/Xiaomi/Motorola não pararem a leitura",
                ok = batteryOk,
                actionLabel = "Liberar",
                onAction = {
                    runCatching {
                        val intent = Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    }.onFailure {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                }
            )
            OutlinedButton(
                onClick = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Info do app (liberar configurações restritas Android 13+)")
            }
        }

        // 2. Overlay Customization
        SectionCard("2. Aparência do card flutuante") {
            val fs = settings.overlayFontScale
            val op = settings.overlayOpacity

            // Preview compacto em tempo real
            Surface(
                color = Color(0xFF0B1216).copy(alpha = op),
                border = BorderStroke(1.5.dp, RotaColors.Green),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Prévia · UberX · R$ 27,50 · 10,0 km · 23 min",
                        color = Color(0xFFE5E7EB),
                        fontSize = (11f * fs).sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PreviewPill("R$/KM", "R$ 2,75", RotaColors.Green, fs, Modifier.weight(1f))
                        PreviewPill("R$/HORA", "R$ 49", RotaColors.Green, fs, Modifier.weight(1f))
                        if (settings.overlayShowPassengerRating) {
                            PreviewPill("NOTA", "★ 4,87", RotaColors.Green, fs, Modifier.weight(0.85f))
                        }
                    }
                    Text(
                        "LÍQUIDO  R$ 18,90",
                        color = Color(0xFF86EFAC),
                        fontSize = (15f * fs).sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            SliderRow(
                label = "Tempo de exibição: ${settings.overlayDurationSeconds}s",
                value = settings.overlayDurationSeconds.toFloat(),
                range = 5f..60f,
                onChange = { repo.updateSettings(settings.copy(overlayDurationSeconds = it.roundToInt())) }
            )
            SliderRow(
                label = "Tamanho da fonte: ${(settings.overlayFontScale * 100).roundToInt()}%",
                value = settings.overlayFontScale,
                range = 0.8f..1.4f,
                onChange = { repo.updateSettings(settings.copy(overlayFontScale = it)) }
            )
            SliderRow(
                label = "Opacidade do card: ${(settings.overlayOpacity * 100).roundToInt()}%",
                value = settings.overlayOpacity,
                range = 0.4f..1.0f,
                onChange = { repo.updateSettings(settings.copy(overlayOpacity = it)) }
            )
            SliderRow(
                label = "Largura do card: ${settings.overlayWidthPercent}%",
                value = settings.overlayWidthPercent.toFloat(),
                range = 80f..100f,
                onChange = { repo.updateSettings(settings.copy(overlayWidthPercent = it.roundToInt())) }
            )
            ToggleRow(
                title = "Modo compacto (esconde detalhes extras)",
                checked = settings.overlayCompactMode,
                onChange = { repo.updateSettings(settings.copy(overlayCompactMode = it)) }
            )
            ToggleRow(
                title = "Mostrar nota do passageiro no card",
                checked = settings.overlayShowPassengerRating,
                onChange = { repo.updateSettings(settings.copy(overlayShowPassengerRating = it)) }
            )
            ToggleRow(
                title = "Botões de mapa (Embarque / Desembarque) no card",
                checked = settings.overlayShowMapButtons,
                onChange = { repo.updateSettings(settings.copy(overlayShowMapButtons = it)) }
            )
            OutlinedButton(
                onClick = {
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
                    OverlayController(context).show(sample, RideCalculator.evaluate(sample, settings), settings)
                },
                enabled = overlayAllowed,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Testar card flutuante na tela")
            }
        }

        // 3. Operation toggles
        SectionCard("3. Funcionamento e notificações") {
            ToggleRow(
                title = "Mostrar card flutuante ao tocar oferta",
                checked = settings.overlayEnabled,
                onChange = { repo.updateSettings(settings.copy(overlayEnabled = it)) }
            )
            ToggleRow(
                title = "Notificação silenciosa (só no menu) com botões de mapa",
                checked = settings.offerNotificationsEnabled,
                onChange = { repo.updateSettings(settings.copy(offerNotificationsEnabled = it)) }
            )
            ToggleRow(
                title = "Pausar leitura (uso pessoal do carro)",
                checked = settings.readingPaused,
                onChange = { repo.updateSettings(settings.copy(readingPaused = it)) }
            )
            ToggleRow(
                title = "Modo voltar pra casa (destaca bairros de casa)",
                checked = settings.goHomeMode,
                onChange = { repo.updateSettings(settings.copy(goHomeMode = it)) }
            )
            ToggleRow(
                title = "Registrar corridas aceitas automaticamente",
                checked = settings.autoRecordEnabled,
                onChange = { repo.updateSettings(settings.copy(autoRecordEnabled = it)) }
            )
            ToggleRow(
                title = "Usar combustível estimado por km",
                checked = settings.fuelMethod == "estimate",
                onChange = {
                    repo.updateSettings(settings.copy(fuelMethod = if (it) "estimate" else "real"))
                }
            )
        }

        // 4. Vehicle costs, thresholds, areas, goals and maintenance
        SectionCard("4. Filtros de bairros (separados por vírgula)") {
            OutlinedTextField(
                value = avoidAreas,
                onValueChange = { avoidAreas = it },
                label = { Text("Regiões para EVITAR (ex.: Bairro X, Zona Y)") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = homeAreas,
                onValueChange = { homeAreas = it },
                label = { Text("Regiões PERTO DE CASA (ex.: Pinheiros, Vila X)") },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "No card, bairros para evitar aparecem em vermelho; bairros perto de casa destacam em azul quando o modo Voltar pra casa estiver ligado.",
                color = RotaColors.TextSecondary,
                fontSize = 11.5.sp
            )
        }

        SectionCard("5. Metas (diária, semanal e mensal)") {
            ToggleRow(
                title = "Calcular metas pelo lucro líquido (desligado = bruto)",
                checked = settings.goalMode != "gross",
                onChange = { repo.updateSettings(settings.copy(goalMode = if (it) "net" else "gross"), pushToCloud = true) }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Diária (R$)", goalDaily, { goalDaily = it }, Modifier.weight(1f))
                NumField("Semanal (R$)", goalWeekly, { goalWeekly = it }, Modifier.weight(1f))
                NumField("Mensal (R$)", goalMonthly, { goalMonthly = it }, Modifier.weight(1f))
            }
        }

        SectionCard("6. Manutenção por hodômetro") {
            NumField("Hodômetro atual (opcional se abastecer)", odoFallback, { odoFallback = it }, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Óleo (km)", oilInterval, { oilInterval = it }, Modifier.weight(1f))
                NumField("Pneus (km)", tiresInterval, { tiresInterval = it }, Modifier.weight(1f))
                NumField("Revisão (km)", serviceInterval, { serviceInterval = it }, Modifier.weight(1f))
            }
        }

        SectionCard("7. Custos e metas do semáforo") {
            val autoFuelNote = buildString {
                if (fuelSummary.averageKmPerL != null) {
                    append("Consumo km/L automático (${fuelSummary.validIntervals} tanque(s) cheio(s)). ")
                } else {
                    append("Consumo provisório até você registrar 2 tanques cheios na aba Gasolina. ")
                }
                if (fuelSummary.latestPricePerLiter != null) {
                    append("Preço/L sempre vem do último abastecimento.")
                }
            }
            Text(autoFuelNote, color = RotaColors.Green, fontSize = 12.sp)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Consumo (km/L)", consumption, { consumption = it }, Modifier.weight(1f))
                NumField("Preço/L (R$)", fuelPrice, { fuelPrice = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Manutenção (R$/km)", maintRate, { maintRate = it }, Modifier.weight(1f))
                NumField("Pneus (R$/km)", tiresRate, { tiresRate = it }, Modifier.weight(1f))
            }
            Text("Metas do semáforo", color = RotaColors.TextSecondary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Verde R$/km", greenKm, { greenKm = it }, Modifier.weight(1f))
                NumField("Amarelo R$/km", yellowKm, { yellowKm = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Verde R$/h", greenH, { greenH = it }, Modifier.weight(1f))
                NumField("Amarelo R$/h", yellowH, { yellowH = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Nota verde ≥", passGreen, { passGreen = it }, Modifier.weight(1f))
                NumField("Nota amarela ≥", passYellow, { passYellow = it }, Modifier.weight(1f))
            }
            NumField("Lucro líq. mínimo verde (R$)", greenNet, { greenNet = it }, Modifier.fillMaxWidth())

            Button(
                onClick = {
                    val updatedMaint = settings.maintenanceItems.map { item ->
                        when (item.id) {
                            "oil" -> item.copy(intervalKm = parseNum(oilInterval).coerceAtLeast(1000.0))
                            "tires" -> item.copy(intervalKm = parseNum(tiresInterval).coerceAtLeast(1000.0))
                            "service" -> item.copy(intervalKm = parseNum(serviceInterval).coerceAtLeast(1000.0))
                            else -> item
                        }
                    }
                    repo.updateSettings(
                        settings.copy(
                            consumptionKmPerL = fuelSummary.averageKmPerL ?: parseNum(consumption).coerceAtLeast(1.0),
                            fuelPricePerL = fuelSummary.latestPricePerLiter ?: parseNum(fuelPrice).coerceAtLeast(0.0),
                            maintenancePerKm = parseNum(maintRate).coerceAtLeast(0.0),
                            tiresPerKm = parseNum(tiresRate).coerceAtLeast(0.0),
                            greenMinPerKm = parseNum(greenKm).coerceAtLeast(0.0),
                            yellowMinPerKm = parseNum(yellowKm).coerceAtLeast(0.0),
                            greenMinPerHour = parseNum(greenH).coerceAtLeast(0.0),
                            yellowMinPerHour = parseNum(yellowH).coerceAtLeast(0.0),
                            passengerGreenMinRating = parseNum(passGreen).coerceIn(3.0, 5.0),
                            passengerYellowMinRating = parseNum(passYellow).coerceIn(3.0, 5.0),
                            greenMinNetProfit = parseNum(greenNet).coerceAtLeast(0.0),
                            avoidAreas = avoidAreas.trim(),
                            homeAreas = homeAreas.trim(),
                            dailyGoalAmount = parseNum(goalDaily).coerceAtLeast(0.0),
                            weeklyGoalAmount = parseNum(goalWeekly).coerceAtLeast(0.0),
                            monthlyGoalAmount = parseNum(goalMonthly).coerceAtLeast(0.0),
                            currentOdometerFallbackKm = parseNum(odoFallback).coerceAtLeast(0.0),
                            maintenanceItems = updatedMaint
                        ),
                        pushToCloud = true
                    )
                    saveFeedback = if (session != null) {
                        "Salvo localmente e enviado ao Rota web."
                    } else {
                        "Configurações salvas."
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Salvar custos, metas e filtros")
            }
            if (saveFeedback.isNotBlank()) {
                Text(saveFeedback, color = RotaColors.Green, fontSize = 12.sp)
            }
        }

        // 8. Supabase Sync
        SectionCard("8. Conta Rota (Supabase)") {
            if (session != null) {
                Text(
                    "Conectado: ${session!!.email}",
                    color = RotaColors.Green,
                    fontWeight = FontWeight.SemiBold
                )
                if (syncMessage.isNotBlank()) {
                    Text(syncMessage, color = RotaColors.TextSecondary, fontSize = 12.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { scope.launch { repo.syncPending() } },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Sincronizar")
                    }
                    OutlinedButton(
                        onClick = { scope.launch { repo.pullRotaSettings() } },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Puxar metas")
                    }
                }
                OutlinedButton(
                    onClick = { scope.launch { repo.pushRotaSettings() } },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Enviar metas e custos para o Rota web")
                }
                TextButton(onClick = { repo.signOut() }) {
                    Text("Sair da conta", color = RotaColors.Red)
                }
            } else {
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("E-mail da sua conta Rota") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Senha (opcional se usar link/código)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        scope.launch {
                            authFeedback = when (val res = repo.signInWithPassword(email, password)) {
                                is ApiResult.Ok -> "Conectado!"
                                is ApiResult.Err -> res.message
                            }
                        }
                    },
                    enabled = email.isNotBlank() && password.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Entrar com senha")
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            authFeedback = when (val res = repo.sendMagicLink(email)) {
                                is ApiResult.Ok -> "Link/código enviado para $email."
                                is ApiResult.Err -> res.message
                            }
                        }
                    },
                    enabled = email.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Enviar link mágico (cota 2/h)")
                }
                OutlinedTextField(
                    value = otpCode,
                    onValueChange = { otpCode = it },
                    label = { Text("Ou cole o código do e-mail") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            authFeedback = when (val res = repo.verifyOtpCode(email, otpCode)) {
                                is ApiResult.Ok -> "Conectado!"
                                is ApiResult.Err -> res.message
                            }
                        }
                    },
                    enabled = email.isNotBlank() && otpCode.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Confirmar código")
                }
                if (authFeedback.isNotBlank()) {
                    Text(authFeedback, color = RotaColors.TextSecondary, fontSize = 12.sp)
                }
            }
        }

        // 9. Diagnostic capture (in case Uber changes card text)
        SectionCard("9. Atualizações do app (v${BuildConfig.VERSION_NAME})") {
            Text(
                "Atualiza por cima com a mesma assinatura — mantém dados, login e permissões.",
                color = RotaColors.TextSecondary,
                fontSize = 12.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            updateStatus = "Verificando…"
                            when (val res = AppUpdater.checkLatestRelease()) {
                                is UpdateCheckResult.Found -> {
                                    updateInfo = res.info
                                    updateStatus = if (res.info.isUpdateAvailable) {
                                        "Nova versão encontrada: ${res.info.versionTag}"
                                    } else {
                                        "Você já está na versão mais recente (${res.info.versionTag})."
                                    }
                                }
                                is UpdateCheckResult.NoReleaseYet -> {
                                    updateInfo = null
                                    updateStatus = res.message
                                }
                                is UpdateCheckResult.Error -> {
                                    updateInfo = null
                                    updateStatus = res.message
                                }
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Verificar")
                }
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdater.RELEASES_PAGE_URL))
                        context.startActivity(intent)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Ver Releases")
                }
            }
            val found = updateInfo
            if (found != null && found.isUpdateAvailable) {
                Button(
                    onClick = {
                        scope.launch {
                            updateProgress = 0f
                            updateStatus = "Baixando ${found.versionTag}…"
                            val res = AppUpdater.downloadAndInstall(context, found.apkUrl) { p ->
                                updateProgress = p
                            }
                            updateProgress = null
                            updateStatus = res.fold(
                                onSuccess = { "Instalador aberto. Toque em Atualizar." },
                                onFailure = { it.localizedMessage ?: "Falha ao baixar." }
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (updateProgress != null) "Baixando… ${((updateProgress ?: 0f) * 100).toInt()}%"
                        else "Baixar e instalar ${found.versionTag}"
                    )
                }
            }
            if (updateStatus.isNotBlank()) {
                Text(updateStatus, color = RotaColors.TextSecondary, fontSize = 12.sp)
            }
        }

        SectionCard("10. Diagnóstico de layout da Uber") {
            ToggleRow(
                title = "Salvar texto bruto localmente para diagnóstico",
                checked = settings.diagnosticCaptureEnabled,
                onChange = { repo.updateSettings(settings.copy(diagnosticCaptureEnabled = it)) }
            )
            Text(
                "${diagnostics.size} captura(s) salvas somente neste aparelho.",
                color = RotaColors.TextSecondary,
                fontSize = 12.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val text = diagnostics.joinToString("\n\n") {
                            "[${it.screenKind}] ${it.rawText}"
                        }
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("Rota diagnóstico", text))
                    },
                    enabled = diagnostics.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Copiar capturas")
                }
                TextButton(onClick = { repo.clearDiagnostics() }) {
                    Text("Limpar", color = RotaColors.Red)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun PreviewPill(
    label: String,
    value: String,
    color: Color,
    fontScale: Float,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(color, RoundedCornerShape(8.dp))
            .padding(vertical = 5.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, color = Color(0xFFE2E8F0), fontSize = (8.5f * fontScale).sp, fontWeight = FontWeight.Bold)
        Text(value, color = Color.White, fontSize = (12.5f * fontScale).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Text(label, color = RotaColors.TextPrimary, fontSize = 12.5.sp)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = RotaColors.Surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, color = RotaColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            content()
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    ok: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "${if (ok) "✓" else "!"} $title",
                color = if (ok) RotaColors.Green else RotaColors.Yellow,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp
            )
            Text(subtitle, color = RotaColors.TextSecondary, fontSize = 11.5.sp)
        }
        TextButton(onClick = onAction) {
            Text(actionLabel)
        }
    }
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = RotaColors.TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
