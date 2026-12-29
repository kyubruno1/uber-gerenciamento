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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.rota.copiloto.data.ApiResult
import com.rota.copiloto.data.RideRepository
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun SettingsTab(
    repo: RideRepository,
    overlayAllowed: Boolean,
    a11yAllowed: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ptBr = Locale("pt", "BR")

    val settings by repo.settings.collectAsState()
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
        mutableStateOf("%.1f".format(ptBr, settings.consumptionKmPerL))
    }
    var fuelPrice by remember(settings.fuelPricePerL) {
        mutableStateOf("%.2f".format(ptBr, settings.fuelPricePerL))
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
    var saveFeedback by remember { mutableStateOf("") }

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
                subtitle = if (notifGranted) "Liberadas" else "Para confirmar/ajustar corridas aceitas",
                ok = notifGranted,
                actionLabel = "Permitir",
                onAction = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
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

        // 2. Operation toggles
        SectionCard("2. Funcionamento") {
            ToggleRow(
                title = "Mostrar card flutuante",
                checked = settings.overlayEnabled,
                onChange = { repo.updateSettings(settings.copy(overlayEnabled = it)) }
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

        // 3. Vehicle costs and thresholds
        SectionCard("3. Veículo, custos e metas do semáforo") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Consumo (km/L)", consumption, { consumption = it }, Modifier.weight(1f))
                NumField("Combustível (R$/L)", fuelPrice, { fuelPrice = it }, Modifier.weight(1f))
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
            NumField("Lucro líq. mínimo verde (R$)", greenNet, { greenNet = it }, Modifier.fillMaxWidth())

            Button(
                onClick = {
                    repo.updateSettings(
                        settings.copy(
                            consumptionKmPerL = parseNum(consumption).coerceAtLeast(1.0),
                            fuelPricePerL = parseNum(fuelPrice).coerceAtLeast(0.0),
                            maintenancePerKm = parseNum(maintRate).coerceAtLeast(0.0),
                            tiresPerKm = parseNum(tiresRate).coerceAtLeast(0.0),
                            greenMinPerKm = parseNum(greenKm).coerceAtLeast(0.0),
                            yellowMinPerKm = parseNum(yellowKm).coerceAtLeast(0.0),
                            greenMinPerHour = parseNum(greenH).coerceAtLeast(0.0),
                            yellowMinPerHour = parseNum(yellowH).coerceAtLeast(0.0),
                            greenMinNetProfit = parseNum(greenNet).coerceAtLeast(0.0)
                        )
                    )
                    saveFeedback = "Configurações salvas."
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Salvar custos e metas")
            }
            if (saveFeedback.isNotBlank()) {
                Text(saveFeedback, color = RotaColors.Green, fontSize = 12.sp)
            }
        }

        // 4. Supabase Sync
        SectionCard("4. Conta Rota (Supabase)") {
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
                        Text("Puxar custos")
                    }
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

        // 5. Diagnostic capture (in case Uber changes card text)
        SectionCard("5. Diagnóstico de layout da Uber") {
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
