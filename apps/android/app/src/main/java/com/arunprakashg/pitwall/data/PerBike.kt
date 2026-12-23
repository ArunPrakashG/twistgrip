package com.arunprakashg.pitwall.data

import android.content.SharedPreferences

/**
 * Preferences kept once for each of the rider's bikes: "chain_lube_km:3" is bike 3's. A phone with no bike yet
 * keeps them under the plain name, and the first bike added takes those over, as does the bike in use when the
 * app updates from a version that kept one value for every bike.
 */
internal object PerBike {
    fun key(name: String, bikeId: Long) = if (bikeId > 0) "$name:$bikeId" else name

    /** Hands what is kept under the plain names [mine] picks to [bikeId], unless that bike has its own already. */
    fun give(p: SharedPreferences, bikeId: Long, mine: (String) -> Boolean) {
        if (bikeId <= 0) return
        val plain = p.all.filterKeys { ':' !in it && mine(it) }
        if (plain.isEmpty()) return
        val edit = p.edit()
        for ((name, v) in plain) {
            val key = key(name, bikeId)
            if (!p.contains(key)) when (v) {
                is Int -> edit.putInt(key, v)
                is Long -> edit.putLong(key, v)
                is Float -> edit.putFloat(key, v)
                is Boolean -> edit.putBoolean(key, v)
                is String -> edit.putString(key, v)
            }
            edit.remove(name)
        }
        edit.apply()
    }
}
