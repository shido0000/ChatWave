package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.widget.Toast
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.local.AppPreferences
import com.example.data.local.EntitlementEntity
import com.example.data.local.UserEntity
import com.example.payments.PayPalPaymentProvider
import com.example.payments.PaymentProvider
import com.example.payments.PremiumPlan
import com.example.ui.components.AvatarCircle
import com.example.ui.theme.ChatWaveTheme
import com.example.ui.theme.Spacing
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    user: UserEntity?,
    preferences: AppPreferences,
    isAdmin: Boolean,
    entitlements: List<EntitlementEntity>,
    paymentProvider: PaymentProvider,
    onUpdateProfile: (String, String) -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onNotificationsChange: (Boolean) -> Unit,
    onShowSenderChange: (Boolean) -> Unit,
    onExportMetadataJson: suspend () -> String,
    onImportMetadataJson: (String) -> Unit,
    onExportKeysBackup: (String) -> Result<String>,
    onImportKeysBackup: (String, String) -> Unit,
    onPurchasePlan: (PremiumPlan) -> Unit,
    onRestorePurchases: () -> Unit,
    onOpenAdmin: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var displayName by remember(user?.displayName) { mutableStateOf(user?.displayName ?: "") }
    var about by remember(user?.about) { mutableStateOf(user?.about ?: "") }

    var pendingPassphraseForExport by remember { mutableStateOf<String?>(null) }
    var showExportKeysPassDialog by remember { mutableStateOf(false) }
    var pendingImportedKeyJson by remember { mutableStateOf<String?>(null) }
    var showImportKeysPassDialog by remember { mutableStateOf(false) }
    var passphraseInput by remember { mutableStateOf("") }
    var checkoutPlan by remember { mutableStateOf<PremiumPlan?>(null) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        onNotificationsChange(granted)
    }

    val exportMetaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val data = onExportMetadataJson()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(data.toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess {
                    Toast.makeText(context, context.getString(R.string.settings_backup_success), Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(context, context.getString(R.string.settings_backup_error, err.localizedMessage ?: ""), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val importMetaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                onImportMetadataJson(raw)
            }.onFailure { err ->
                Toast.makeText(context, context.getString(R.string.settings_backup_error, err.localizedMessage ?: ""), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val exportKeysLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val pass = pendingPassphraseForExport
        pendingPassphraseForExport = null
        if (uri != null && !pass.isNullOrBlank()) {
            onExportKeysBackup(pass).onSuccess { encryptedJson ->
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(encryptedJson.toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess {
                    Toast.makeText(context, context.getString(R.string.settings_backup_success), Toast.LENGTH_SHORT).show()
                }
            }.onFailure { err ->
                Toast.makeText(context, context.getString(R.string.settings_backup_error, err.localizedMessage ?: ""), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val importKeysLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                pendingImportedKeyJson = raw
                passphraseInput = ""
                showImportKeysPassDialog = true
            }
        }
    }

    val currencyFormatter = remember(preferences.languageTag) {
        NumberFormat.getCurrencyInstance(Locale.forLanguageTag(preferences.languageTag)).apply {
            currency = Currency.getInstance("USD")
        }
    }
    val proPrice = remember(currencyFormatter) { currencyFormatter.format(PremiumPlan.PRO.priceUsd) }
    val lifetimePrice = remember(currencyFormatter) { currencyFormatter.format(PremiumPlan.LIFETIME.priceUsd) }

    val activePlanLabel = when {
        isAdmin -> stringResource(R.string.settings_plan_admin)
        entitlements.any { it.active && it.plan == PremiumPlan.LIFETIME.id } -> stringResource(R.string.settings_plan_lifetime)
        entitlements.any { it.active && it.plan == PremiumPlan.PRO.id } -> stringResource(R.string.settings_plan_pro)
        else -> stringResource(R.string.settings_plan_free)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.settings_title)) })
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            // Profile card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        AvatarCircle(name = user?.displayName ?: "U", photoUrl = user?.photoUrl, isOnline = true, size = 56.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(stringResource(R.string.settings_profile_section), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                            Text(user?.uid ?: "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        label = { Text(stringResource(R.string.auth_display_name_label)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_name_input"),
                    )
                    OutlinedTextField(
                        value = about,
                        onValueChange = { about = it },
                        label = { Text(stringResource(R.string.auth_about_label)) },
                        maxLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_about_input"),
                    )
                    Button(
                        onClick = { onUpdateProfile(displayName.trim(), about.trim()) },
                        enabled = displayName.isNotBlank(),
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("settings_save_profile_button"),
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }

            // Appearance & Language
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.settings_appearance_section), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(Spacing.xxs))
                    Text(stringResource(R.string.settings_theme_label), style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        ThemeMode.entries.forEach { mode ->
                            val label = when (mode) {
                                ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
                                ThemeMode.LIGHT -> stringResource(R.string.theme_light)
                                ThemeMode.DARK -> stringResource(R.string.theme_dark)
                            }
                            FilterChip(
                                selected = preferences.themeMode == mode,
                                onClick = { onSelectTheme(mode) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("settings_theme_${mode.storageValue}"),
                            )
                        }
                    }
                    Spacer(Modifier.height(Spacing.xs))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.settings_language_label), style = MaterialTheme.typography.labelLarge)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        FilterChip(
                            selected = preferences.languageTag == "en",
                            onClick = { onSelectLanguage("en") },
                            label = { Text(stringResource(R.string.lang_english)) },
                            modifier = Modifier.testTag("settings_lang_en"),
                        )
                        FilterChip(
                            selected = preferences.languageTag == "es",
                            onClick = { onSelectLanguage("es") },
                            label = { Text(stringResource(R.string.lang_spanish)) },
                            modifier = Modifier.testTag("settings_lang_es"),
                        )
                    }
                }
            }

            // Notifications
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.settings_notifications_section), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_notifications_enabled),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f).padding(end = Spacing.sm),
                        )
                        Switch(
                            checked = preferences.notificationsEnabled,
                            onCheckedChange = { enable ->
                                if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onNotificationsChange(enable)
                                }
                            },
                            modifier = Modifier.testTag("settings_notifications_switch"),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_notifications_privacy),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f).padding(end = Spacing.sm),
                        )
                        Switch(
                            checked = preferences.showSenderInNotifications,
                            onCheckedChange = onShowSenderChange,
                            modifier = Modifier.testTag("settings_notifications_privacy_switch"),
                        )
                    }
                }
            }

            // Storage & Encrypted Backup
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Backup, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.settings_backup_section), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { exportMetaLauncher.launch("chatwave_metadata_backup.json") },
                        modifier = Modifier.fillMaxWidth().testTag("export_metadata_button"),
                    ) {
                        Text(stringResource(R.string.settings_export_metadata))
                    }
                    OutlinedButton(
                        onClick = { importMetaLauncher.launch(arrayOf("application/json", "*/*")) },
                        modifier = Modifier.fillMaxWidth().testTag("import_metadata_button"),
                    ) {
                        Text(stringResource(R.string.settings_import_metadata))
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = Spacing.xxs))
                    OutlinedButton(
                        onClick = {
                            passphraseInput = ""
                            showExportKeysPassDialog = true
                        },
                        modifier = Modifier.fillMaxWidth().testTag("export_keys_button"),
                    ) {
                        Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Spacing.xs))
                        Text(stringResource(R.string.settings_export_keys))
                    }
                    OutlinedButton(
                        onClick = { importKeysLauncher.launch(arrayOf("application/json", "*/*")) },
                        modifier = Modifier.fillMaxWidth().testTag("import_keys_button"),
                    ) {
                        Text(stringResource(R.string.settings_import_keys))
                    }
                }
            }

            // ChatWave Pro & PayPal
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Star, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.settings_premium_section), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xxs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(activePlanLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Text(
                        text = stringResource(
                            if (paymentProvider.isSimulatedMode) R.string.settings_paypal_mode_sim else R.string.settings_paypal_mode_live,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Spacing.xxs))
                    Button(
                        onClick = { checkoutPlan = PremiumPlan.PRO },
                        modifier = Modifier.fillMaxWidth().testTag("upgrade_pro_button"),
                    ) {
                        Text(stringResource(R.string.settings_upgrade_pro, proPrice))
                    }
                    OutlinedButton(
                        onClick = { checkoutPlan = PremiumPlan.LIFETIME },
                        modifier = Modifier.fillMaxWidth().testTag("upgrade_lifetime_button"),
                    ) {
                        Text(stringResource(R.string.settings_upgrade_lifetime, lifetimePrice))
                    }
                    TextButton(
                        onClick = onRestorePurchases,
                        modifier = Modifier.align(Alignment.End).testTag("restore_purchases_button"),
                    ) {
                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Spacing.xxs))
                        Text(stringResource(R.string.settings_restore_purchases))
                    }
                }
            }

            // Admin & Sign Out
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.settings_admin_section), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onOpenAdmin,
                        modifier = Modifier.fillMaxWidth().testTag("open_admin_button"),
                    ) {
                        Text(stringResource(R.string.settings_admin_open))
                    }
                    Button(
                        onClick = onSignOut,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("sign_out_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                        Spacer(Modifier.width(Spacing.xs))
                        Text(stringResource(R.string.settings_sign_out))
                    }
                }
            }
            Spacer(Modifier.height(Spacing.lg))
        }
    }

    if (showExportKeysPassDialog) {
        AlertDialog(
            onDismissRequest = { showExportKeysPassDialog = false },
            title = { Text(stringResource(R.string.settings_export_keys)) },
            text = {
                OutlinedTextField(
                    value = passphraseInput,
                    onValueChange = { passphraseInput = it },
                    label = { Text(stringResource(R.string.settings_backup_passphrase_hint)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("export_keys_passphrase_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showExportKeysPassDialog = false
                        pendingPassphraseForExport = passphraseInput
                        exportKeysLauncher.launch("chatwave_e2ee_keys.json")
                    },
                    enabled = passphraseInput.length >= 4,
                    modifier = Modifier.testTag("export_keys_confirm_button"),
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showExportKeysPassDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showImportKeysPassDialog && pendingImportedKeyJson != null) {
        AlertDialog(
            onDismissRequest = {
                showImportKeysPassDialog = false
                pendingImportedKeyJson = null
            },
            title = { Text(stringResource(R.string.settings_import_keys)) },
            text = {
                OutlinedTextField(
                    value = passphraseInput,
                    onValueChange = { passphraseInput = it },
                    label = { Text(stringResource(R.string.settings_backup_passphrase_hint)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("import_keys_passphrase_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val raw = pendingImportedKeyJson
                        val pass = passphraseInput
                        showImportKeysPassDialog = false
                        pendingImportedKeyJson = null
                        if (raw != null) onImportKeysBackup(raw, pass)
                    },
                    enabled = passphraseInput.isNotBlank(),
                    modifier = Modifier.testTag("import_keys_confirm_button"),
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showImportKeysPassDialog = false
                    pendingImportedKeyJson = null
                }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    checkoutPlan?.let { plan ->
        val descRes = if (plan == PremiumPlan.PRO) R.string.paypal_checkout_pro_desc else R.string.paypal_checkout_lifetime_desc
        val priceFormatted = currencyFormatter.format(plan.priceUsd)
        AlertDialog(
            onDismissRequest = { checkoutPlan = null },
            title = { Text(stringResource(R.string.paypal_checkout_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text("${plan.name} • $priceFormatted", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(stringResource(descRes), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(if (paymentProvider.isSimulatedMode) R.string.settings_paypal_mode_sim else R.string.settings_paypal_mode_live),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!paymentProvider.isSimulatedMode) {
                            paymentProvider.launchWebCheckout(context, plan)
                        }
                        onPurchasePlan(plan)
                        checkoutPlan = null
                    },
                    modifier = Modifier.testTag("paypal_confirm_button"),
                ) {
                    Text(
                        stringResource(
                            if (paymentProvider.isSimulatedMode) R.string.paypal_simulate_success else R.string.paypal_pay_now,
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { checkoutPlan = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Preview(showBackground = true, name = "Settings Light")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Settings Dark")
@Composable
private fun SettingsPreview() {
    ChatWaveTheme {
        SettingsScreen(
            user = UserEntity(uid = "u1", displayName = "Elena Torres", about = "Encrypted chats only"),
            preferences = AppPreferences(),
            isAdmin = false,
            entitlements = emptyList(),
            paymentProvider = PayPalPaymentProvider(),
            onUpdateProfile = { _, _ -> },
            onSelectTheme = {},
            onSelectLanguage = {},
            onNotificationsChange = {},
            onShowSenderChange = {},
            onExportMetadataJson = { "{}" },
            onImportMetadataJson = {},
            onExportKeysBackup = { Result.success("{}") },
            onImportKeysBackup = { _, _ -> },
            onPurchasePlan = {},
            onRestorePurchases = {},
            onOpenAdmin = {},
            onSignOut = {},
        )
    }
}
