@file:Suppress("FunctionNaming", "LongMethod")

package com.danielealbano.androidremotecontrolmcp.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.danielealbano.androidremotecontrolmcp.BuildConfig
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarTitle
import com.danielealbano.androidremotecontrolmcp.ui.components.rememberChangedSinceShown
import com.danielealbano.androidremotecontrolmcp.ui.viewmodels.UpdateCheckUiState
import com.danielealbano.androidremotecontrolmcp.ui.viewmodels.UpdateViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    modifier: Modifier = Modifier,
    updateViewModel: UpdateViewModel = hiltViewModel(),
) {
    val context = LocalContext.current

    val openLink = stringResource(R.string.a11y_action_open_link)
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { TopBarTitle(stringResource(R.string.tab_about)) },
            windowInsets = WindowInsets(0),
        )
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
        ) {
            // App icon + name + version
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(colorResource(R.color.ic_launcher_background)),
                    contentAlignment = Alignment.Center,
                ) {
                    // Decorative: the app's name is the text below
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier.size(72.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(16.dp))
            SupportProjectCard()

            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(Modifier.height(16.dp))

            // Updates section
            UpdateSettingsSection(
                viewModel = updateViewModel,
                onOpenUrl = { url ->
                    // No-op if the device has no browser to handle ACTION_VIEW (never crash).
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                },
            )

            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(Modifier.height(16.dp))

            // Author section
            Text(
                text = stringResource(R.string.about_author_section),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(8.dp))

            AuthorWebsiteItem()
            AuthorProfiles()

            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(Modifier.height(16.dp))

            // Links section
            Text(
                text = stringResource(R.string.about_links_section),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(8.dp))

            AboutLinkItem(R.string.about_link_github, Icons.Default.Code, AboutLinks.GITHUB_URL)
            AboutLinkItem(R.string.about_link_license, Icons.Default.Description, AboutLinks.LICENSE_URL)
            AboutLinkItem(
                R.string.about_link_third_party_licenses,
                Icons.AutoMirrored.Filled.LibraryBooks,
                AboutLinks.THIRD_PARTY_LICENSES_URL,
            )
            AboutLinkItem(R.string.about_link_issues, Icons.Default.ReportProblem, AboutLinks.ISSUES_URL)
            AboutLinkItem(R.string.about_link_tunnel_status, Icons.Default.MonitorHeart, AboutLinks.TUNNEL_STATUS_URL)
            AboutLinkItem(
                R.string.about_link_tunnel_server_repository,
                Icons.Default.Dns,
                AboutLinks.TUNNEL_SERVER_REPOSITORY_URL,
            )

            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(Modifier.height(16.dp))

            // Attributions section
            Text(
                text = stringResource(R.string.about_attributions_section),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.about_attribution_dbip),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier =
                    Modifier.clickable(onClickLabel = openLink) {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AboutLinks.DBIP_URL)))
                        }
                    },
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.about_attribution_privacy_model),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier =
                    Modifier.clickable(onClickLabel = openLink) {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AboutLinks.PRIVACY_MODEL_URL)))
                        }
                    },
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.about_attribution_android_robot),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(24.dp))

            // Footer
            Text(
                text = stringResource(R.string.about_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * The highlighted card under the version asking to star and to sponsor the project, each button opening its GitHub
 * page in the browser; a no-op when no app handles ACTION_VIEW (never crash).
 */
@Composable
private fun SupportProjectCard() {
    val colors = MaterialTheme.colorScheme
    Card(
        colors = CardDefaults.cardColors(containerColor = colors.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.about_support_body),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onPrimaryContainer,
            )
            Spacer(Modifier.height(12.dp))
            SupportProjectButton(
                labelRes = R.string.about_support_star,
                descriptionRes = R.string.about_support_star_description,
                icon = Icons.Default.Star,
                url = AboutLinks.GITHUB_URL,
                prominent = false,
            )
            Spacer(Modifier.height(8.dp))
            SupportProjectButton(
                labelRes = R.string.about_support_sponsor,
                descriptionRes = R.string.about_support_sponsor_description,
                icon = Icons.Default.Favorite,
                url = AboutLinks.SPONSORS_URL,
                prominent = true,
            )
        }
    }
}

/**
 * A full-width button of [SupportProjectCard] that opens [url], spoken as [descriptionRes]: filled when [prominent],
 * tonal otherwise.
 */
@Composable
private fun SupportProjectButton(
    @StringRes labelRes: Int,
    @StringRes descriptionRes: Int,
    icon: ImageVector,
    url: String,
    prominent: Boolean,
) {
    val context = LocalContext.current
    val description = stringResource(descriptionRes)
    val onClick: () -> Unit = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
    val modifier = Modifier.fillMaxWidth().semantics { contentDescription = description }
    val content: @Composable RowScope.() -> Unit = {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(labelRes))
    }
    if (prominent) {
        Button(onClick = onClick, modifier = modifier, content = content)
    } else {
        FilledTonalButton(onClick = onClick, modifier = modifier, content = content)
    }
}

/**
 * The author's website, first in the Author section, with its logo and the author's name; opens it in the browser,
 * a no-op when no app handles ACTION_VIEW (never crash).
 */
@Composable
private fun AuthorWebsiteItem() {
    val context = LocalContext.current
    ListItem(
        headlineContent = { Text(stringResource(R.string.about_author_website)) },
        supportingContent = { Text(stringResource(R.string.about_author_name)) },
        leadingContent = {
            // Decorative: the website's name is the headline
            Image(
                painter = painterResource(R.drawable.ic_author_website),
                contentDescription = null,
                modifier = Modifier.size(40.dp),
            )
        },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier =
            Modifier.clickable(onClickLabel = stringResource(R.string.a11y_action_open_link)) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AboutLinks.WEBSITE_URL))) }
            },
    )
}

/** The author's profiles as pills below the website, lined up with the text of the list items. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuthorProfiles() {
    FlowRow(
        modifier = Modifier.padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AuthorProfileChip(R.string.about_author_x, R.string.about_author_x_description, AboutLinks.X_URL)
        AuthorProfileChip(
            R.string.about_author_linkedin,
            R.string.about_author_linkedin_description,
            AboutLinks.LINKEDIN_URL,
        )
    }
}

/**
 * A profile pill that opens [url] in the browser, spoken as [descriptionRes]; a no-op when no app handles
 * ACTION_VIEW (never crash). The chip keeps the 48dp touch target.
 */
@Composable
private fun AuthorProfileChip(
    @StringRes labelRes: Int,
    @StringRes descriptionRes: Int,
    url: String,
) {
    val context = LocalContext.current
    val description = stringResource(descriptionRes)
    AssistChip(
        onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
        label = { Text(stringResource(labelRes)) },
        trailingIcon = {
            Icon(
                Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(AssistChipDefaults.IconSize),
            )
        },
        modifier = Modifier.semantics { contentDescription = description },
    )
}

/** A "Links" row that opens [url] in the browser; a no-op when no app handles ACTION_VIEW (never crash). */
@Composable
private fun AboutLinkItem(
    @StringRes labelRes: Int,
    icon: ImageVector,
    url: String,
) {
    val context = LocalContext.current
    ListItem(
        headlineContent = { Text(stringResource(labelRes)) },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier =
            Modifier.clickable(onClickLabel = stringResource(R.string.a11y_action_open_link)) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            },
    )
}

@Composable
private fun UpdateSettingsSection(
    viewModel: UpdateViewModel,
    onOpenUrl: (String) -> Unit,
) {
    val autoCheckEnabled by viewModel.autoCheckEnabled.collectAsStateWithLifecycle()
    val checkState by viewModel.checkState.collectAsStateWithLifecycle()

    Text(
        text = stringResource(R.string.about_updates_section),
        style = MaterialTheme.typography.titleMedium,
    )
    Spacer(Modifier.height(8.dp))

    Row(
        modifier =
            Modifier.toggleable(
                value = autoCheckEnabled,
                role = Role.Switch,
                onValueChange = viewModel::setAutoCheckEnabled,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.about_auto_update_label),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = autoCheckEnabled,
            onCheckedChange = null,
            modifier = Modifier.minimumInteractiveComponentSize(),
        )
    }

    Spacer(Modifier.height(8.dp))
    OutlinedButton(
        onClick = viewModel::checkNow,
        enabled = checkState !is UpdateCheckUiState.Checking,
    ) {
        if (checkState is UpdateCheckUiState.Checking) {
            val checking = stringResource(R.string.about_update_checking)
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp).semantics { contentDescription = checking },
                strokeWidth = 2.dp,
            )
        } else {
            Text(stringResource(R.string.about_check_updates_button))
        }
    }

    UpdateCheckStatusText(state = checkState, onOpenUrl = onOpenUrl)
}

@Composable
private fun UpdateCheckStatusText(
    state: UpdateCheckUiState,
    onOpenUrl: (String) -> Unit,
) {
    val found = state as? UpdateCheckUiState.UpdateFound
    val message =
        when (state) {
            is UpdateCheckUiState.UpdateFound -> stringResource(R.string.about_update_found, state.update.versionName)
            UpdateCheckUiState.UpToDate -> stringResource(R.string.about_update_up_to_date)
            UpdateCheckUiState.Failed -> stringResource(R.string.about_update_check_failed)
            UpdateCheckUiState.DevBuild -> stringResource(R.string.about_update_dev_build)
            else -> null
        }
    if (message != null) {
        Spacer(Modifier.height(8.dp))
    }
    // Read as one node carrying the result itself, spoken without the sighted "tap" hint. A polite live region from
    // the first change on (rememberChangedSinceShown), so a new result is announced and coming back to About reads
    // nothing extra. While there is no result (every check goes through Checking) the node is empty and not exposed;
    // when the result appears, Compose reports a subtree change from this node, and TalkBack announces a live-region
    // node's content on any content change from it. The click goes before the clearing modifier: semantics are
    // collected from the end of the chain back, and clearAndSetSemantics drops what comes after it.
    val spoken =
        if (found != null) stringResource(R.string.about_update_found_spoken, found.update.versionName) else message
    val announceChanges = rememberChangedSinceShown(spoken)
    val openLink = stringResource(R.string.a11y_action_open_link)
    Box(
        modifier =
            Modifier
                .then(
                    if (found != null) {
                        Modifier.clickable(onClickLabel = openLink) { onOpenUrl(found.update.releaseUrl) }
                    } else {
                        Modifier
                    },
                ).clearAndSetSemantics {
                    spoken?.let { contentDescription = it }
                    if (announceChanges) {
                        liveRegion = LiveRegionMode.Polite
                    }
                },
    ) {
        if (message != null) {
            val colors = MaterialTheme.colorScheme
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = if (found != null) colors.primary else colors.onSurfaceVariant,
            )
        }
    }
}
