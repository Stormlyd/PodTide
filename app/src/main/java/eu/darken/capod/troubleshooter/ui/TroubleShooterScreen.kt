package eu.darken.capod.troubleshooter.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.twotone.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import eu.darken.capod.R
import eu.darken.capod.common.compose.Preview2
import eu.darken.capod.common.compose.PreviewWrapper
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.darken.capod.common.error.ErrorEventHandler
import eu.darken.capod.common.navigation.NavigationEventHandler
import eu.darken.capod.pods.core.apple.aap.AapFailureReason
import kotlinx.coroutines.launch

@Composable
fun TroubleShooterScreenHost(vm: TroubleShooterViewModel = hiltViewModel()) {
    ErrorEventHandler(vm)
    NavigationEventHandler(vm)

    val state by vm.state.collectAsStateWithLifecycle(initialValue = null)
    state?.let {
        TroubleShooterScreen(
            state = it,
            onStart = { vm.troubleShootBle() },
            onRetry = { vm.troubleShootBle() },
            onRetryAapAll = { vm.retryAllAapConnections() },
            onToggleHfpXaplFix = { enabled -> vm.setHfpXaplFixEnabled(enabled) },
            onRequestXposedScope = { vm.requestXposedBluetoothScope() },
            onNavigateUp = { vm.navUp() },
        )
    }
}

@Composable
fun TroubleShooterScreen(
    state: TroubleShooterViewModel.State,
    onStart: () -> Unit,
    onRetry: () -> Unit,
    onNavigateUp: () -> Unit,
    onRetryAapAll: () -> Unit = {},
    onToggleHfpXaplFix: (Boolean) -> Unit = {},
    onRequestXposedScope: () -> Unit = {},
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val copiedMessage = stringResource(R.string.troubleshooter_aap_copied)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.troubleshooter_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateUp) {
                        Icon(
                            imageVector = Icons.AutoMirrored.TwoTone.ArrowBack,
                            contentDescription = null,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding),
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                ) {
                    when (val bleState = state.bleState) {
                        is TroubleShooterViewModel.BleState.Intro -> {
                            IntroContent(onStart = onStart)
                        }

                        is TroubleShooterViewModel.BleState.Working -> {
                            WorkingContent(state = bleState)
                        }

                        is TroubleShooterViewModel.BleState.Result -> {
                            ResultContent(state = bleState, onRetry = onRetry)
                        }
                    }
                }
            }

            state.aapDiagnostics?.let { diag ->
                AapDiagnosticsCard(
                    diagnostics = diag,
                    onCopyReport = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(ClipData.newPlainText("PodTide AAP Diagnostics", diag.reportText))
                        scope.launch { snackbarHostState.showSnackbar(copiedMessage) }
                    },
                    onRetryAll = onRetryAapAll,
                    onToggleHfpXaplFix = onToggleHfpXaplFix,
                    onRequestXposedScope = onRequestXposedScope,
                )
            }
        }
    }
}

@Composable
private fun AapDiagnosticsCard(
    diagnostics: TroubleShooterViewModel.AapDiagnosticsState,
    onCopyReport: () -> Unit,
    onRetryAll: () -> Unit,
    onToggleHfpXaplFix: (Boolean) -> Unit = {},
    onRequestXposedScope: () -> Unit = {},
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.troubleshooter_aap_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(R.string.troubleshooter_aap_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val xposed = diagnostics.xposedSnapshot
            if (xposed.isModuleActive) {
                val frameworkLabel = xposed.frameworkName?.takeIf { it.isNotBlank() } ?: "LSPosed"
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.troubleshooter_xposed_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (xposed.isBluetoothInScope) {
                                stringResource(R.string.troubleshooter_xposed_status_ready, frameworkLabel)
                            } else {
                                stringResource(R.string.troubleshooter_xposed_status_scope_missing, frameworkLabel)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (xposed.isBluetoothInScope) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        )
                        if (!xposed.isBluetoothInScope) {
                            OutlinedButton(
                                onClick = onRequestXposedScope,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(text = stringResource(R.string.troubleshooter_xposed_request_scope))
                            }
                        }
                        HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.troubleshooter_xposed_hfp_guard_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = stringResource(R.string.troubleshooter_xposed_hfp_guard_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = xposed.hfpXaplFixEnabled,
                                onCheckedChange = onToggleHfpXaplFix,
                            )
                        }
                    }
                }
            }

            if (diagnostics.devices.isEmpty()) {
                Text(
                    text = stringResource(R.string.troubleshooter_aap_no_devices),
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                diagnostics.devices.forEachIndexed { idx, item ->
                    if (idx > 0) HorizontalDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "${item.label} (${item.modelLabel} · ${item.redactedAddress})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                        )
                        val reasonSummary = when {
                            item.failureReason.isPhoneStackUnsupported ->
                                stringResource(R.string.podtide_aap_banner_phone_unsupported_body)
                            item.failureReason.isChannelContention ->
                                stringResource(R.string.podtide_aap_banner_channel_occupied_body)
                            item.failureReason == AapFailureReason.HANDSHAKE_TIMEOUT ||
                                item.failureReason == AapFailureReason.IO_ERROR ->
                                stringResource(R.string.podtide_aap_banner_timeout_body)
                            else -> null
                        }
                        if (reasonSummary != null) {
                            Text(
                                text = reasonSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = diagnostics.reportText,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(12.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onCopyReport,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.troubleshooter_aap_copy_report))
                }
                if (diagnostics.devices.isNotEmpty()) {
                    Button(
                        onClick = onRetryAll,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = stringResource(R.string.troubleshooter_aap_retry_all))
                    }
                }
            }
        }
    }
}

@Composable
private fun IntroContent(onStart: () -> Unit) {
    Text(
        text = stringResource(R.string.troubleshooter_ble_intro_title),
        style = MaterialTheme.typography.titleMedium,
    )

    Spacer(modifier = Modifier.height(4.dp))

    Text(
        text = stringResource(R.string.troubleshooter_ble_intro_body1),
        style = MaterialTheme.typography.bodyMedium,
    )

    Spacer(modifier = Modifier.height(16.dp))

    Button(
        onClick = onStart,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text = stringResource(R.string.troubleshooter_ble_intro_start_action))
    }
}

@Composable
private fun WorkingContent(state: TroubleShooterViewModel.BleState.Working) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator()

        Spacer(modifier = Modifier.width(8.dp))

        Column {
            Text(
                text = stringResource(R.string.troubleshooter_ble_process_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.troubleshooter_ble_process_subtile),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Text(
        text = state.allSteps.mapIndexed { index, step -> "#$index: $step" }.joinToString("\n"),
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun ResultContent(
    state: TroubleShooterViewModel.BleState.Result,
    onRetry: () -> Unit,
) {
    when (state) {
        is TroubleShooterViewModel.BleState.Result.Success -> {
            Text(
                text = stringResource(R.string.troubleshooter_ble_result_success_title),
                style = MaterialTheme.typography.titleMedium,
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = stringResource(R.string.troubleshooter_ble_result_success_body),
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        is TroubleShooterViewModel.BleState.Result.Failure -> {
            Text(
                text = stringResource(R.string.troubleshooter_ble_result_failure_title),
                style = MaterialTheme.typography.titleMedium,
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = when (state.failureType) {
                    TroubleShooterViewModel.BleState.Result.Failure.Type.PHONE ->
                        stringResource(R.string.troubleshooter_ble_result_failure_phone_body)

                    TroubleShooterViewModel.BleState.Result.Failure.Type.HEADPHONES ->
                        stringResource(R.string.troubleshooter_ble_result_failure_phone_headphones)
                },
                style = MaterialTheme.typography.bodyMedium,
            )

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.general_check_action))
            }
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Text(
        text = state.history.mapIndexed { index, step -> "#$index: $step" }.joinToString("\n"),
        style = MaterialTheme.typography.bodySmall,
    )
}

@Preview2
@Composable
private fun TroubleShooterScreenPreview() = PreviewWrapper {
    TroubleShooterScreen(
        state = TroubleShooterViewModel.State(
            bleState = TroubleShooterViewModel.BleState.Intro(),
        ),
        onStart = {},
        onRetry = {},
        onNavigateUp = {},
    )
}
