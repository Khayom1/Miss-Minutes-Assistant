package com.khayom1.missminutes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag

@Composable
internal fun VeyrostAttribution(
    developerLabel: String,
    companyUrl: String,
    fallbackMessage: String,
    onOpenWebsite: () -> Unit
) {
    var openFailed by remember(companyUrl) { mutableStateOf(false) }

    Column {
        Text(
            developerLabel,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            text = companyUrl,
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .testTag("veyrost_company_link")
                .clickable(role = Role.Link) {
                    openFailed = try {
                        onOpenWebsite()
                        false
                    } catch (_: Exception) {
                        true
                    }
                }
        )
        if (openFailed) {
            Text(
                text = fallbackMessage,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("veyrost_link_error")
            )
        }
    }
}
