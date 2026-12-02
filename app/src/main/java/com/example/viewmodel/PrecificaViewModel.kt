package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.IngredientEntity
import com.example.data.local.OrderQuoteEntity
import com.example.data.local.OrderQuoteItemEntity
import com.example.data.local.PrecificaDoceDatabase
import com.example.data.local.QuoteWithItems
import com.example.data.local.RecipeEntity
import com.example.data.local.RecipeIngredientEntity
import com.example.data.local.RecipeWithIngredients
import com.example.data.preferences.BusinessSettings
import com.example.data.preferences.BusinessSettingsRepository
import com.example.data.repository.PrecificaRepository
import com.example.domain.GasCylinderType
import com.example.domain.MeasurementUnit
import com.example.domain.PricedIngredientLine
import com.example.domain.PricingCalculator
import com.example.domain.RecipePricingBreakdown
import com.example.util.MediaAndPrintHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PricedRecipe(
    val recipe: RecipeEntity,
    val lines: List<PricedIngredientLine>,
    val breakdown: RecipePricingBreakdown
)

data class PricedQuote(
    val quote: OrderQuoteEntity,
    val items: List<OrderQuoteItemEntity>,
    val subtotalPrice: Double,
    val subtotalCost: Double,
    val totalPrice: Double,
    val totalCost: Double,
    val netProfit: Double
)

data class PrecificaUiState(
    val isLoading: Boolean = true,
    val recipes: List<PricedRecipe> = emptyList(),
    val ingredients: List<IngredientEntity> = emptyList(),
    val quotes: List<PricedQuote> = emptyList(),
    val settings: BusinessSettings = BusinessSettings(),
    val averageMarginPercent: Double = 0.0
)

class PrecificaViewModel(
    private val repository: PrecificaRepository,
    private val settingsRepository: BusinessSettingsRepository
) : ViewModel() {

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    val uiState: StateFlow<PrecificaUiState> = combine(
        repository.recipes,
        repository.ingredients,
        repository.quotes,
        settingsRepository.settingsFlow
    ) { recipeList, ingredientList, quoteList, settings ->
        val recipeMap = recipeList.associateBy { it.recipe.id }
        val cache = mutableMapOf<Long, PricedRecipe>()
        val pricedRecipes = recipeList.map { rel ->
            resolvePricedRecipe(rel.recipe.id, recipeMap, settings, mutableSetOf(), cache)
        }
        val pricedQuotes = quoteList.map { mapToPricedQuote(it) }
        val avgMargin = if (pricedRecipes.isNotEmpty()) {
            pricedRecipes.map { it.breakdown.realMarginOnSalePercent }.average()
        } else {
            0.0
        }

        PrecificaUiState(
            isLoading = false,
            recipes = pricedRecipes,
            ingredients = ingredientList,
            quotes = pricedQuotes,
            settings = settings,
            averageMarginPercent = avgMargin
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PrecificaUiState(isLoading = true)
    )

    private fun resolvePricedRecipe(
        recipeId: Long,
        recipeMap: Map<Long, RecipeWithIngredients>,
        settings: BusinessSettings,
        visiting: MutableSet<Long>,
        cache: MutableMap<Long, PricedRecipe>
    ): PricedRecipe {
        cache[recipeId]?.let { return it }

        val rel = recipeMap[recipeId]
            ?: error("Recipe $recipeId missing from map")

        if (recipeId in visiting) {
            val emptyBreakdown = PricingCalculator.calculateBreakdown(
                ingredientsCost = 0.0,
                packagingCost = rel.recipe.packagingCost,
                prepTimeMinutes = rel.recipe.prepTimeMinutes,
                hourlyRate = settings.hourlyRate,
                overheadPercent = rel.recipe.overheadPercent,
                profitMarkupPercent = rel.recipe.profitMarkupPercent,
                cardFeePercent = rel.recipe.cardFeePercent,
                yieldQuantity = rel.recipe.yieldQuantity,
                yieldUnit = rel.recipe.yieldUnit,
                gasMinutes = 0,
                gasCostPerMinute = 0.0,
                ovenTempCelsius = rel.recipe.ovenTempCelsius,
                gasGramsConsumed = 0.0,
                wastePercent = rel.recipe.wastePercent
            )
            return PricedRecipe(rel.recipe, emptyList(), emptyBreakdown)
        }

        visiting.add(recipeId)
        val lines = rel.items.mapNotNull { itemRel ->
            val used = itemRel.recipeIngredient
            if (used.itemType == RecipeIngredientEntity.TYPE_PRODUCT) {
                val subId = used.subRecipeId ?: return@mapNotNull null
                val subExists = recipeMap[subId] ?: return@mapNotNull null
                val pricedSub = resolvePricedRecipe(subId, recipeMap, settings, visiting, cache)
                val unitCost = pricedSub.breakdown.unitCost
                PricedIngredientLine(
                    ingredientId = null,
                    subRecipeId = subId,
                    isProduct = true,
                    name = subExists.recipe.name,
                    quantityUsed = used.quantityUsed,
                    unitUsed = MeasurementUnit.UNITS,
                    packageQuantity = 1.0,
                    packageUnit = MeasurementUnit.UNITS,
                    packagePrice = unitCost,
                    gasMinutes = used.gasMinutes,
                    lineCost = used.quantityUsed * unitCost
                )
            } else {
                val ing = itemRel.ingredient ?: return@mapNotNull null
                val unitUsed = MeasurementUnit.fromSymbol(used.unitUsed)
                val packUnit = MeasurementUnit.fromSymbol(ing.packageUnit)
                val cost = PricingCalculator.calculateIngredientLineCost(
                    quantityUsed = used.quantityUsed,
                    unitUsed = unitUsed,
                    packageQuantity = ing.packageQuantity,
                    packageUnit = packUnit,
                    packagePrice = ing.packagePrice
                )
                PricedIngredientLine(
                    ingredientId = ing.id,
                    subRecipeId = null,
                    isProduct = false,
                    name = ing.name,
                    quantityUsed = used.quantityUsed,
                    unitUsed = unitUsed,
                    packageQuantity = ing.packageQuantity,
                    packageUnit = packUnit,
                    packagePrice = ing.packagePrice,
                    gasMinutes = used.gasMinutes,
                    lineCost = cost
                )
            }
        }
        visiting.remove(recipeId)

        val ingredientsSum = lines.sumOf { it.lineCost }
        val totalGasMinutes = if (rel.recipe.gasMinutes > 0) {
            rel.recipe.gasMinutes
        } else {
            lines.sumOf { it.gasMinutes }
        }
        val gasEstimate = settings.estimateGas(
            minutes = totalGasMinutes,
            ovenTempCelsius = rel.recipe.ovenTempCelsius
        )
        val breakdown = PricingCalculator.calculateBreakdown(
            ingredientsCost = ingredientsSum,
            packagingCost = rel.recipe.packagingCost,
            prepTimeMinutes = rel.recipe.prepTimeMinutes,
            hourlyRate = settings.hourlyRate,
            overheadPercent = rel.recipe.overheadPercent,
            profitMarkupPercent = rel.recipe.profitMarkupPercent,
            cardFeePercent = rel.recipe.cardFeePercent,
            yieldQuantity = rel.recipe.yieldQuantity,
            yieldUnit = rel.recipe.yieldUnit,
            gasMinutes = totalGasMinutes,
            gasCostPerMinute = gasEstimate.costPerMinute,
            ovenTempCelsius = gasEstimate.ovenTempCelsius,
            gasGramsConsumed = gasEstimate.gramsConsumed,
            wastePercent = rel.recipe.wastePercent
        )

        return PricedRecipe(
            recipe = rel.recipe,
            lines = lines,
            breakdown = breakdown
        ).also { cache[recipeId] = it }
    }

    private fun mapToPricedQuote(rel: QuoteWithItems): PricedQuote {
        val subtotalPrice = rel.items.sumOf { it.unitPrice * it.quantity }
        val subtotalCost = rel.items.sumOf { it.unitCost * it.quantity }
        val totalPrice = (subtotalPrice + rel.quote.deliveryFee - rel.quote.discountAmount).coerceAtLeast(0.0)
        val totalCost = subtotalCost + rel.quote.deliveryFee
        val netProfit = totalPrice - totalCost
        return PricedQuote(
            quote = rel.quote,
            items = rel.items,
            subtotalPrice = subtotalPrice,
            subtotalCost = subtotalCost,
            totalPrice = totalPrice,
            totalCost = totalCost,
            netProfit = netProfit
        )
    }

    fun clearFeedback() {
        _feedbackMessage.value = null
    }

    fun saveIngredient(
        id: Long = 0L,
        name: String,
        category: String,
        packageQuantity: Double,
        packageUnit: String,
        packagePrice: Double
    ) {
        viewModelScope.launch {
            repository.saveIngredient(
                IngredientEntity(
                    id = id,
                    name = name.trim(),
                    category = category,
                    packageQuantity = packageQuantity,
                    packageUnit = packageUnit,
                    packagePrice = packagePrice
                )
            )
            _feedbackMessage.value = if (id == 0L) "Insumo cadastrado!" else "Insumo atualizado!"
        }
    }

    suspend fun countIngredientUsages(ingredientId: Long): Int =
        repository.countIngredientUsages(ingredientId)

    fun deleteIngredient(ingredientId: Long) {
        viewModelScope.launch {
            repository.deleteIngredient(ingredientId)
            _feedbackMessage.value = "Insumo removido."
        }
    }

    fun saveRecipe(
        recipe: RecipeEntity,
        items: List<RecipeIngredientEntity>,
        cylinderType: GasCylinderType? = null,
        cylinderPrice: Double? = null,
        gramsPer30MinAt180: Double? = null,
        onSaved: (Long) -> Unit = {}
    ) {
        viewModelScope.launch {
            if (cylinderType != null && cylinderPrice != null && gramsPer30MinAt180 != null) {
                settingsRepository.updateGasCylinderConfig(
                    cylinderType = cylinderType,
                    cylinderPrice = cylinderPrice,
                    gramsPer30MinAt180 = gramsPer30MinAt180
                )
            }
            val savedId = repository.saveRecipe(recipe, items)
            _feedbackMessage.value = if (recipe.id == 0L) "Produto salvo!" else "Produto atualizado!"
            onSaved(savedId)
        }
    }

    fun updateProductPhoto(recipeId: Long, oldPhotoPath: String?, newPhotoPath: String?) {
        viewModelScope.launch {
            if (oldPhotoPath != null && oldPhotoPath != newPhotoPath) {
                MediaAndPrintHelper.deletePhotoFile(oldPhotoPath)
            }
            repository.updateProductPhoto(recipeId, newPhotoPath)
            _feedbackMessage.value = if (newPhotoPath == null) "Foto removida." else "Foto atualizada!"
        }
    }

    fun deleteRecipe(recipeId: Long, photoPath: String? = null, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            MediaAndPrintHelper.deletePhotoFile(photoPath)
            repository.deleteRecipe(recipeId)
            _feedbackMessage.value = "Produto excluído."
            onDeleted()
        }
    }

    fun saveQuote(
        customerName: String,
        eventDateText: String,
        deliveryFee: Double,
        discountAmount: Double,
        notes: String,
        items: List<OrderQuoteItemEntity>
    ) {
        viewModelScope.launch {
            repository.saveQuote(
                quote = OrderQuoteEntity(
                    customerName = customerName.trim().ifBlank { "Cliente" },
                    eventDateText = eventDateText.trim(),
                    deliveryFee = deliveryFee.coerceAtLeast(0.0),
                    discountAmount = discountAmount.coerceAtLeast(0.0),
                    notes = notes.trim()
                ),
                items = items
            )
            _feedbackMessage.value = "Orçamento salvo!"
        }
    }

    fun deleteQuote(quoteId: Long) {
        viewModelScope.launch {
            repository.deleteQuote(quoteId)
            _feedbackMessage.value = "Orçamento removido."
        }
    }

    fun updateSettings(settings: BusinessSettings) {
        viewModelScope.launch {
            settingsRepository.updateSettings(settings)
            _feedbackMessage.value = "Configurações salvas!"
        }
    }

    fun updateGasAndProductUsage(
        recipeId: Long,
        gasMinutes: Int,
        ovenTempCelsius: Int,
        cylinderType: GasCylinderType,
        cylinderPrice: Double,
        gramsPer30MinAt180: Double
    ) {
        viewModelScope.launch {
            settingsRepository.updateGasCylinderConfig(
                cylinderType = cylinderType,
                cylinderPrice = cylinderPrice,
                gramsPer30MinAt180 = gramsPer30MinAt180
            )
            repository.updateProductGasUsage(
                recipeId = recipeId,
                gasMinutes = gasMinutes,
                ovenTempCelsius = ovenTempCelsius
            )
            _feedbackMessage.value = "Cálculo do gás atualizado!"
        }
    }

    fun updateHeroPhoto(newPhotoPath: String?) {
        val oldPath = uiState.value.settings.heroPhotoPath
        viewModelScope.launch {
            if (oldPath != null && oldPath != newPhotoPath) {
                MediaAndPrintHelper.deletePhotoFile(oldPath)
            }
            settingsRepository.updateHeroPhotoPath(newPhotoPath)
            _feedbackMessage.value = if (newPhotoPath == null) "Foto padrão restaurada." else "Foto da tela inicial atualizada!"
        }
    }

    fun updateGasCylinderConfig(
        cylinderType: GasCylinderType,
        cylinderPrice: Double,
        gramsPer30MinAt180: Double
    ) {
        viewModelScope.launch {
            settingsRepository.updateGasCylinderConfig(
                cylinderType = cylinderType,
                cylinderPrice = cylinderPrice,
                gramsPer30MinAt180 = gramsPer30MinAt180
            )
            _feedbackMessage.value = "Valor do botijão atualizado!"
        }
    }

    fun addProductCategory(name: String) {
        val clean = name.trim()
        if (clean.isEmpty() || clean.equals("Todos", ignoreCase = true)) return
        val current = uiState.value.settings.productCategories
        if (current.any { it.equals(clean, ignoreCase = true) }) return
        viewModelScope.launch {
            settingsRepository.updateProductCategories(current + clean)
            _feedbackMessage.value = "Categoria adicionada!"
        }
    }

    fun renameProductCategory(oldName: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty() || clean.equals("Todos", ignoreCase = true)) return
        val current = uiState.value.settings.productCategories
        if (current.any { it.equals(clean, ignoreCase = true) && !it.equals(oldName, ignoreCase = true) }) return
        val updated = current.map { if (it == oldName) clean else it }
        viewModelScope.launch {
            settingsRepository.updateProductCategories(updated)
            repository.renameProductCategory(oldName, clean)
            _feedbackMessage.value = "Categoria atualizada!"
        }
    }

    fun deleteProductCategory(name: String) {
        val current = uiState.value.settings.productCategories
        if (current.size <= 1) return
        viewModelScope.launch {
            settingsRepository.updateProductCategories(current.filterNot { it == name })
            _feedbackMessage.value = "Categoria removida."
        }
    }

    fun addIngredientCategory(name: String) {
        val clean = name.trim()
        if (clean.isEmpty() || clean.equals("Todos", ignoreCase = true)) return
        val current = uiState.value.settings.ingredientCategories
        if (current.any { it.equals(clean, ignoreCase = true) }) return
        viewModelScope.launch {
            settingsRepository.updateIngredientCategories(current + clean)
            _feedbackMessage.value = "Categoria adicionada!"
        }
    }

    fun renameIngredientCategory(oldName: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty() || clean.equals("Todos", ignoreCase = true)) return
        val current = uiState.value.settings.ingredientCategories
        if (current.any { it.equals(clean, ignoreCase = true) && !it.equals(oldName, ignoreCase = true) }) return
        val updated = current.map { if (it == oldName) clean else it }
        viewModelScope.launch {
            settingsRepository.updateIngredientCategories(updated)
            repository.renameIngredientCategory(oldName, clean)
            _feedbackMessage.value = "Categoria atualizada!"
        }
    }

    fun deleteIngredientCategory(name: String) {
        val current = uiState.value.settings.ingredientCategories
        if (current.size <= 1) return
        viewModelScope.launch {
            settingsRepository.updateIngredientCategories(current.filterNot { it == name })
            _feedbackMessage.value = "Categoria removida."
        }
    }

    fun loadStarterCatalog() {
        viewModelScope.launch {
            repository.loadStarterConfectioneryCatalog()
            _feedbackMessage.value = "Produtos de exemplo adicionados!"
        }
    }

    companion object {
        fun provideFactory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val db = PrecificaDoceDatabase.getInstance(application)
                    val repo = PrecificaRepository(
                        ingredientDao = db.ingredientDao(),
                        recipeDao = db.recipeDao(),
                        quoteDao = db.quoteDao()
                    )
                    val settingsRepo = BusinessSettingsRepository(application)
                    return PrecificaViewModel(repo, settingsRepo) as T
                }
            }
    }
}
