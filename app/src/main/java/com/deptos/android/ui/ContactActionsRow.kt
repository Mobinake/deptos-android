package com.deptos.android.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.deptos.android.R

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContactActionsRow(
    actions: List<ContactAction>,
    value: String,
    modifier: Modifier = Modifier,
) {
    if (actions.isEmpty() || value.isBlank()) return
    val context = LocalContext.current
    val copiedMessage = stringResource(R.string.quick_action_copied)
    val unavailableMessage = stringResource(R.string.quick_action_unavailable)
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        actions.forEach { action ->
            AssistChip(
                onClick = {
                    when (action) {
                        ContactAction.CALL -> launch(
                            context = context,
                            intent = Intent(Intent.ACTION_DIAL, Uri.parse(dialUri(value))),
                            unavailableMessage = unavailableMessage,
                        )
                        ContactAction.WHATSAPP -> launch(
                            context = context,
                            intent = Intent(Intent.ACTION_VIEW, Uri.parse(whatsappUri(value))),
                            unavailableMessage = unavailableMessage,
                        )
                        ContactAction.EMAIL -> launch(
                            context = context,
                            intent = Intent(Intent.ACTION_SENDTO, Uri.parse(mailUri(value))),
                            unavailableMessage = unavailableMessage,
                        )
                        ContactAction.COPY -> {
                            context.getSystemService(ClipboardManager::class.java)
                                ?.setPrimaryClip(ClipData.newPlainText(value, value))
                            Toast.makeText(context, copiedMessage, Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                label = { Text(stringResource(action.labelRes())) },
            )
        }
    }
}

private fun ContactAction.labelRes(): Int = when (this) {
    ContactAction.CALL -> R.string.quick_action_call
    ContactAction.WHATSAPP -> R.string.quick_action_whatsapp
    ContactAction.EMAIL -> R.string.quick_action_email
    ContactAction.COPY -> R.string.quick_action_copy
}

private fun launch(context: Context, intent: Intent, unavailableMessage: String) {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, unavailableMessage, Toast.LENGTH_SHORT).show()
    }
}
