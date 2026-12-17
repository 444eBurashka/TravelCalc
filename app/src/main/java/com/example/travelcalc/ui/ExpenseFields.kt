package com.example.travelcalc.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.travelcalc.domain.PaymentMethod
import com.example.travelcalc.travelDate
import com.example.travelcalc.ui.theme.TravelCalcTheme
import java.time.LocalDate

@Composable
internal fun reviewedBackground() =
    if (MaterialTheme.colorScheme.surface.luminance() > .5f) Color(0xFFE2E4E4) else Color(0xFF353839)

@Composable
internal fun reviewedText() =
    if (MaterialTheme.colorScheme.surface.luminance() > .5f) Color(0xFF525656) else Color(0xFFC5CACA)

internal val PaymentMethod.displayName: String
    get() = when (this) {
        PaymentMethod.UNSPECIFIED -> "Не указан"
        PaymentMethod.CARD -> "Карта"
        PaymentMethod.CASH -> "Наличные"
    }

@Composable
internal fun ExpenseTitle(
    title: String, onTitle: (String) -> Unit, reviewed: Boolean, onReviewed: (Boolean) -> Unit,
) {
    val ink = if (reviewed) reviewedText() else MaterialTheme.colorScheme.onSurface
    Surface(
        color = if (reviewed) reviewedBackground() else MaterialTheme.colorScheme.surface,
        contentColor = ink, shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(12.dp)) {
            OutlinedTextField(
                value = title, onValueChange = onTitle,
                modifier = Modifier.fillMaxWidth().testTag("expenseTitle"),
                label = { Text("Название расхода") },
                minLines = 2,
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = ink, unfocusedTextColor = ink),
            )
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(reviewed, role = Role.Checkbox, onValueChange = onReviewed),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = reviewed, onCheckedChange = null)
                Spacer(Modifier.width(10.dp))
                Text("Расход проверен")
            }
        }
    }
}

@Composable
internal fun ExpenseDate(day: String, change: (String) -> Unit) {
    Field(day, change, "Дата · ДД.ММ.ГГГГ")
    val context = LocalContext.current
    TextButton({
        val initial = runCatching { LocalDate.parse(day.trim(), travelDate) }.getOrDefault(LocalDate.now())
        android.app.DatePickerDialog(context, { _, year, month, date ->
            change(LocalDate.of(year, month + 1, date).format(travelDate))
        }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
    }) { Text("Выбрать в календаре") }
}

@Composable
internal fun PaymentChoices(method: PaymentMethod, change: (PaymentMethod) -> Unit) {
    Text("Способ оплаты", style = MaterialTheme.typography.titleMedium)
    PaymentMethod.entries.forEach { option ->
        Choice(option.displayName, method == option) { change(option) }
    }
}

@Preview(widthDp = 320, showBackground = true)
@Preview(widthDp = 720, heightDp = 360, showBackground = true)
@Composable
private fun ExpenseFieldsPreview() {
    TravelCalcTheme {
        Column(Modifier.widthIn(max = 600.dp).padding(12.dp)) {
            ExpenseTitle("Билеты на автобус и экскурсию по старому городу для всей группы", {}, true, {})
            ExpenseColors(-1, null, {}, {})
        }
    }
}
