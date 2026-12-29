package com.example.ui.screens

import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.credentials.CredentialManager
import coil.compose.AsyncImage
import com.example.R
import com.example.data.remote.GoogleAuthHelper
import com.example.ui.theme.ChatWaveTheme
import com.example.ui.theme.Spacing
import com.example.ui.theme.ThemeMode

@Composable
fun AuthSignInScreen(
    selectedTheme: ThemeMode,
    selectedLang: String,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onAuthSuccess: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        GoogleAuthHelper.attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            scope = scope,
            onAuthSuccess = onAuthSuccess,
            onUnauthenticated = {},
        )
    }

    AuthSignInContent(
        isLoading = isLoading,
        errorMessage = errorMessage,
        selectedTheme = selectedTheme,
        selectedLang = selectedLang,
        onSelectTheme = onSelectTheme,
        onSelectLanguage = { tag ->
            onSelectLanguage(tag)
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
        },
        onSignInClick = {
            isLoading = true
            errorMessage = null
            GoogleAuthHelper.onGoogleSignInClicked(
                context = context,
                credentialManager = credentialManager,
                scope = scope,
                onAuthSuccess = {
                    isLoading = false
                    onAuthSuccess()
                },
                onAuthError = { msg ->
                    isLoading = false
                    errorMessage = msg
                },
                onAuthCancelled = {
                    isLoading = false
                },
            )
        },
    )
}

@Composable
fun AuthSignInContent(
    isLoading: Boolean,
    errorMessage: String?,
    selectedTheme: ThemeMode,
    selectedLang: String,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onSignInClick: () -> Unit,
) {
    val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_onboarding_hero) else null
    Scaffold { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(Spacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                AsyncImage(
                    model = R.drawable.img_onboarding_hero,
                    contentDescription = stringResource(R.string.auth_title),
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(MaterialTheme.shapes.extraLarge),
                )
                Spacer(Modifier.height(Spacing.lg))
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
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(15.dp))
                        Text(stringResource(R.string.auth_e2ee_badge), style = MaterialTheme.typography.labelMedium)
                    }
                }
                Spacer(Modifier.height(Spacing.sm))
                Text(
                    text = stringResource(R.string.auth_title),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = stringResource(R.string.auth_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(Spacing.lg))

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(Spacing.md)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.auth_language_label), style = MaterialTheme.typography.labelLarge)
                        }
                        Spacer(Modifier.height(Spacing.xs))
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            FilterChip(
                                selected = selectedLang == "en",
                                onClick = { onSelectLanguage("en") },
                                label = { Text(stringResource(R.string.lang_english)) },
                                modifier = Modifier.testTag("auth_lang_en"),
                            )
                            FilterChip(
                                selected = selectedLang == "es",
                                onClick = { onSelectLanguage("es") },
                                label = { Text(stringResource(R.string.lang_spanish)) },
                                modifier = Modifier.testTag("auth_lang_es"),
                            )
                        }
                        Spacer(Modifier.height(Spacing.sm))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.auth_theme_label), style = MaterialTheme.typography.labelLarge)
                        }
                        Spacer(Modifier.height(Spacing.xs))
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            ThemeMode.entries.forEach { mode ->
                                val label = when (mode) {
                                    ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
                                    ThemeMode.LIGHT -> stringResource(R.string.theme_light)
                                    ThemeMode.DARK -> stringResource(R.string.theme_dark)
                                }
                                FilterChip(
                                    selected = selectedTheme == mode,
                                    onClick = { onSelectTheme(mode) },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("auth_theme_${mode.storageValue}"),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(Spacing.lg))
                if (errorMessage != null) {
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(bottom = Spacing.sm),
                    )
                }

                Button(
                    onClick = onSignInClick,
                    enabled = !isLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("google_sign_in_button"),
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(Spacing.sm))
                        Text(stringResource(R.string.auth_signing_in))
                    } else {
                        Icon(Icons.Default.Login, contentDescription = null)
                        Spacer(Modifier.width(Spacing.xs))
                        Text(stringResource(R.string.auth_sign_in_google))
                    }
                }
            }
        }
    }
}

@Composable
fun ProfileSetupScreen(
    initialName: String,
    initialAbout: String,
    selectedLanguage: String,
    selectedTheme: ThemeMode,
    onSelectLanguage: (String) -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onComplete: (displayName: String, about: String) -> Unit,
) {
    var displayName by remember(initialName) { mutableStateOf(initialName) }
    var about by remember(initialAbout) { mutableStateOf(initialAbout) }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(Spacing.lg)
                .widthIn(max = 520.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(R.string.auth_profile_setup_title),
                style = MaterialTheme.typography.headlineMedium,
            )
            Spacer(Modifier.height(Spacing.md))
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text(stringResource(R.string.auth_display_name_label)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("setup_display_name_input"),
            )
            Spacer(Modifier.height(Spacing.sm))
            OutlinedTextField(
                value = about,
                onValueChange = { about = it },
                label = { Text(stringResource(R.string.auth_about_label)) },
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("setup_about_input"),
            )
            Spacer(Modifier.height(Spacing.md))
            Text(stringResource(R.string.auth_language_label), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                FilterChip(selected = selectedLanguage == "en", onClick = { onSelectLanguage("en") }, label = { Text(stringResource(R.string.lang_english)) })
                FilterChip(selected = selectedLanguage == "es", onClick = { onSelectLanguage("es") }, label = { Text(stringResource(R.string.lang_spanish)) })
            }
            Spacer(Modifier.height(Spacing.sm))
            Text(stringResource(R.string.auth_theme_label), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                ThemeMode.entries.forEach { mode ->
                    val label = when (mode) {
                        ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
                        ThemeMode.LIGHT -> stringResource(R.string.theme_light)
                        ThemeMode.DARK -> stringResource(R.string.theme_dark)
                    }
                    FilterChip(selected = selectedTheme == mode, onClick = { onSelectTheme(mode) }, label = { Text(label) })
                }
            }
            Spacer(Modifier.height(Spacing.lg))
            Button(
                onClick = { onComplete(displayName.trim(), about.trim()) },
                enabled = displayName.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("setup_continue_button"),
            ) {
                Text(stringResource(R.string.auth_continue))
            }
        }
    }
}

@Preview(showBackground = true, name = "Auth Light")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Auth Dark")
@Composable
private fun AuthPreview() {
    ChatWaveTheme {
        AuthSignInContent(
            isLoading = false,
            errorMessage = null,
            selectedTheme = ThemeMode.SYSTEM,
            selectedLang = "en",
            onSelectTheme = {},
            onSelectLanguage = {},
            onSignInClick = {},
        )
    }
}
