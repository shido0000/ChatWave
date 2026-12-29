package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Light Palette - Ocean Teal & Mint Mist (WCAG AA compliant)
val LightPrimary = Color(0xFF0B6E5C)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainer = Color(0xFFC2F0E4)
val LightOnPrimaryContainer = Color(0xFF00211A)

val LightSecondary = Color(0xFF285F55)
val LightOnSecondary = Color(0xFFFFFFFF)
val LightSecondaryContainer = Color(0xFFD5EBE5)
val LightOnSecondaryContainer = Color(0xFF07211C)

val LightTertiary = Color(0xFF1F5B78)
val LightOnTertiary = Color(0xFFFFFFFF)
val LightTertiaryContainer = Color(0xFFC7E7F8)
val LightOnTertiaryContainer = Color(0xFF001E2C)

val LightError = Color(0xFFBA1A1A)
val LightOnError = Color(0xFFFFFFFF)
val LightErrorContainer = Color(0xFFFFDAD6)
val LightOnErrorContainer = Color(0xFF410002)

val LightBackground = Color(0xFFF3F7F6)
val LightOnBackground = Color(0xFF141D1B)
val LightSurface = Color(0xFFFAFDFC)
val LightOnSurface = Color(0xFF141D1B)
val LightSurfaceVariant = Color(0xFFDCE6E3)
val LightOnSurfaceVariant = Color(0xFF3E4B48)
val LightOutline = Color(0xFF6E7B77)
val LightOutlineVariant = Color(0xFFBECAC6)

// Dark Palette - Midnight Slate & Luminous Jade (WCAG AA compliant)
val DarkPrimary = Color(0xFF56D8BC)
val DarkOnPrimary = Color(0xFF00382D)
val DarkPrimaryContainer = Color(0xFF005142)
val DarkOnPrimaryContainer = Color(0xFFA7F5E1)

val DarkSecondary = Color(0xFFA9CFC5)
val DarkOnSecondary = Color(0xFF12362F)
val DarkSecondaryContainer = Color(0xFF244B43)
val DarkOnSecondaryContainer = Color(0xFFC9EAE1)

val DarkTertiary = Color(0xFF93CCF0)
val DarkOnTertiary = Color(0xFF00344A)
val DarkTertiaryContainer = Color(0xFF074C6B)
val DarkOnTertiaryContainer = Color(0xFFCDE9FC)

val DarkError = Color(0xFFFFB4AB)
val DarkOnError = Color(0xFF690005)
val DarkErrorContainer = Color(0xFF93000A)
val DarkOnErrorContainer = Color(0xFFFFDAD6)

val DarkBackground = Color(0xFF0B1413)
val DarkOnBackground = Color(0xFFDEE6E3)
val DarkSurface = Color(0xFF101C1A)
val DarkOnSurface = Color(0xFFDEE6E3)
val DarkSurfaceVariant = Color(0xFF21312E)
val DarkOnSurfaceVariant = Color(0xFFB6C6C1)
val DarkOutline = Color(0xFF83948F)
val DarkOutlineVariant = Color(0xFF344541)

@Immutable
data class ChatWaveSemanticColors(
    val sentBubble: Color,
    val onSentBubble: Color,
    val receivedBubble: Color,
    val onReceivedBubble: Color,
    val verifiedGreen: Color,
    val onVerifiedGreen: Color,
    val warningAmber: Color,
    val onWarningAmber: Color,
    val readTickBlue: Color,
    val onlineDot: Color,
    val chatBackdropTop: Color,
    val chatBackdropBottom: Color,
    val badgePro: Color,
    val onBadgePro: Color,
)

val LightSemanticColors = ChatWaveSemanticColors(
    sentBubble = Color(0xFFD0F0E6),
    onSentBubble = Color(0xFF052921),
    receivedBubble = Color(0xFFFFFFFF),
    onReceivedBubble = Color(0xFF141D1B),
    verifiedGreen = Color(0xFF0F7B4E),
    onVerifiedGreen = Color(0xFFFFFFFF),
    warningAmber = Color(0xFF9A5B00),
    onWarningAmber = Color(0xFFFFFFFF),
    readTickBlue = Color(0xFF0077C2),
    onlineDot = Color(0xFF15A863),
    chatBackdropTop = Color(0xFFECF4F2),
    chatBackdropBottom = Color(0xFFE3EEEB),
    badgePro = Color(0xFF6B3FA0),
    onBadgePro = Color(0xFFFFFFFF),
)

val DarkSemanticColors = ChatWaveSemanticColors(
    sentBubble = Color(0xFF0E473D),
    onSentBubble = Color(0xFFE1F7F1),
    receivedBubble = Color(0xFF1A2926),
    onReceivedBubble = Color(0xFFE4ECE9),
    verifiedGreen = Color(0xFF5AE09B),
    onVerifiedGreen = Color(0xFF00391D),
    warningAmber = Color(0xFFFFB951),
    onWarningAmber = Color(0xFF452800),
    readTickBlue = Color(0xFF5EC2FF),
    onlineDot = Color(0xFF4ADE80),
    chatBackdropTop = Color(0xFF0C1715),
    chatBackdropBottom = Color(0xFF08100F),
    badgePro = Color(0xFFD0B3FF),
    onBadgePro = Color(0xFF320F5E),
)
