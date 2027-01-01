package com.pokemontcg.sammlung.data.repository

import com.pokemontcg.sammlung.data.export.CollectionExportData
import com.pokemontcg.sammlung.data.export.CollectionExporter
import com.pokemontcg.sammlung.data.export.ExportMergeStrategy
import com.pokemontcg.sammlung.data.export.ImportResult
import com.pokemontcg.sammlung.data.local.entities.CardEntity
import com.pokemontcg.sammlung.data.local.user.UserDatabase
import com.pokemontcg.sammlung.data.local.user.UserCardEntityV2
import com.pokemontcg.sammlung.data.local.user.CardCategory
import com.pokemontcg.sammlung.data.local.user.WishlistEntity
import com.pokemontcg.sammlung.util.AppLogger
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow

class CollectionRepository(private val userDb: UserDatabase) {

    fun getAllUserCards(): Flow<List<UserCardEntityV2>> =
        userDb.userCardDao().getAllUserCards()

    suspend fun getAllUserCardsOnce(): List<UserCardEntityV2> =
        userDb.userCardDao().getAllUserCardsOnce()

    fun getUserCardsForPokemon(dexId: Int, pokemonIdStr: String): Flow<List<UserCardEntityV2>> =
        userDb.userCardDao().getUserCardsForPokemon(dexId, pokemonIdStr)

    fun getPrimaryCard(dexId: Int, pokemonIdStr: String): Flow<UserCardEntityV2?> =
        userDb.userCardDao().getPrimaryCard(dexId, pokemonIdStr)

    fun getWishlist(): Flow<List<WishlistEntity>> =
        userDb.wishlistDao().getWishlist()

    suspend fun getWishlistOnce(): List<WishlistEntity> =
        userDb.wishlistDao().getWishlistOnce()

    suspend fun addUserCard(card: UserCardEntityV2): Long =
        userDb.userCardDao().insertUserCard(card)

    suspend fun updateUserCard(card: UserCardEntityV2) =
        userDb.userCardDao().updateUserCard(card)

    /**
     * Deletes exactly one collection row. A card-id-based delete would remove every row of
     * the print — including other languages of the same cardId — so per-row delete buttons
     * must use this row-id variant instead.
     */
    suspend fun removeUserCardById(rowId: Long) =
        userDb.userCardDao().deleteById(rowId)

    suspend fun clearPrimary(dexId: Int, pokemonIdStr: String) =
        userDb.userCardDao().clearPrimary(dexId, pokemonIdStr)

    /**
     * Marks a card as favourite and stores the category chosen right after the selection in the
     * same write, so the main screen filter never shows a stale Common/Full Art state.
     */
    suspend fun setAsPrimaryCard(
        card: CardEntity,
        pokemonId: String,
        category: CardCategory? = null,
        quantity: Int = 1
    ) {
        val dexId = pokemonId.toIntOrNull() ?: 0
        // Read-modify-write plus the flag hand-over must be atomic: without a transaction a
        // concurrent call (double tap, scanner) could leave two favourites or none at all.
        userDb.withTransaction {
            val dao = userDb.userCardDao()
            val existing = dao.findUserCard(card.id, card.language)
            val resolved = planPrimaryCardAssignment(
                cardId = card.id,
                language = card.language,
                pokemonDexId = dexId,
                pokemonId = pokemonId,
                existingCard = existing,
                now = System.currentTimeMillis(),
                category = category,
                quantity = quantity
            )
            when (val persistence = primaryCardPersistence(existing, resolved)) {
                is PrimaryCardPersistence.Insert -> {
                    dao.clearPrimary(dexId, pokemonId)
                    dao.insertUserCard(persistence.card)
                }
                is PrimaryCardPersistence.Update -> {
                    dao.updateUserCard(persistence.card)
                    // Only this row stays the favourite; the previous row must lose the flag.
                    dao.clearOtherPrimaryRows(dexId, pokemonId, persistence.card.id)
                }
            }
        }
    }

    suspend fun removePrimaryCard(pokemonId: String) {
        val dexId = pokemonId.toIntOrNull() ?: 0
        userDb.userCardDao().clearPrimary(dexId, pokemonId)
    }

    /**
     * Adds a non-favourite card for the requested language. An already owned variant keeps its
     * row and only gains one copy, so repeated use cannot duplicate the collection entry.
     */
    /**
     * @return true when the copies were actually stored. False only when the row already is
     * the favourite (that path must never mutate the favourite) — batch callers need this
     * to report honest added/skipped counts instead of assuming success.
     */
    suspend fun addSecondaryCard(
        cardId: String,
        pokemonId: String,
        category: CardCategory,
        language: String = "de",
        quantity: Int = 1
    ): Boolean {
        val dexId = pokemonId.toIntOrNull() ?: 0
        val copies = quantity.coerceAtLeast(1)
        return userDb.withTransaction {
            val dao = userDb.userCardDao()
            val resolvedLanguage = language.ifBlank { "de" }
            val existing = dao.findUserCard(cardId, resolvedLanguage)
            if (existing != null) {
                // The favourite card must never be mutated through the secondary card path:
                // bumping its quantity or rewriting its category would silently change what the
                // main screen filters show. The dialog marks favourites instead of offering chips.
                if (existing.isPrimary) {
                    AppLogger.log(
                        "CollectionRepository",
                        "Lieblingskarte ${existing.cardId} nicht als weitere Karte mutiert."
                    )
                    return@withTransaction false
                }
                dao.updateUserCard(
                    existing.copy(
                        quantity = existing.quantity + copies,
                        category = if (existing.category == CardCategory.NONE.name) category.name else existing.category
                    )
                )
                true
            } else {
                dao.insertUserCard(
                    UserCardEntityV2(
                        cardId = cardId,
                        pokemonId = pokemonId,
                        pokemonDexId = dexId,
                        language = resolvedLanguage,
                        quantity = copies,
                        isPrimary = false,
                        category = category.name,
                        addedAt = System.currentTimeMillis()
                    )
                )
                true
            }
        }
    }

    suspend fun addToWishlist(wish: WishlistEntity) =
        userDb.wishlistDao().insert(wish)

    suspend fun removeFromWishlist(cardId: String) =
        userDb.wishlistDao().delete(cardId)

    suspend fun executeCollectionImport(
        exportData: CollectionExportData,
        validCatalogCardIds: Set<String>,
        strategy: ExportMergeStrategy
    ): ImportResult {
        return CollectionExporter.executeImport(exportData, userDb, validCatalogCardIds, strategy)
    }
}
