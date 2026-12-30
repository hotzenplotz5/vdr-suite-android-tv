package de.vdrsuite.tv.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.vdrsuite.tv.core.domain.model.DeviceAuthStatus
import de.vdrsuite.tv.core.domain.model.PairingStatus
import de.vdrsuite.tv.core.ui.components.TvActionButton
import de.vdrsuite.tv.core.ui.theme.VdrSuiteColors

/**
 * Simplified Android TV Settings:
 * - When unpaired: clean centered 2-step Setup Wizard (Server -> Code & Activate).
 * - When paired: calm single-column settings with expandable "Diagnose & Über" section.
 */
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onServerUrlChanged: (String) -> Unit,
    onCheckConnection: () -> Unit,
    onStartPairing: () -> Unit,
    onPollPairing: () -> Unit,
    onActivateDevice: () -> Unit,
    onRetryPersist: () -> Unit,
    onVerifyDeviceAuth: () -> Unit,
    onClearCredential: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isPaired = uiState.authStatus is DeviceAuthStatus.Verified ||
        uiState.authStatus is DeviceAuthStatus.StoredUnverified ||
        uiState.authStatus is DeviceAuthStatus.NetworkError
    var showDiagnostics by remember { mutableStateOf(false) }
    var confirmUnpair by remember(isPaired) { mutableStateOf(false) }

    Column(
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 40.dp, vertical = 26.dp),
    ) {
        Text(
            text = if (isPaired) "Einstellungen" else "VDR-Suite einrichten",
            color = VdrSuiteColors.TextPrimary,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
        )

        if (!isPaired || uiState.activePairing != null || uiState.hasPendingUnpersistedCredential) {
            // Guided Setup / Pairing Flow
            SettingsCard(title = "VDR-Suite-Server") {
                val hint = if (uiState.buildInfo?.allowLanHttp == true) {
                    "z. B. http://192.168.0.10:18080 oder https://vdr.local/vdr-suite"
                } else {
                    "HTTPS-Adresse ohne /api/v1 (z. B. https://vdr.local/vdr-suite)"
                }
                Text(text = hint, color = VdrSuiteColors.TextMuted, fontSize = 14.sp)
                Spacer(modifier = Modifier.height(10.dp))

                val placeholderUrl = if (uiState.buildInfo?.allowLanHttp == true) {
                    "http://192.168.0.10:18080"
                } else {
                    "https://vdr.local/vdr-suite"
                }
                OutlinedTextField(
                    value = uiState.serverUrlInput,
                    onValueChange = onServerUrlChanged,
                    singleLine = true,
                    placeholder = { Text(placeholderUrl, color = VdrSuiteColors.TextHint) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onCheckConnection() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = VdrSuiteColors.FocusAccent,
                        unfocusedBorderColor = VdrSuiteColors.BorderSubtle,
                        focusedTextColor = VdrSuiteColors.TextPrimary,
                        unfocusedTextColor = VdrSuiteColors.TextPrimary,
                        cursorColor = VdrSuiteColors.FocusAccent,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                uiState.urlValidationError?.let { err ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(text = err, color = VdrSuiteColors.StatusError, fontSize = 14.sp)
                }

                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (uiState.hasPendingUnpersistedCredential) {
                        TvActionButton(
                            label = "Speichern wiederholen",
                            primary = true,
                            enabled = !uiState.isBusy,
                            onClick = onRetryPersist,
                        )
                    } else if (uiState.activePairing == null) {
                        TvActionButton(
                            label = "Gerät koppeln",
                            primary = true,
                            enabled = !uiState.isBusy,
                            onClick = onStartPairing,
                        )
                        TvActionButton(
                            label = "Server testen",
                            enabled = !uiState.isBusy,
                            onClick = onCheckConnection,
                        )
                    }
                }

                uiState.discoverySummary?.let { summary ->
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Server erreichbar · VDR-Suite ${summary.serverVersion}",
                        color = VdrSuiteColors.StatusVerified,
                        fontSize = 14.sp,
                    )
                }
                uiState.discoveryError?.let { err ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(text = err, color = VdrSuiteColors.StatusError, fontSize = 14.sp)
                }
            }

            uiState.activePairing?.let { pairing ->
                SettingsCard(title = "Code im VDR-Suite-Admin freigeben") {
                    Text(
                        text = "Öffne im Browser Einstellungen → Gekoppelte Geräte (TV & Apps) und gib diesen Code frei:",
                        color = VdrSuiteColors.TextSecondary,
                        fontSize = 15.sp,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = pairing.userCode,
                        color = VdrSuiteColors.TextPrimary,
                        fontSize = 40.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 6.sp,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvActionButton(
                            label = "Status prüfen",
                            primary = pairing.status != PairingStatus.APPROVED,
                            enabled = !uiState.isBusy,
                            onClick = onPollPairing,
                        )
                        TvActionButton(
                            label = "Aktivieren",
                            primary = pairing.status == PairingStatus.APPROVED,
                            enabled = !uiState.isBusy && pairing.status == PairingStatus.APPROVED,
                            onClick = onActivateDevice,
                        )
                    }
                }
            }
        } else {
            // Clean Daily Settings (when already paired)
            val statusSummary = when (val auth = uiState.authStatus) {
                is DeviceAuthStatus.Verified -> "Verbunden · Server ${auth.serverVersion}"
                is DeviceAuthStatus.StoredUnverified -> "Gekoppelt · Verbindung wird geprüft …"
                is DeviceAuthStatus.NetworkError -> "Server momentan nicht erreichbar"
                else -> "Gekoppelt"
            }

            SettingsCard(title = "Verbindung") {
                Text(
                    text = uiState.savedServerUrl.orEmpty(),
                    color = VdrSuiteColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = statusSummary,
                    color = if (uiState.authStatus is DeviceAuthStatus.Verified) {
                        VdrSuiteColors.StatusVerified
                    } else {
                        VdrSuiteColors.TextMuted
                    },
                    fontSize = 14.sp,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvActionButton(
                        label = "Verbindung prüfen",
                        primary = true,
                        enabled = !uiState.isBusy,
                        onClick = onVerifyDeviceAuth,
                    )
                    TvActionButton(
                        label = if (showDiagnostics) "Diagnose ausblenden" else "Diagnose & Über",
                        onClick = { showDiagnostics = !showDiagnostics },
                    )
                    if (!confirmUnpair) {
                        TvActionButton(
                            label = "Gerät entkoppeln",
                            enabled = !uiState.isBusy,
                            onClick = { confirmUnpair = true },
                        )
                    } else {
                        TvActionButton(
                            label = "Wirklich entkoppeln?",
                            enabled = !uiState.isBusy,
                            onClick = {
                                confirmUnpair = false
                                onClearCredential()
                            },
                        )
                        TvActionButton(
                            label = "Abbrechen",
                            enabled = !uiState.isBusy,
                            onClick = { confirmUnpair = false },
                        )
                    }
                }
            }
        }

        uiState.busyLabel?.let { label ->
            Text(text = label, color = VdrSuiteColors.FocusAccent, fontSize = 14.sp)
        }
        uiState.pairingMessage?.let { msg ->
            Text(text = msg, color = VdrSuiteColors.TextPrimary, fontSize = 14.sp)
        }
        uiState.pairingError?.let { err ->
            Text(text = err, color = VdrSuiteColors.StatusError, fontSize = 14.sp)
        }

        if (showDiagnostics) {
            val summary = when (val auth = uiState.authStatus) {
                is DeviceAuthStatus.Verified -> auth.summary
                is DeviceAuthStatus.StoredUnverified -> auth.summary
                is DeviceAuthStatus.RejectedByServer -> auth.summary
                is DeviceAuthStatus.NetworkError -> auth.summary
                else -> null
            }
            SettingsCard(title = "Diagnose & Über (geheimnisfrei)") {
                DiagRow("Device-ID", summary?.deviceId ?: "—")
                DiagRow("Credential-ID", summary?.credentialId ?: "—")
                DiagRow("Actor-ID", summary?.actorId ?: "—")
                DiagRow("Gerät", uiState.buildInfo?.deviceDisplayName ?: "Android TV")
                DiagRow("App-Build", uiState.buildInfo?.footerLabel ?: "—")
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(VdrSuiteColors.SurfaceCard)
            .padding(24.dp),
    ) {
        Text(
            text = title,
            color = VdrSuiteColors.TextPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Text(text = label, color = VdrSuiteColors.TextMuted, fontSize = 14.sp)
        Text(text = value, color = VdrSuiteColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}
