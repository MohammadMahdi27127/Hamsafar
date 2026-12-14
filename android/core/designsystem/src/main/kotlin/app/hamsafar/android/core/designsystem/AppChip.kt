package app.hamsafar.android.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * AppChip (Section 2.2).
 * Variants:
 *  - default: transparent bg, light border
 *  - gold: golden border/text for relative timestamps
 *  - colored: a specific accent colour for message types
 *  - selected: filled with accent gradient
 */
@Composable
fun AppChip(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,       // accent colour; Unspecified = default
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors   = LocalAppColors.current
    val chipColor = if (color == Color.Unspecified) colors.accent1 else color

    val bgColor = when {
        selected -> chipColor.copy(alpha = 0.18f)
        else     -> colors.chip
    }
    val borderColor = when {
        selected -> chipColor.copy(alpha = 0.5f)
        else     -> colors.line
    }
    val textColor = if (selected) chipColor else colors.chipText

    Surface(
        modifier = modifier.then(
            if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
        ),
        shape  = RoundedCornerShape(50),
        color  = bgColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text      = text,
                color     = textColor,
                fontSize  = 13.sp,
                fontWeight= FontWeight.Medium,
                modifier  = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

/** Gold chip for relative timestamps (e.g. «فردا», «۲۶ روز دیگر»). */
@Composable
fun GoldChip(text: String, modifier: Modifier = Modifier) {
    val gold = LocalAppColors.current.gold
    AppChip(text = text, modifier = modifier, color = gold, selected = true)
}

/** Message-type chip with preset colour. */
@Composable
fun MessageTypeChip(type: String, modifier: Modifier = Modifier) {
    val chipColor = when (type) {
        "URGENT"     -> MessageAccentColors.urgent
        "COMMITMENT" -> MessageAccentColors.commitment
        "REQUEST"    -> MessageAccentColors.request
        "DECISION"   -> MessageAccentColors.decision
        else         -> LocalAppColors.current.accent1
    }
    val label = when (type) {
        "URGENT"     -> "فوری"
        "COMMITMENT" -> "تعهد"
        "REQUEST"    -> "درخواست"
        "DECISION"   -> "تصمیم"
        else         -> type
    }
    AppChip(text = label, modifier = modifier, color = chipColor, selected = true)
}
