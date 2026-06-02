package com.quilterrier.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Locale

// ──────────────────────────────────────────────────────────────────────────────
// Unit system models
// ──────────────────────────────────────────────────────────────────────────────

enum class UnitSystem { METRIC, IMPERIAL }

private val IMPERIAL_COUNTRIES = setOf("US", "LR", "MM")

fun detectDefaultUnitSystem(): UnitSystem {
    val country = Locale.getDefault().country.uppercase()
    return if (country in IMPERIAL_COUNTRIES) UnitSystem.IMPERIAL else UnitSystem.METRIC
}

// ──────────────────────────────────────────────────────────────────────────────
// DataStore singleton
// ──────────────────────────────────────────────────────────────────────────────

private val Context.weightPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "weight_unit_prefs"
)

private val KEY_UNIT_SYSTEM = stringPreferencesKey("unit_system")

object WeightUnitPreferences {

    fun getUnitSystemFlow(context: Context): Flow<UnitSystem> =
        context.weightPrefsDataStore.data.map { prefs ->
            val stored = prefs[KEY_UNIT_SYSTEM]
            if (stored != null) UnitSystem.valueOf(stored) else detectDefaultUnitSystem()
        }

    suspend fun setUnitSystem(context: Context, system: UnitSystem) {
        context.weightPrefsDataStore.edit { prefs ->
            prefs[KEY_UNIT_SYSTEM] = system.name
        }
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Unit helpers
    // ──────────────────────────────────────────────────────────────────────────

    /** Returns the storage unit for the given pet size + measurement system. */
    fun unitForPetSize(petSize: PetSize, system: UnitSystem): String = when {
        petSize == PetSize.LARGE && system == UnitSystem.METRIC   -> "KG"
        petSize == PetSize.LARGE && system == UnitSystem.IMPERIAL -> "LB"
        petSize == PetSize.SMALL && system == UnitSystem.METRIC   -> "G"
        else                                                       -> "OZ"
    }

    /** Converts [value] from [fromUnit] to [toUnit]. Returns [value] unchanged if units match. */
    fun convertWeight(value: Float, fromUnit: String, toUnit: String): Float {
        if (fromUnit == toUnit) return value
        // Normalise to grams first, then convert to target
        val grams: Float = when (fromUnit) {
            "KG" -> value * 1_000f
            "G"  -> value
            "LB" -> value * 453.592f
            "OZ" -> value * 28.3495f
            else -> value
        }
        return when (toUnit) {
            "KG" -> grams / 1_000f
            "G"  -> grams
            "LB" -> grams / 453.592f
            "OZ" -> grams / 28.3495f
            else -> value
        }
    }

    /**
     * Determines the display unit for a given pet.
     * Converts a stored [value]+[storedUnit] to the user's preferred system.
     * Returns a Pair of (convertedValue, displayUnit).
     */
    fun displayWeight(
        value: Float,
        storedUnit: String,
        petSize: PetSize,
        system: UnitSystem
    ): Pair<Float, String> {
        val targetUnit = unitForPetSize(petSize, system)
        val converted = convertWeight(value, storedUnit, targetUnit)
        return Pair(converted, targetUnit)
    }

    /** Formats a weight value for display, e.g. "3.5" or "350" depending on magnitude. */
    fun formatWeightValue(value: Float, unit: String, locale: Locale = Locale.getDefault()): String {
        return when (unit) {
            "G", "OZ" -> if (value == kotlin.math.floor(value.toDouble()).toFloat()) {
                value.toInt().toString()
            } else {
                "%.1f".format(locale, value)
            }
            else -> "%.2f".format(locale, value).trimEnd('0').trimEnd('.')
        }
    }

    /** Returns the lowercase label for a unit, e.g. "kg", "g", "lb", "oz". */
    fun unitLabel(unit: String): String = unit.lowercase()
}
