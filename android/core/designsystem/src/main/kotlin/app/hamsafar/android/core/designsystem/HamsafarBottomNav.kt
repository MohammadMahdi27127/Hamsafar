package app.hamsafar.android.core.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * One entry in [HamsafarBottomNav]. The nav is a pure presentation
 * control: it owns no routing. Callers pass their own selection and
 * navigate through the app's existing navigator.
 */
data class HamsafarBottomNavItem(
    val icon: ImageVector,
    val label: String,
)

/**
 * Fixed bottom navigation bar (Section 6 of the home design): a thin
 * divider above, then evenly spaced items whose active entry sits
 * inside a soft coloured capsule. Labels are always visible.
 *
 * The capsule tint and the selection "pop" are the only motion; when
 * [reduceMotion] is true (system animator scale 0) the pop is skipped
 * and the capsule simply appears.
 */
@Composable
fun HamsafarBottomNav(
    items: List<HamsafarBottomNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    reduceMotion: Boolean = false,
) {
    val colors = LocalAppColors.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.card),
    ) {
        // Very thin, subtle divider above the bar.
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.line)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                val pop by animateFloatAsState(
                    targetValue = if (selected) 1f else 0f,
                    animationSpec = if (reduceMotion) snap() else tween(260),
                    label = "bottomNavPop",
                )
                val iconTint = if (selected) colors.accent1 else colors.muted
                val labelColor = if (selected) colors.accent1 else colors.muted
                val capsule = if (selected) {
                    colors.accent1.copy(alpha = 0.12f + 0.06f * pop)
                } else {
                    Color.Transparent
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(index) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .width(52.dp)
                            .height(30.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(capsule)
                            .scale(if (reduceMotion) 1f else 1f + 0.04f * pop),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = iconTint,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = item.label,
                        color = labelColor,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}
