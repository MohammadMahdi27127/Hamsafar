package app.hamsafar.android.feature.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.LocalAppColors

/** A supported calling country for the phone-auth screen. */
data class Country(
    val isoCode: String,
    val nameFa: String,
    val flag: String,
    val callingCode: String,
)

/**
 * Countries the product actually supports.  Only Iran is implemented; the
 * selector never offers a country whose prefix/validation is not wired.
 */
object SupportedCountries {
    val Iran = Country(isoCode = "IR", nameFa = "ایران", flag = "🇮🇷", callingCode = "+98")
    val all: List<Country> = listOf(Iran)
    val default: Country = Iran
}

private val ErrorColor = Color(0xFFE94560)

/**
 * Country selection field (separate control above the phone field).
 *
 * RTL layout: flag and country name sit on the right, the calling code and a
 * chevron on the left.  Only the supported countries are offered; selecting a
 * country updates the calling code shown in the phone field.
 */
@Composable
fun CountrySelector(
    selected: Country,
    onSelect: (Country) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalAppColors.current
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.card.copy(alpha = 0.35f))
                .border(1.dp, colors.line, RoundedCornerShape(14.dp))
                .clickable(enabled = enabled) { expanded = true }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Right (leading in RTL): flag + name.
            Text(text = selected.flag, fontSize = 20.sp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = selected.nameFa,
                color = colors.ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.weight(1f))
            // Left (trailing in RTL): calling code + chevron.
            Text(
                text = selected.callingCode,
                color = colors.muted,
                fontSize = 15.sp,
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = "انتخاب کشور",
                tint = colors.muted,
                modifier = Modifier.size(22.dp),
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            SupportedCountries.all.forEach { country ->
                DropdownMenuItem(
                    text = {
                        Text("${country.flag}  ${country.nameFa}  ${country.callingCode}")
                    },
                    onClick = {
                        expanded = false
                        onSelect(country)
                    },
                )
            }
        }
    }
}

/**
 * Phone-number field.
 *
 * Layout (forced LTR so digits never reverse under RTL bidi):
 *   ``+98 | 09 923 456 789``
 *
 * ``+98`` and ``09`` are fixed, non-editable prefixes; the user edits only the
 * nine-digit suffix, grouped in threes.  The caret, paste, select-all and
 * deletion behave natively because the editable text is bound to the suffix.
 */
@Composable
fun PhoneField(
    country: Country,
    suffix: String,
    onSuffixChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
) {
    val colors = LocalAppColors.current
    var focused by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.card.copy(alpha = 0.35f))
            .border(
                width = if (focused || isError) 1.5.dp else 1.dp,
                color = when {
                    isError -> ErrorColor
                    focused -> colors.accent1
                    else -> colors.line
                },
                shape = RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Force LTR for the numeric row so the fixed prefixes stay on the left
        // and the digits keep their logical order regardless of app locale.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = country.callingCode,
                    color = colors.accent1,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(22.dp)
                        .background(colors.line),
                )
                Spacer(Modifier.width(10.dp))
                // Fixed national prefix.
                Text(
                    text = PhoneNumberInput.NATIONAL_PREFIX,
                    color = colors.ink,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(textDirection = TextDirection.Ltr),
                )
                Spacer(Modifier.width(2.dp))
                BasicTextField(
                    value = suffix,
                    onValueChange = { onSuffixChange(PhoneNumberInput.extractSuffix(it)) },
                    enabled = enabled,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = colors.ink,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        textDirection = TextDirection.Ltr,
                    ),
                    cursorBrush = SolidColor(colors.accent1),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    visualTransformation = PhoneGroupingTransformation(),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { focused = it.isFocused },
                    decorationBox = { innerTextField ->
                        Box {
                            if (suffix.isEmpty()) {
                                Text(
                                    text = "••• ••• •••",
                                    color = colors.muted,
                                    fontSize = 17.sp,
                                    style = TextStyle(textDirection = TextDirection.Ltr),
                                )
                            }
                            innerTextField()
                        }
                    },
                )
            }
        }
    }
}
