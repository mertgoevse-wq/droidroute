package com.droidroute.ui

import kotlinx.serialization.Serializable

@Serializable
data class ScreenState(
    val currentScreen: Screen,
    val navigationHistory: List<Screen> = emptyList()
)

enum class Screen {
    DASHBOARD,
    PROVIDERS,
    PROVIDER_DETAIL,
    KEYS,
    KEY_DETAIL,
    ROUTING,
    SETTINGS,
    ONBOARDING,
    LOCAL_MODELS,
    MCP_SERVERS,
    LOGS
}

@Serializable
data class UiPreferences(
    val language: Language = Language.SYSTEM,
    val theme: Theme = Theme.SYSTEM,
    val showAdvanced: Boolean = false,
    val compactMode: Boolean = false
)

enum class Language {
    SYSTEM,
    DE,
    EN
}

enum class Theme {
    SYSTEM,
    LIGHT,
    DARK
}

@Serializable
data class ToastMessage(
    val message: String,
    val type: ToastType = ToastType.INFO,
    val durationMs: Long = 3000
)

enum class ToastType {
    INFO,
    SUCCESS,
    WARNING,
    ERROR
}

@Serializable
data class ConfirmDialog(
    val title: String,
    val message: String,
    val positiveText: String,
    val negativeText: String,
    val onPositive: () -> Unit,
    val onNegative: (() -> Unit)? = null
) {
    // Note: lambdas not serializable - use for UI state only
}