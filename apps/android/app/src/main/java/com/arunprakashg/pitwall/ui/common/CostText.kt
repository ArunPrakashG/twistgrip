package com.arunprakashg.pitwall.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.arunprakashg.pitwall.data.FuelPrice
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import java.util.Locale

/** How money reads everywhere in the app, next to the economy it comes from. The spaces in it don't break, so a sum never loses its number to the next line. */
object CostText {
    /** "₹ 1,250" */
    fun rs(v: Double): String = "₹\u00A0%,.0f".format(Locale.US, v)

    /** "≈ ₹ 1,250", for money worked out from the gauge or the distance and not known to be spent. */
    fun about(v: Double): String = "≈\u00A0${rs(v)}"

    /** What a fill-up cost, marked when its litres were read off the gauge; null without a price. */
    fun of(f: FillUp): String? = f.pricePerLitre?.let { if (f.auto) about(it * f.litres) else rs(it * f.litres) }

    /** The number alone: "1,250". */
    fun value(v: Double): String = "%,.0f".format(Locale.US, v)

    /** What a kilometre costs, to one decimal, a mile when the rider reads miles: "₹ 3.4/km", "₹ 5.5/mi". */
    fun perKm(rsPerKm: Double): String = "₹\u00A0%.1f/%s".format(Locale.US, Units.perDist(rsPerKm), Units.distUnit)

    /** A cost per kilometre, or per mile, to the paisa and without the unit: "₹ 4.48". */
    fun each(rsPerKm: Double): String = "₹\u00A0%.2f".format(Locale.US, Units.perDist(rsPerKm))

    /** What a litre costs, to the paisa: "₹ 102.92". */
    fun perLitre(rs: Double): String = "₹\u00A0%.2f".format(Locale.US, rs)
}

/** The price of a litre of the usual fuel now: the newer of its last priced fill-up and the one set in Settings. */
@Composable
fun rememberFuelPrice(): FuelPrice {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val usual = settings.usualFuel
    val lastPriced by remember(usual) { PitwallDb.get(context).garage().lastPriced(usual) }.collectAsState(initial = null)
    return FuelPrice.current(settings, lastPriced)
}
