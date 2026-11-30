package com.shettydev.cardfolio.backup

import androidx.compose.runtime.Composable

@Composable
internal expect fun rememberBackupCreateDocument(onCreated: (String?) -> Unit): (String) -> Unit

@Composable
internal expect fun rememberBackupOpenDocument(onOpened: (String?) -> Unit): () -> Unit
