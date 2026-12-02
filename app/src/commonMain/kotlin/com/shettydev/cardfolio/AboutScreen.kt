package com.shettydev.cardfolio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val AUTHOR_NAME = "Shetty Yttehs"
private const val AUTHOR_HANDLE = "@Yttehs-HDX"
private const val AUTHOR_URL = "https://github.com/Yttehs-HDX"
private const val REPO_LABEL = "Yttehs-HDX/Cardfolio"
private const val REPO_URL = "$AUTHOR_URL/Cardfolio"

/**
 * About page reached from Settings. The stacked-card mark is the single ornamental element;
 * the rest is quiet, readable prose and build facts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AboutScreen(onBack: () -> Unit) {
    val info = LocalAppScope.current.platform.version
    val versionLine = appVersionLabel(info)
    val buildType = stringResource(if (info.debug) CardfolioResources.string.settings_build_debug else CardfolioResources.string.settings_build_release)
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(CardfolioResources.string.about_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(CardfolioResources.string.action_back))
                }
            },
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(20.dp))
            AppMark()
            Spacer(Modifier.height(24.dp))
            Text(
                stringResource(CardfolioResources.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.5).sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(CardfolioResources.string.about_tagline),
                modifier = Modifier.widthIn(max = 320.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                lineHeight = 22.sp,
            )
            Spacer(Modifier.height(16.dp))
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                    versionLine,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            AboutSection(stringResource(CardfolioResources.string.about_section_privacy)) {
                AboutParagraph(stringResource(CardfolioResources.string.about_body_offline))
                AboutParagraph(stringResource(CardfolioResources.string.about_body_no_payment))
            }
            AboutSection(stringResource(CardfolioResources.string.about_section_data)) {
                AboutParagraph(stringResource(CardfolioResources.string.about_body_backup))
            }
            AboutSection(stringResource(CardfolioResources.string.about_section_build)) {
                AboutFact(stringResource(CardfolioResources.string.about_version_label), info.versionName)
                AboutFact(stringResource(CardfolioResources.string.about_build_label), buildType)
                AboutFact(stringResource(CardfolioResources.string.about_package_label), info.packageName, monospace = true)
            }
            AboutSection(stringResource(CardfolioResources.string.about_section_project)) {
                AboutFact(stringResource(CardfolioResources.string.about_author_label), AUTHOR_NAME)
                AboutLink(stringResource(CardfolioResources.string.about_github_label), AUTHOR_HANDLE, AUTHOR_URL)
                AboutLink(stringResource(CardfolioResources.string.about_repo_label), REPO_LABEL, REPO_URL)
            }
            Spacer(Modifier.height(32.dp))
            Text(
                stringResource(CardfolioResources.string.about_footer),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun AppMark() {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(width = 188.dp, height = 136.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(190.dp).background(
                Brush.radialGradient(
                    listOf(scheme.primaryContainer.copy(alpha = 0.65f), Color.Transparent),
                ),
                CircleShape,
            )
        )
        StackedCard(
            color = scheme.secondaryContainer,
            modifier = Modifier.offset(x = (-34).dp, y = 6.dp).graphicsLayer { rotationZ = -12f },
        )
        StackedCard(
            color = scheme.tertiaryContainer,
            modifier = Modifier.offset(x = 34.dp, y = 6.dp).graphicsLayer { rotationZ = 11f },
        )
        Surface(
            modifier = Modifier.size(width = 128.dp, height = 82.dp).graphicsLayer { rotationZ = -2f },
            shape = RoundedCornerShape(14.dp),
            color = scheme.primaryContainer,
            shadowElevation = 10.dp,
        ) {
            Box(Modifier.fillMaxSize().padding(12.dp)) {
                Box(
                    Modifier.size(width = 26.dp, height = 19.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(scheme.onPrimaryContainer.copy(alpha = 0.18f))
                )
                Text(
                    "C",
                    modifier = Modifier.align(Alignment.BottomEnd),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
private fun StackedCard(color: Color, modifier: Modifier) {
    Surface(
        modifier = modifier.size(width = 120.dp, height = 76.dp),
        shape = RoundedCornerShape(14.dp),
        color = color,
        shadowElevation = 3.dp,
    ) {}
}

@Composable
private fun AboutSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 30.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.width(3.dp).height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
            Spacer(Modifier.width(10.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        content()
    }
}

@Composable
private fun AboutParagraph(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        lineHeight = 22.sp,
    )
}

@Composable
private fun AboutLink(label: String, value: String, url: String) {
    val uriHandler = LocalUriHandler.current
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { runCatching { uriHandler.openUri(url) } }
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.End,
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.AutoMirrored.Filled.OpenInNew,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun AboutFact(label: String, value: String, monospace: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = if (monospace) MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
        )
    }
}
