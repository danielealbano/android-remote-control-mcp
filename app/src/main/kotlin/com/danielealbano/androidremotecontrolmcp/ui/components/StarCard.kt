@file:Suppress("FunctionNaming")

package com.danielealbano.androidremotecontrolmcp.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.danielealbano.androidremotecontrolmcp.R

/**
 * The home-screen GitHub star card followed by its spacing, or nothing unless [due]. Sure opens [repositoryUrl]
 * ([openAndAnswer]); either button calls [onAnswer], which hides the card for good.
 */
@Composable
fun StarCardSection(
    due: Boolean,
    repositoryUrl: String,
    onAnswer: () -> Unit,
) {
    if (!due) return
    val context = LocalContext.current
    StarCard(onSure = { openAndAnswer(context, repositoryUrl, onAnswer) }, onDecline = onAnswer)
    Spacer(Modifier.height(16.dp))
}

/**
 * Opens [url] in the browser, then calls [onAnswer]: the card is answered even when no app opens the link, as Sure
 * was tapped.
 */
internal fun openAndAnswer(
    context: Context,
    url: String,
    onAnswer: () -> Unit,
) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "No app opens the repository link: ${e.javaClass.simpleName}")
    }
    onAnswer()
}

/** The home-screen GitHub star card: [onSure] and [onDecline] each answer it for good. */
@Composable
fun StarCard(
    onSure: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Spoken with their meaning, as "Sure" alone says nothing out of context
    val sureDescription = stringResource(R.string.star_card_sure_description)
    val declineDescription = stringResource(R.string.star_card_decline_description)
    CalloutCard(
        icon = Icons.Default.Star,
        title = stringResource(R.string.star_card_title),
        body = stringResource(R.string.star_card_body),
        modifier = modifier,
    ) {
        TextButton(onClick = onSure, modifier = Modifier.semantics { contentDescription = sureDescription }) {
            Text(text = stringResource(R.string.star_card_sure))
        }
        TextButton(onClick = onDecline, modifier = Modifier.semantics { contentDescription = declineDescription }) {
            Text(text = stringResource(R.string.star_card_decline))
        }
    }
}

private const val TAG = "MCP:StarCard"
