package com.arunprakashg.pitwall.data

import com.arunprakashg.pitwall.data.garage.FillUp

/** The fuels a rider can pick for a fill-up: E20 petrol, the common premium ones, and any they named. */
object Fuels {
    val BUILT_IN = listOf(FillUp.E20, "XP95", "XP100")
    const val MAX_NAME = 16

    fun all(settings: Settings): List<String> = (BUILT_IN + settings.customFuels).distinct()

    fun label(fuel: String) = if (fuel == FillUp.E20) "E20 petrol" else fuel

    /** Adds a fuel the rider named and returns it; an existing one with the same name comes back as it is. Null for a blank name. */
    fun add(settings: Settings, name: String): String? {
        val n = name.trim().replace('\n', ' ').take(MAX_NAME)
        if (n.isEmpty()) return null
        all(settings).firstOrNull { it.equals(n, ignoreCase = true) || label(it).equals(n, ignoreCase = true) }?.let { return it }
        settings.customFuels = settings.customFuels + n
        return n
    }
}
