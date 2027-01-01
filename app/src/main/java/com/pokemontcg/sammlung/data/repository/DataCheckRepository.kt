package com.pokemontcg.sammlung.data.repository

import com.pokemontcg.sammlung.R
import com.pokemontcg.sammlung.data.local.AppDatabase
import com.pokemontcg.sammlung.data.local.entities.SourceAuditEntity
import com.pokemontcg.sammlung.data.local.user.UserDatabase
import com.pokemontcg.sammlung.data.preferences.AppPreferencesRepository
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

data class SystemDataMetrics(
    val setsCount: Int,
    val totalCatalogCards: Int,
    val totalCards: Int,
    val pokemonCount: Int,
    val cardsWithoutImagesCount: Int,
    val cardsWithoutPriceCount: Int,
    val userCardsCount: Int,
    val uniqueUserCardsCount: Int,
    val wishlistCount: Int,
    val priceHistoryCount: Int,
    // Keep in sync with @Database(version = ...) in AppDatabase (22) / UserDatabase (3);
    // calculateMetrics() always sets both explicitly.
    val appDbVersion: Int = 22,
    val userDbVersion: Int = 3,
    val unassignedUserCardsCount: Int = 0,
    val appDbIntegrityOk: Boolean = true,
    val userDbIntegrityOk: Boolean = true,
    val checkedAt: Long = System.currentTimeMillis(),
    val cardsByLanguage: Map<String, Int> = emptyMap(),
    val lastUpdateAt: Long = 0L,
    val lastSourceCheckAt: Long = 0L,
    val catalogRequiresAppUpdate: Boolean = false,
    val catalogManifestSchemaVersion: Int = -1,
    val catalogInstalledVersion: String? = null
)

class DataCheckRepository(
    private val appDb: AppDatabase,
    private val userDb: UserDatabase,
    private val collectionRepository: CollectionRepository,
    private val preferencesRepository: AppPreferencesRepository,
    private val context: Context
) {

    suspend fun getSourceAudits(): List<SourceAuditEntity> = withContext(Dispatchers.IO) {
        appDb.sourceAuditDao().getSourceAuditsOnce()
    }

    suspend fun getLastDataCheckResult(): String? = preferencesRepository.lastDataCheckResultFlow.first()

    suspend fun calculateMetrics(): SystemDataMetrics = withContext(Dispatchers.IO) {
        // Aggregate in SQL instead of materialising the whole catalog: the full card table
        // is six figures of entities that diagnostics only ever counted.
        val sets = appDb.setDao().getSetCount()
        val pokemon = appDb.pokemonDao().getPokemonCount()
        val totalCards = appDb.cardDao().getCardCount()
        val catalogCards = totalCards
        val cardsWithoutImages = appDb.cardDao().countCardsWithoutImages()
        val cardsWithoutPrice = appDb.cardDao().countCardsWithoutPrice()
        val cardsByLanguage = DataCheckCalculations.countCardsByLanguageCounts(
            appDb.cardDao().getCardCountsByLanguage().associate { it.language to it.count },
            context.getString(R.string.diag_language_unknown)
        )
        val lastUpdateAt = appDb.lastUpdateDao().getLastUpdate()?.lastUpdateTimestamp ?: 0L
        val lastSourceCheckAt = appDb.sourceAuditDao().getSourceAuditsOnce().maxOfOrNull { it.checkedAt } ?: 0L
        val catalogRequiresAppUpdate = preferencesRepository.catalogRequiresAppUpdateFlow.first()
        val catalogManifestSchemaVersion = preferencesRepository.catalogManifestSchemaVersionFlow.first()
        val catalogInstalledVersion = preferencesRepository.catalogInstalledVersionFlow.first()

        val userCards = collectionRepository.getAllUserCardsOnce()
        val userCardsCount = userCards.sumOf { it.quantity }
        val uniqueUserCardsCount = userCards.size
        val wishlistCount = userDb.wishlistDao().getWishlistOnce().size
        val priceHistoryCount = userDb.priceHistoryDao().getAllHistoryOnce().size

        val validCardIds = appDb.cardDao().getAllCardIdsOnly().toSet()
        val unassignedCount = DataCheckCalculations.countUnassigned(userCards.map { it.cardId }, validCardIds)

        SystemDataMetrics(
            setsCount = sets,
            totalCatalogCards = catalogCards,
            totalCards = totalCards,
            pokemonCount = pokemon,
            cardsWithoutImagesCount = cardsWithoutImages,
            cardsWithoutPriceCount = cardsWithoutPrice,
            userCardsCount = userCardsCount,
            uniqueUserCardsCount = uniqueUserCardsCount,
            wishlistCount = wishlistCount,
            priceHistoryCount = priceHistoryCount,
            appDbVersion = 22,
            userDbVersion = 3,
            unassignedUserCardsCount = unassignedCount,
            cardsByLanguage = cardsByLanguage,
            lastUpdateAt = lastUpdateAt,
            lastSourceCheckAt = lastSourceCheckAt,
            catalogRequiresAppUpdate = catalogRequiresAppUpdate,
            catalogManifestSchemaVersion = catalogManifestSchemaVersion,
            catalogInstalledVersion = catalogInstalledVersion
        )
    }

    suspend fun runIntegrityCheck(): Pair<Boolean, Boolean> = withContext(Dispatchers.IO) {
        var appDbOk = false
        var userDbOk = false

        try {
            appDb.openHelper.writableDatabase.query("PRAGMA integrity_check").use { cursor ->
                if (cursor.moveToFirst()) {
                    val result = cursor.getString(0)
                    appDbOk = result.equals("ok", ignoreCase = true)
                }
            }
        } catch (_: Exception) {}

        try {
            userDb.openHelper.writableDatabase.query("PRAGMA integrity_check").use { cursor ->
                if (cursor.moveToFirst()) {
                    val result = cursor.getString(0)
                    userDbOk = result.equals("ok", ignoreCase = true)
                }
            }
        } catch (_: Exception) {}

        val timestamp = System.currentTimeMillis()
        val currentMetrics = calculateMetrics()
        val persisted = listOf(
            "checkedAt=$timestamp",
            "appDbIntegrityOk=$appDbOk",
            "userDbIntegrityOk=$userDbOk",
            "unassignedUserCardsCount=${currentMetrics.unassignedUserCardsCount}"
        ).joinToString(";")
        preferencesRepository.setLastDataCheckResult(persisted)
        Pair(appDbOk, userDbOk)
    }
}
