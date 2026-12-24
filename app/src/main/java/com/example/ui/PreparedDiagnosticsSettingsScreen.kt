package com.example.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.ui.theme.AbredSpacing

/** Host for the standalone diagnostics sub-screen opened from settings. */
@Composable
internal fun PreparedDiagnosticsSettingsScreen(
    onBack: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = AbredSpacing.ScreenHorizontal,
            vertical = AbredSpacing.ScreenVertical,
        ),
    ) {
        item {
            AbredSubpageHeader(
                title = "Диагностика",
                onBack = onBack,
            )
        }
        item { DiagnosticsSettingsSection() }
        item { Spacer(Modifier.height(AbredSpacing.Md)) }
    }
}