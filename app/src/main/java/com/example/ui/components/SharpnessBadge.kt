package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.layout.SharpnessAssessment
import com.example.domain.layout.SharpnessRating
import com.example.domain.layout.SharpnessTipAction
import com.example.ui.theme.Accent
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.Raised
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Compact badge displaying "Sharpness: Sharp/Good/Soft/Very soft (1.8x)"
 * with an optional one-line actionable tip banner when Soft or Very soft.
 */
@Composable
fun SharpnessBadge(
    assessment: SharpnessAssessment,
    onAction: ((SharpnessTipAction) -> Unit)? = null,
    showTipIfSoft: Boolean = true,
    modifier: Modifier = Modifier
) {
    val badgeColor = when (assessment.rating) {
        SharpnessRating.SHARP -> Accent
        SharpnessRating.GOOD -> Color(0xFF84CC16)
        SharpnessRating.SOFT -> AccentYellow
        SharpnessRating.VERY_SOFT -> ErrorRed
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Raised)
                .border(1.dp, badgeColor.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .testTag("sharpness_badge"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = if (assessment.rating == SharpnessRating.SOFT || assessment.rating == SharpnessRating.VERY_SOFT) {
                    Icons.Default.WarningAmber
                } else {
                    Icons.Default.HighQuality
                },
                contentDescription = assessment.badgeText,
                tint = badgeColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = assessment.badgeText,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = badgeColor
            )
        }

        if (assessment.explanationText.isNotBlank()) {
            Text(
                text = assessment.explanationText,
                fontSize = 11.sp,
                color = TextSecondary,
                modifier = Modifier.testTag("sharpness_explanation")
            )
        }

        if (showTipIfSoft && assessment.tipMessage != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Raised)
                    .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("sharpness_tip_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = assessment.tipMessage,
                    fontSize = 12.sp,
                    color = TextSecondary,
                    modifier = Modifier.weight(1f)
                )

                if (onAction != null && assessment.primaryAction != null && assessment.primaryActionLabel != null) {
                    Spacer(Modifier.width(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Accent)
                                .clickable { onAction(assessment.primaryAction) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("sharpness_tip_primary_button")
                        ) {
                            Text(
                                text = assessment.primaryActionLabel,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Ground
                            )
                        }

                        if (assessment.secondaryAction != null && assessment.secondaryActionLabel != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Ground)
                                    .border(1.dp, DividerColor, RoundedCornerShape(6.dp))
                                    .clickable { onAction(assessment.secondaryAction) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .testTag("sharpness_tip_secondary_button")
                            ) {
                                Text(
                                    text = assessment.secondaryActionLabel,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
