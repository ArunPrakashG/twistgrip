package com.arunprakashg.pitwall.ui.documents

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.documents.BikeDocument
import com.arunprakashg.pitwall.documents.DocKind
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.documents.Documents
import com.arunprakashg.pitwall.documents.Standing
import com.arunprakashg.pitwall.documents.under
import com.arunprakashg.pitwall.ui.common.Access
import com.arunprakashg.pitwall.ui.common.AccessCard
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.rememberAccess
import com.arunprakashg.pitwall.ui.common.rowSub

internal val DocKind.icon: ImageVector get() = when (this) {
    DocKind.Insurance -> Icons.Outlined.Shield
    DocKind.Puc -> Icons.Outlined.Eco
    DocKind.Rc, DocKind.Licence -> Icons.Outlined.CreditCard
    DocKind.Other -> Icons.Outlined.Description
}

@Composable
internal fun Standing.color(fine: Color): Color = when (this) {
    Standing.RanOut -> Pitwall.colors.danger
    Standing.RunningOut -> Pitwall.colors.warn
    Standing.Fine -> fine
}

/** The papers kept under a bike's profile, the ones running out first. */
@Composable
internal fun DocumentsSection(bike: Bike, onAdd: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { Documents.load(context) }
    val all by Documents.all.collectAsState()
    val today = DocumentReminders.today()
    val docs = (all ?: return).under(bike, today)
    // A reminder that was held back shows as soon as it is allowed to.
    val access = rememberAccess(Access.Notifications, onAllowed = { DocumentReminders.check(context) })

    SectionHeader("DOCUMENTS")
    if (!access.allowed && docs.any { DocumentReminders.nextDay(it) != null }) {
        AccessCard(access, "Reminders can't show until they're allowed", "documents-access")
        Spacer(Modifier.height(12.dp))
    }
    GroupCard(Modifier.testTag("documents")) {
        docs.forEachIndexed { i, d -> DocumentRow(d, today, first = i == 0) { onOpen(d.id) } }
        NavRow(
            "Add a document", if (docs.isEmpty()) "Insurance, PUC, RC, licence. Get a reminder before one runs out." else null,
            Icons.Outlined.Add, "document-add", onAdd, first = docs.isEmpty(), chevron = false,
        )
    }
    BasicText(
        "These are your own copies, kept only on this phone. At a police check, show the ones in DigiLocker or mParivahan.",
        Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp),
        style = rowSub().copy(fontSize = 13.sp, lineHeight = 19.sp),
    )
}

@Composable
private fun DocumentRow(d: BikeDocument, today: java.time.LocalDate, first: Boolean, onClick: () -> Unit) {
    val c = Pitwall.colors
    val standing = d.standing(today)
    val left = d.daysLeft(today)
    val line = when {
        d.until == null -> "No end date set"
        standing == Standing.RanOut -> DocumentReminders.runsOut(d, today)!!
        else -> "Valid until ${DocumentReminders.date(d.until)}"
    } + if (d.kind == DocKind.Licence) " · for all your bikes" else ""
    NavRow(
        d.title, line, d.kind.icon, "document-row-${d.kind.name}", onClick, first = first,
        trailing = when {
            standing == Standing.Fine -> null
            standing == Standing.RanOut -> "RAN OUT"
            left == 0L -> "TODAY"
            left == 1L -> "1 DAY"
            else -> "$left DAYS"
        },
        trailingColor = standing.color(c.text3), chevron = standing == Standing.Fine, iconTint = standing.color(c.text2),
    )
}
