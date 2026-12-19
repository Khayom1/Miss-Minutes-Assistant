package com.khayom1.missminutes.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink

@Composable
internal fun VeyrostAttribution(
    developerLabel: String,
    companyUrl: String,
    fallbackMessage: String,
    onOpenWebsite: () -> Unit
) {
    var openFailed by remember(companyUrl) { mutableStateOf(false) }
    val linkColor = MaterialTheme.colorScheme.primary
    val linkText = buildAnnotatedString {
        withLink(
            LinkAnnotation.Url(
                url = companyUrl,
                styles = TextLinkStyles(style = SpanStyle(color = linkColor)),
                linkInteractionListener = {
                    openFailed = try {
                        onOpenWebsite()
                        false
                    } catch (_: Exception) {
                        true
                    }
                }
            )
        ) {
            append(companyUrl)
        }
    }

    Column {
        Text(
            developerLabel,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            text = linkText,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("veyrost_company_link")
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
