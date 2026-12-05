package dev.yorozuya.app.core.theme

import androidx.compose.ui.graphics.Color

// Dark theme (Default): Yoru-Kissa (Midnight Coffee) — High-contrast ivory primary key, non-colliding semantics
val YoruCanvas = Color(0xFF141210)
val YoruSurface = Color(0xFF1F1C18)
val YoruSurfaceElevated = Color(0xFF28241F)
val YoruHighlight = Color(0xFF27211B)
val YoruPrimaryKey = Color(0xFFEFE9DE)      // Tactile warm ivory primary button (zero warning collision)
val YoruOnPrimaryKey = Color(0xFF161412)
val YoruBrandWarm = Color(0xFFD9A773)       // Muted roasted-almond brand accent
val YoruTextPrimary = Color(0xFFF4EFE6)
val YoruTextSecondary = Color(0xFF9C9387)
val YoruHairline = Color(0x14F4EFE6)

// Light theme: Kinari-Washi (Natural Cream Paper)
val WashiCanvas = Color(0xFFF6F2EA)
val WashiSurface = Color(0xFFFFFFFF)
val WashiSurfaceElevated = Color(0xFFFAF7F2)
val WashiHighlight = Color(0xFFFFF6EB)
val WashiPrimaryKey = Color(0xFF1F1C19)     // Tactile ink-black primary button
val WashiOnPrimaryKey = Color(0xFFFAF7F2)
val WashiBrandWarm = Color(0xFFB87A4B)
val WashiTextPrimary = Color(0xFF1F1C19)
val WashiTextSecondary = Color(0xFF6B6257)
val WashiHairline = Color(0xFFEAE2D5)

// Dedicated Semantic Tokens (hue-separated from brand & primary)
val SemanticRecordDark = Color(0xFFE25B40)  // Vermilion — exclusively for active recording
val SemanticRecordLight = Color(0xFFD95338)
val SemanticWarningDark = Color(0xFFE6C25A) // Clear mustard yellow — deadlines & offline notices
val SemanticWarningLight = Color(0xFFB88A1E)
val SemanticErrorDark = Color(0xFFE05263)   // Cool crimson — network/API errors & destructive actions
val SemanticErrorLight = Color(0xFFC93B4E)
val SemanticSuccessDark = Color(0xFF88B397) // Matcha sage — saved chunks & connected status
val SemanticSuccessLight = Color(0xFF4A7D5E)
