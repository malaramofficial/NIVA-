package com.example.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

/** Authentication is intentionally disabled. NIVA opens without Google/Firebase sign-in. */
@Composable
fun AuthScreen(onAuthSuccess: () -> Unit) {
    LaunchedEffect(Unit) { onAuthSuccess() }
}
