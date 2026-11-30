package com.shettydev.cardfolio.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable

@Composable
internal actual fun rememberBackupCreateDocument(onCreated: (String?) -> Unit): (String) -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.cardfolio")) { uri ->
        onCreated(uri?.toString())
    }
    return { name -> launcher.launch(name) }
}

@Composable
internal actual fun rememberBackupOpenDocument(onOpened: (String?) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        onOpened(uri?.toString())
    }
    return { launcher.launch(arrayOf("*/*")) }
}
