package com.pokemontcg.sammlung.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import com.pokemontcg.sammlung.data.local.entities.CardEntity
import com.pokemontcg.sammlung.data.local.user.CardCategory
import com.pokemontcg.sammlung.data.local.user.CardGrading
import com.pokemontcg.sammlung.data.local.entities.PokemonEntity
import com.pokemontcg.sammlung.data.local.user.UserCardEntityV2
import com.pokemontcg.sammlung.data.model.MergedCatalogCard
import com.pokemontcg.sammlung.data.model.mergeCardsByRawId
import com.pokemontcg.sammlung.data.repository.CatalogRepository
import com.pokemontcg.sammlung.data.repository.CollectionRepository
import com.pokemontcg.sammlung.data.preferences.AppPreferencesRepository
import com.pokemontcg.sammlung.data.repository.PriceRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PokemonDetailViewModel(
    private val catalogRepository: CatalogRepository,
    private val collectionRepository: CollectionRepository,
    priceRepository: PriceRepository,
    preferencesRepository: AppPreferencesRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val dexId: Int = savedStateHandle["dexId"] ?: 1
    private val pokemonIdStr: String = dexId.toString()

    private val _pokemon = MutableStateFlow<PokemonEntity?>(null)
    val pokemon: StateFlow<PokemonEntity?> = _pokemon.asStateFlow()

    val cards: StateFlow<List<CardEntity>> = catalogRepository.getCardsByPokemon(dexId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    /**
     * The same cards merged across language prints (one entry per artwork) for the favourite
     * and secondary card selection lists — exactly like the wishlist catalog search. The
     * representative print follows the preferred language.
     */
    val mergedCards: StateFlow<List<MergedCatalogCard>> = combine(
        cards,
        preferencesRepository.preferredLanguageFlow
    ) { allCards, preferredLanguage ->
        mergeCardsByRawId(allCards, preferredLanguage)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val userCards: StateFlow<List<UserCardEntityV2>> = collectionRepository.getUserCardsForPokemon(dexId, pokemonIdStr)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    /** English card names as an additional display line; off by default. */
    val showEnglishNames: StateFlow<Boolean> = preferencesRepository.showEnglishNamesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    val wishlistCardIds: StateFlow<Set<String>> = collectionRepository.getWishlist()
        .map { wishlist -> wishlist.map { it.cardId }.toSet() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptySet()
        )

    val totalPrice: StateFlow<Double?> = priceRepository.getTotalPriceForPokemon(pokemonIdStr)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    /**
     * Price points of this Pokémon's owned prints, for the per-card value chart.
     * Filtered through the pure helper so the selection logic is unit-testable.
     */
    val priceHistory: StateFlow<List<com.pokemontcg.sammlung.data.local.user.PriceHistoryEntity>> = combine(
        userCards,
        priceRepository.getAllHistory()
    ) { owned, history ->
        com.pokemontcg.sammlung.util.filterHistoryForCards(history, owned.map { it.cardId }.toSet())
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    init {
        viewModelScope.launch {
            // Targeted query instead of collecting the whole Pokédex to find one entry.
            catalogRepository.observePokemonByDexId(dexId).collect { found ->
                _pokemon.value = found
            }
        }
    }

    /** Persists the favourite together with the category picked in the follow-up popup. */
    fun setPrimaryCard(card: CardEntity, category: CardCategory) {
        viewModelScope.launch {
            collectionRepository.setAsPrimaryCard(card, pokemonIdStr, category)
        }
    }

    fun removePrimaryCard() {
        viewModelScope.launch {
            collectionRepository.removePrimaryCard(pokemonIdStr)
        }
    }

    fun updateCardDetails(
        rowId: Long,
        quantity: Int,
        condition: String?,
        language: String,
        notes: String?,
        category: String,
        grading: CardGrading = CardGrading()
    ) {
        viewModelScope.launch {
            // The row id pins the edit to exactly the tapped entry; a card id could match
            // several rows when the same print is stored in more than one language.
            val userCard = userCards.value.firstOrNull { it.id == rowId } ?: return@launch
            collectionRepository.updateUserCard(
                sanitizeUserCardDetails(
                    userCard = userCard,
                    quantity = quantity,
                    condition = condition,
                    language = language,
                    notes = notes,
                    category = category,
                    grading = grading
                )
            )
        }
    }

    fun updatePrimaryCategory(category: String) {
        val primary = userCards.value.firstOrNull { it.isPrimary } ?: return
        updateCardDetails(
            rowId = primary.id,
            quantity = primary.quantity,
            condition = primary.condition,
            language = primary.language,
            notes = primary.notes,
            category = category,
            // A category change must not wipe the stored grading of the slab.
            grading = CardGrading(primary.gradingCompany, primary.grade, primary.certNumber)
        )
    }

    fun toggleWishlist(card: CardEntity) {
        viewModelScope.launch {
            applyWishlistToggle(
                cardId = card.id,
                loadWishlist = collectionRepository::getWishlistOnce,
                add = collectionRepository::addToWishlist,
                remove = collectionRepository::removeFromWishlist
            )
        }
    }

    fun addSecondaryCard(card: CardEntity, category: CardCategory) {
        viewModelScope.launch {
            // Keep the language of the selected card instead of hard-coding German.
            collectionRepository.addSecondaryCard(
                cardId = card.id,
                pokemonId = pokemonIdStr,
                category = category,
                language = card.language
            )
        }
    }

    fun removeSecondaryCard(rowId: Long) {
        viewModelScope.launch {
            // Row id instead of card id: a print can be stored in several languages and
            // deleting by card id would remove all of them at once.
            collectionRepository.removeUserCardById(rowId)
        }
    }

    class Factory(
        private val catalogRepository: CatalogRepository,
        private val collectionRepository: CollectionRepository,
        private val priceRepository: PriceRepository,
        private val preferencesRepository: AppPreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: androidx.lifecycle.viewmodel.CreationExtras): T {
            val savedStateHandle = extras.createSavedStateHandle()
            return PokemonDetailViewModel(
                catalogRepository,
                collectionRepository,
                priceRepository,
                preferencesRepository,
                savedStateHandle
            ) as T
        }
    }
}
