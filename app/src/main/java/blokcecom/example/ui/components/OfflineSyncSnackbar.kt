package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.Gold400
import com.example.ui.theme.Navy900
import com.example.ui.theme.Slate50
import com.example.ui.theme.adaptiveColors

@Composable
fun OfflineSyncSnackbar(
    visible: Boolean,
    pendingOfflineCount: Int,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ac = adaptiveColors
    val message = if (pendingOfflineCount > 0) {
        stringResource(R.string.offline_snackbar_title_pending, pendingOfflineCount)
    } else {
        stringResource(R.string.offline_snackbar_title_idle)
    }
    val containerBg = MaterialTheme.colorScheme.inverseSurface
    val contentFg = MaterialTheme.colorScheme.inverseOnSurface
    val accentFg = if (ac.isDark) ac.amberText else MaterialTheme.colorScheme.inversePrimary
    val subtleBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val dismissLabel = stringResource(R.string.offline_snackbar_action_dismiss)
    val dismissCd = stringResource(R.string.offline_snackbar_dismiss_cd)
    val iconCd = stringResource(R.string.offline_snackbar_icon_cd)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(durationMillis = 220, easing = EmphasizedDecelerate)) +
            slideInVertically(
                animationSpec = tween(durationMillis = 240, easing = EmphasizedDecelerate),
                initialOffsetY = { it / 2 }
            ),
        exit = fadeOut(animationSpec = tween(durationMillis = 160)) +
            slideOutVertically(
                animationSpec = tween(durationMillis = 180),
                targetOffsetY = { it / 2 }
            ),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Surface(
            color = containerBg,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, subtleBorderColor),
            shadowElevation = if (ac.isDark) 0.dp else 4.dp,
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .testTag("offline_mode_snackbar")
        ) {
            Snackbar(
                containerColor = containerBg,
                contentColor = contentFg,
                actionContentColor = accentFg,
                shape = RoundedCornerShape(16.dp),
                action = {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = dismissCd }
                            .testTag("offline_snackbar_dismiss_button")
                    ) {
                        Text(
                            text = dismissLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = accentFg
                        )
                    }
                }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CloudOff,
                        contentDescription = iconCd,
                        tint = accentFg,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentFg,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("offline_mode_snackbar_message")
                    )
                }
            }
        }
    }
}
