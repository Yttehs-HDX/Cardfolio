package com.shettydev.cardfolio

import androidx.compose.runtime.staticCompositionLocalOf

// The floating drag preview duplicates a list item and must not register the same shared key.
internal val LocalCardCanShare = staticCompositionLocalOf { true }
