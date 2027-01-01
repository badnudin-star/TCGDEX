package com.pokemontcg.sammlung.ui.sets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.pokemontcg.sammlung.data.local.entities.SetEntity
import com.pokemontcg.sammlung.data.model.MergedCatalogCard
import com.pokemontcg.sammlung.data.model.mergeCardsByRawId
import com.pokemontcg.sammlung.data.model.rawCardId
import com.pokemontcg.sammlung.data.preferences.AppPreferencesRepository
import com.pokemontcg.sammlung.data.repository.CatalogRepository
import com.pokemontcg.sammlung.data.repository.CollectionRepository
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * All cards of one set for the set detail screen: language prints merged per artwork, ordered
 * by card number, with the owned quantity per card so the collection status is visible.
 */
class SetDetailViewModel(
    catalogRepository: CatalogRepository,
    private val collectionRepository: CollectionRepository,
    preferencesRepository: AppPreferencesRepository,
    setId: String
) : ViewModel() {

    data class UiState(
        val set: SetEntity? = null,
        /** Merged cards ordered by card number; trainers and energies included. */
        val cards: List<MergedCatalogCard> = emptyList(),
        /** Owned quantity per artwork (raw card id), summed over language prints. */
        val ownedQuantitiesByRawId: Map<String, Int> = emptyMap(),
        /** All languages the set exists in. */
        val setLanguages: List<String> = emptyList(),
        /** English card names as an additional display line; off by default. */
        val showEnglishNames: Boolean = false,
        val isLoading: Boolean = true
    ) {
        val ownedCardCount: Int
            get() = cards.count { (ownedQuantitiesByRawId[rawCardId(it.representative.id)] ?: 0) > 0 }
        val missingCount: Int
            get() = cards.size - ownedCardCount
    }

    private val set: StateFlow<SetEntity?> = catalogRepository.getAllSets()
        .map { sets -> sets.firstOrNull { it.id == setId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val uiState: StateFlow<UiState> = combine(
        set,
        catalogRepository.getCardsForSet(setId),
        collectionRepository.getAllUserCards(),
        preferencesRepository.preferredLanguageFlow,
        preferencesRepository.showEnglishNamesFlow
    ) { set, cards, userCards, preferredLanguage, showEnglishNames ->
        val mergedCards = mergeCardsByRawId(cards, preferredLanguage)
        val quantities = userCards
            .groupBy { rawCardId(it.cardId) }
            .mapValues { (_, owned) -> owned.sumOf { it.quantity } }
        UiState(
            set = set,
            cards = mergedCards,
            ownedQuantitiesByRawId = quantities,
            setLanguages = cards.map { it.language }.distinct().sorted(),
            showEnglishNames = showEnglishNames,
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = UiState()
    )

    /**
     * Adds every not-yet-owned artwork of this set (representative print) to the wishlist,
     * skipping cards already on it. Reports how many were newly added.
     */
    fun addMissingToWishlist(onResult: (addedCount: Int) -> Unit) {
        viewModelScope.launch {
            val missingIds = missingRepresentativeIds(
                cards = uiState.value.cards,
                ownedQuantitiesByRawId = uiState.value.ownedQuantitiesByRawId
            )
            val alreadyWished = collectionRepository.getWishlistOnce().map { it.cardId }.toSet()
            val now = System.currentTimeMillis()
            var added = 0
            for (cardId in missingIds) {
                if (cardId in alreadyWished) continue
                collectionRepository.addToWishlist(
                    com.pokemontcg.sammlung.data.local.user.WishlistEntity(
                        cardId = cardId,
                        targetPrice = null,
                        notes = null,
                        addedAt = now
                    )
                )
                added++
            }
            onResult(added)
        }
    }

    class Factory(
        private val catalogRepository: CatalogRepository,
        private val collectionRepository: CollectionRepository,
        private val preferencesRepository: AppPreferencesRepository,
        private val setId: String
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(
            modelClass: Class<T>,
            extras: androidx.lifecycle.viewmodel.CreationExtras
        ): T = SetDetailViewModel(catalogRepository, collectionRepository, preferencesRepository, setId) as T
    }
}

/**
 * Representative card ids of the artworks the user does not own yet (unknown quantity or
 * zero), in list order. Pure selection logic for "add missing set cards to the wishlist".
 */
fun missingRepresentativeIds(
    cards: List<MergedCatalogCard>,
    ownedQuantitiesByRawId: Map<String, Int>
): List<String> =
    cards.filter { merged ->
        (ownedQuantitiesByRawId[rawCardId(merged.representative.id)] ?: 0) <= 0
    }.map { it.representative.id }
