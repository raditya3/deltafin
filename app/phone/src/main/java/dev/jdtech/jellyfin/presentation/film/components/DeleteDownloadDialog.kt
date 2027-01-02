package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings

@Composable
fun DeleteDownloadDialog(
    name: String,
    details: String,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    isEnabled: Boolean = true,
) {
    AlertDialog(
        title = { Text(text = stringResource(CoreR.string.delete_download)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
                Text(text = stringResource(CoreR.string.delete_download_message))
                Text(text = name, fontWeight = FontWeight.Bold)
                Text(text = details)
            }
        },
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDelete, enabled = isEnabled) {
                Text(text = stringResource(CoreR.string.delete_download))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = stringResource(CoreR.string.cancel)) }
        },
    )
}

@Composable
@Preview
private fun CancelDownloadDialogPreview() {
    FindroidTheme {
        DeleteDownloadDialog(
            name = "Test movie",
            details = "1.3 GB",
            onDelete = {},
            onDismiss = {},
        )
    }
}
