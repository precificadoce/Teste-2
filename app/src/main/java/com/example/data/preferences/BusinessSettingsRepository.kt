package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "precificadoce_settings")

val DEFAULT_PRODUCT_CATEGORIES = listOf("Brigadeiros", "Bolos", "Brownies", "Tortas", "Sobremesas")
val DEFAULT_INGREDIENT_CATEGORIES = listOf("Laticínios", "Chocolates", "Secos & Ovos", "Frutas", "Embalagens", "Outros")

enum class ThemeMode(val label: String) {
    SYSTEM("Automático"),
    LIGHT("Claro"),
    DARK("Escuro");

    companion object {
        fun fromName(value: String?): ThemeMode =
            entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

data class BusinessSettings(
    val businessName: String = "Minha Confeitaria",
    val hourlyRate: Double = 25.0,
    val gasCostPerMinute: Double = 0.10,
    val defaultOverheadPercent: Double = 15.0,
    val defaultProfitMarkupPercent: Double = 100.0,
    val defaultCardFeePercent: Double = 4.99,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val productCategories: List<String> = DEFAULT_PRODUCT_CATEGORIES,
    val ingredientCategories: List<String> = DEFAULT_INGREDIENT_CATEGORIES
)

class BusinessSettingsRepository(private val context: Context) {
    private object Keys {
        val BUSINESS_NAME = stringPreferencesKey("business_name")
        val HOURLY_RATE = doublePreferencesKey("hourly_rate")
        val GAS_COST_PER_MINUTE = doublePreferencesKey("gas_cost_per_minute")
        val DEFAULT_OVERHEAD_PCT = doublePreferencesKey("default_overhead_pct")
        val DEFAULT_PROFIT_MARKUP_PCT = doublePreferencesKey("default_profit_markup_pct")
        val DEFAULT_CARD_FEE_PCT = doublePreferencesKey("default_card_fee_pct")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PRODUCT_CATEGORIES = stringPreferencesKey("product_categories")
        val INGREDIENT_CATEGORIES = stringPreferencesKey("ingredient_categories")
    }

    val settingsFlow: Flow<BusinessSettings> = context.dataStore.data.map { prefs ->
        BusinessSettings(
            businessName = prefs[Keys.BUSINESS_NAME] ?: "Minha Confeitaria",
            hourlyRate = prefs[Keys.HOURLY_RATE] ?: 25.0,
            gasCostPerMinute = prefs[Keys.GAS_COST_PER_MINUTE] ?: 0.10,
            defaultOverheadPercent = prefs[Keys.DEFAULT_OVERHEAD_PCT] ?: 15.0,
            defaultProfitMarkupPercent = prefs[Keys.DEFAULT_PROFIT_MARKUP_PCT] ?: 100.0,
            defaultCardFeePercent = prefs[Keys.DEFAULT_CARD_FEE_PCT] ?: 4.99,
            themeMode = ThemeMode.fromName(prefs[Keys.THEME_MODE]),
            productCategories = decodeCategories(prefs[Keys.PRODUCT_CATEGORIES], DEFAULT_PRODUCT_CATEGORIES),
            ingredientCategories = decodeCategories(prefs[Keys.INGREDIENT_CATEGORIES], DEFAULT_INGREDIENT_CATEGORIES)
        )
    }

    suspend fun updateSettings(settings: BusinessSettings) {
        context.dataStore.edit { prefs ->
            prefs[Keys.BUSINESS_NAME] = settings.businessName.ifBlank { "Minha Confeitaria" }
            prefs[Keys.HOURLY_RATE] = settings.hourlyRate.coerceAtLeast(0.0)
            prefs[Keys.GAS_COST_PER_MINUTE] = settings.gasCostPerMinute.coerceAtLeast(0.0)
            prefs[Keys.DEFAULT_OVERHEAD_PCT] = settings.defaultOverheadPercent.coerceIn(0.0, 200.0)
            prefs[Keys.DEFAULT_PROFIT_MARKUP_PCT] = settings.defaultProfitMarkupPercent.coerceIn(0.0, 500.0)
            prefs[Keys.DEFAULT_CARD_FEE_PCT] = settings.defaultCardFeePercent.coerceIn(0.0, 50.0)
            prefs[Keys.THEME_MODE] = settings.themeMode.name
            prefs[Keys.PRODUCT_CATEGORIES] = encodeCategories(settings.productCategories.ifEmpty { DEFAULT_PRODUCT_CATEGORIES })
            prefs[Keys.INGREDIENT_CATEGORIES] = encodeCategories(settings.ingredientCategories.ifEmpty { DEFAULT_INGREDIENT_CATEGORIES })
        }
    }

    suspend fun updateProductCategories(categories: List<String>) {
        context.dataStore.edit { prefs ->
            prefs[Keys.PRODUCT_CATEGORIES] = encodeCategories(categories.ifEmpty { DEFAULT_PRODUCT_CATEGORIES })
        }
    }

    suspend fun updateIngredientCategories(categories: List<String>) {
        context.dataStore.edit { prefs ->
            prefs[Keys.INGREDIENT_CATEGORIES] = encodeCategories(categories.ifEmpty { DEFAULT_INGREDIENT_CATEGORIES })
        }
    }

    private fun encodeCategories(list: List<String>): String {
        val arr = JSONArray()
        list.map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { arr.put(it) }
        return arr.toString()
    }

    private fun decodeCategories(raw: String?, fallback: List<String>): List<String> {
        if (raw.isNullOrBlank()) return fallback
        return runCatching {
            val arr = JSONArray(raw)
            val result = buildList {
                for (i in 0 until arr.length()) {
                    val value = arr.optString(i).trim()
                    if (value.isNotEmpty() && !contains(value)) add(value)
                }
            }
            result.ifEmpty { fallback }
        }.getOrDefault(fallback)
    }
}
