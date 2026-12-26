package com.arunprakashg.pitwall.ui.costs

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.RunningCost
import com.arunprakashg.pitwall.data.garage.Expense
import com.arunprakashg.pitwall.data.garage.ExpenseKind
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.HoldButton
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.ui.common.ChoiceChips
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.documents.DateDialog
import java.time.LocalDate

private const val MOST_RS = 9_999_999.0
private val MONTHS = 1..60

private enum class Picking { Paid, Starts }

/** An amount as typed: whole rupees when that says it all. */
private fun typed(rs: Double) = if (rs % 1.0 == 0.0) "%.0f".format(java.util.Locale.US, rs) else "%.2f".format(java.util.Locale.US, rs)

/** One expense to add, or to change or delete when it has been saved before. [since] is where the bike's figure starts. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExpenseSheet(expense: Expense, since: LocalDate?, onDismiss: () -> Unit, onSave: (Expense) -> Unit, onDelete: (Expense) -> Unit = {}) {
    val c = Pitwall.colors
    val today = DocumentReminders.today()
    val saved = expense.id != 0L
    var kindKey by rememberSaveable(expense.id) { mutableStateOf(expense.kind) }
    var amount by rememberSaveable(expense.id) { mutableStateOf(if (expense.amountRs > 0) typed(expense.amountRs) else "") }
    var paid by rememberSaveable(expense.id) { mutableStateOf(expense.paidDay) }
    var starts by rememberSaveable(expense.id) { mutableStateOf(expense.startDay) }
    var months by rememberSaveable(expense.id) { mutableStateOf((expense.months ?: 12).toString()) }
    var note by rememberSaveable(expense.id) { mutableStateOf(expense.note.orEmpty()) }
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }

    val insurance = kindKey == ExpenseKind.Insurance.key
    val rs = amount.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it <= MOST_RS }
    val covers = months.toIntOrNull()?.takeIf { it in MONTHS }
    val ready = rs != null && (!insurance || covers != null)
    val now = expense.copy(
        kind = kindKey, amountRs = rs ?: 0.0, paidDay = paid, note = note.trim().ifEmpty { null },
        startDay = (starts ?: paid).takeIf { insurance }, months = covers.takeIf { insurance },
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.bg1, contentColor = c.text1,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp).testTag("expense-sheet")) {
            BasicText(if (saved) "Change an expense" else "Add an expense", style = Pitwall.type.titleM.copy(fontSize = 24.sp, lineHeight = 30.sp, color = c.text1))
            Spacer(Modifier.height(14.dp))
            ChoiceChips(ExpenseKind.entries, ExpenseKind.entries.first { it.key == now.what.key }, { it.label }, { "expense-kind-${it.key}" }) { kindKey = it.key }
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TypedField("AMOUNT", amount, { t -> amount = t.filter { it.isDigit() || it == '.' || it == ',' }.take(10) }, "--", "Amount in rupees", "expense-amount", KeyboardType.Decimal, before = "₹\u00A0")
                DayField(if (insurance) "PAID ON" else "DATE", LocalDate.ofEpochDay(paid), "expense-date") { picking = Picking.Paid }
                if (insurance) {
                    DayField("STARTS", LocalDate.ofEpochDay(starts ?: paid), "expense-starts") { picking = Picking.Starts }
                    TypedField("COVERS", months, { t -> months = t.filter(Char::isDigit).take(2) }, "12", "Months covered", "expense-months", KeyboardType.Number, after = if (months == "1") " month" else " months")
                }
                TypedField("NOTE, IF YOU WANT ONE", note, { note = it.take(60) }, "Add a note", "Note", "expense-note", KeyboardType.Text)
            }
            Spacer(Modifier.height(18.dp))
            PillButton("Save", { onSave(now) }, Modifier.fillMaxWidth().testTag("expense-save"), enabled = ready, minHeight = 56.dp)
            if (insurance && ready) {
                val used = RunningCost.counted(now, since, today)
                BasicText(
                    "A year's insurance on one day would make every ${if (com.arunprakashg.pitwall.data.Units.miles) "mile" else "kilometre"} look dear. Only the part used so far counts: " +
                        "${used.days} of ${used.ofDays} days, ${CostText.rs(used.rs)}. Every other type counts in full on its date.",
                    Modifier.padding(horizontal = 4.dp, vertical = 14.dp).testTag("expense-spread"), style = rowSub().copy(lineHeight = 17.sp),
                )
            }
            if (saved) {
                Spacer(Modifier.height(12.dp))
                HoldButton("Hold to delete", "Keep holding", { onDelete(expense) }, Modifier.fillMaxWidth().testTag("expense-delete"))
            }
        }
    }
    picking?.let { which ->
        val start = LocalDate.ofEpochDay(if (which == Picking.Paid) paid else starts ?: paid)
        DateDialog(start, canClear = false, onClose = { picking = null }, latest = today.takeIf { which == Picking.Paid }) { d ->
            if (d != null) if (which == Picking.Paid) paid = d.toEpochDay() else starts = d.toEpochDay()
            picking = null
        }
    }
}

@Composable
internal fun TypedField(
    label: String, value: String, onValue: (String) -> Unit, empty: String, words: String, tag: String, keyboard: KeyboardType,
    before: String = "", after: String = "",
) {
    val c = Pitwall.colors
    val style = Pitwall.type.bodyStrong.copy(fontSize = 18.sp, lineHeight = 24.sp, color = c.text1)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.bg2).padding(horizontal = 16.dp, vertical = 12.dp)) {
        DataLabel(label)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (before.isNotEmpty()) BasicText(before, style = style)
            BasicTextField(
                value, onValue, Modifier.weight(1f).testTag(tag).semantics { contentDescription = words },
                singleLine = true, textStyle = style, cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(keyboardType = keyboard, capitalization = KeyboardCapitalization.Sentences),
                visualTransformation = if (after.isEmpty() || value.isEmpty()) VisualTransformation.None else Ending(after),
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty()) BasicText(empty, style = style.copy(color = c.text3))
                        inner()
                    }
                },
            )
        }
    }
}

@Composable
internal fun DayField(label: String, day: LocalDate, tag: String, format: (LocalDate) -> String = DocumentReminders::date, onOpen: () -> Unit) {
    val c = Pitwall.colors
    Column(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).background(c.bg2)
            .clickable(role = Role.Button, onClickLabel = "Pick a date", onClick = onOpen).testTag(tag).padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        DataLabel(label)
        Spacer(Modifier.height(4.dp))
        BasicText(format(day), style = Pitwall.type.bodyStrong.copy(fontSize = 18.sp, lineHeight = 24.sp, color = c.text1))
    }
}

/** Shows what was typed with its unit after it, "12 months"; the cursor stays in the typed part. */
private class Ending(private val after: String) : VisualTransformation {
    override fun filter(text: AnnotatedString) = TransformedText(
        AnnotatedString(text.text + after),
        object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = offset
            override fun transformedToOriginal(offset: Int) = offset.coerceAtMost(text.length)
        },
    )
}
