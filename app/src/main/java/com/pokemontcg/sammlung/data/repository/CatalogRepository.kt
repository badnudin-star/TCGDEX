package com.pokemontcg.sammlung.data.repository

import com.pokemontcg.sammlung.data.local.AppDatabase
import com.pokemontcg.sammlung.data.local.dao.CardSearchRow
import com.pokemontcg.sammlung.data.local.dao.SetIdName
import com.pokemontcg.sammlung.data.local.dao.SetLanguageRow
import com.pokemontcg.sammlung.data.local.entities.CardEntity
import com.pokemontcg.sammlung.data.local.entities.PokemonEntity
import com.pokemontcg.sammlung.data.local.entities.PokemonNameEntity
import com.pokemontcg.sammlung.data.local.entities.SetEntity
import com.pokemontcg.sammlung.data.local.entities.SourceAuditEntity
import androidx.sqlite.db.SimpleSQLiteQuery
import com.pokemontcg.sammlung.data.model.batchCardIds
import com.pokemontcg.sammlung.data.model.maxCatalogCountBySet
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import com.pokemontcg.sammlung.ui.cards.ImageHash
import com.pokemontcg.sammlung.ui.cards.extractOcrSearchTokens
import com.pokemontcg.sammlung.ui.cards.foldOcrAccents
import com.pokemontcg.sammlung.ui.cards.splitPrefixedNumber
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class CatalogRepository(private val db: AppDatabase) {

    fun getAllPokemon(): Flow<List<PokemonEntity>> = db.pokemonDao().getAllPokemon()

    fun observePokemonCount(): Flow<Int> = db.pokemonDao().observePokemonCount()

    fun observeCardCount(): Flow<Int> = db.cardDao().observeCardCount()

    fun observeSetCount(): Flow<Int> = db.setDao().observeSetCount()

    fun getAllPokemonNames(): Flow<List<PokemonNameEntity>> = db.pokemonNameDao().getAllPokemonNames()

    fun getAvailablePokemonNameLanguages(): Flow<List<String>> =
        db.pokemonNameDao().getAvailableLanguages()

    fun getAllSets(): Flow<List<SetEntity>> = db.setDao().getAllSets()

    fun getCardsByPokemon(pokedexNumber: Int): Flow<List<CardEntity>> =
        db.cardDao().getCardsByPokemon(pokedexNumber)

    fun getCardsByPokemonAndSet(pokedexNumber: Int, setId: String): Flow<List<CardEntity>> =
        db.cardDao().getCardsByPokemonAndSet(pokedexNumber, setId)

    fun getSetsForPokemon(pokedexNumber: Int): Flow<List<SetIdName>> =
        db.cardDao().getSetsForPokemon(pokedexNumber)

    suspend fun getCardById(cardId: String): CardEntity? =
        db.cardDao().getCardById(cardId)

    suspend fun getCardsByNumber(number: String): List<CardEntity> {
        val normalized = number.filterNot { it.isWhitespace() }.uppercase()
        val parts = normalized.split('/', limit = 2)
        val localNumber = if (parts.size == 2) parts[0].toIntOrNull() else null
        val denominator = if (parts.size == 2) parts[1].toIntOrNull() else null
        // Asian promo prints ("SV-P 001"): the catalog stores the prefix as set id and the
        // plain digits as the card number, so the query also matches set id + number.
        val split = splitPrefixedNumber(normalized)
        return db.cardDao().getCardsByNumber(
            normalizedNumber = normalized,
            localNumber = localNumber,
            denominator = denominator,
            setIdPrefix = split?.first,
            plainNumber = split?.second,
            plainNumberInt = split?.second?.toIntOrNull()
        )
    }

    /** Searches a small, bounded set of OCR name/set clues when no card number was readable. */
    suspend fun getCardsByOcrText(rawText: String): List<CardEntity> {
        val tokens = extractOcrSearchTokens(rawText)
        if (tokens.isEmpty()) return emptyList()
        val dao = db.cardDao()
        val byId = LinkedHashMap<String, CardEntity>()
        for (token in tokens) {
            var found = dao.getCardsByNameFragment(token)
            if (found.isEmpty()) {
                // OCR often drops diacritics ("EVOLI" instead of "ÉVOLI"); French, Spanish
                // and Portuguese card names carry them, so retry against folded columns.
                found = dao.getCardsByNameFragmentAccentFolded(foldOcrAccents(token))
            }
            for (card in found) {
                byId.putIfAbsent(card.id, card)
                if (byId.size >= 60) break
            }
            if (byId.size >= 60) break
        }
        return byId.values.take(60)
    }

    suspend fun getPokemonByDexId(dexId: Int): PokemonEntity? =
        db.pokemonDao().getPokemonByDexId(dexId)

    fun observePokemonByDexId(dexId: Int): Flow<PokemonEntity?> =
        db.pokemonDao().observePokemonByDexId(dexId)

    suspend fun getDexIdsForCard(cardId: String): List<Int> =
        db.cardPokemonDao().getDexIdsForCard(cardId)

    suspend fun findDexIdByName(language: String, name: String): Int? =
        db.pokemonNameDao().findDexIdByName(language, name)

    suspend fun findDexIdByNameCaseInsensitive(name: String): Int? =
        db.pokemonNameDao().findDexIdByNameCaseInsensitive(name)

    suspend fun getAllPokemonNamesOnce(): List<PokemonNameEntity> {
        return try {
            db.pokemonNameDao().getAllPokemonNames().first()
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun getCardsByIds(cardIds: List<String>): List<CardEntity> =
        if (cardIds.isEmpty()) emptyList() else db.cardDao().getCardsByIds(cardIds)

    suspend fun getCardsByIdsBatched(cardIds: List<String>, batchSize: Int = 500): List<CardEntity> =
        batchCardIds(cardIds, batchSize).flatMap { batch -> db.cardDao().getCardsByIds(batch) }

    /**
     * Cards per set for ONE language (the largest single-language count): progress and the
     * "catalog incomplete" flag compare against a set's printed total, which is defined
     * per language — the old all-languages sum made that flag almost never fire.
     */
    suspend fun getCardCountsBySet(): Map<String, Int> =
        maxCatalogCountBySet(
            db.cardDao().getCardCountsBySetAndLanguage().map { it.setId to it.count }
        )

    /** All cards of one set ordered by card number, as a flow for the set detail screen. */
    fun getCardsForSet(setId: String): Flow<List<CardEntity>> = db.cardDao().getCardsForSet(setId)

    /** Distinct languages per set id, so the set list can show which languages a set exists in. */
    fun getLanguagesBySet(): Flow<Map<String, List<String>>> =
        db.cardDao().getLanguagesBySet()
            .map { rows ->
                rows.groupBy({ it.setId }, { it.language })
                    .mapValues { (_, languages) -> languages.distinct().sorted() }
            }

    suspend fun getAllCardIds(): Set<String> =
        db.cardDao().getAllCardIdsOnly().toSet()

    fun getSourceAudits(): Flow<List<SourceAuditEntity>> =
        db.sourceAuditDao().getAllSourceAudits()

    /** Every rarity in the catalog, used by the wishlist search filter. */
    fun getAllRarities(): Flow<List<String>> = db.cardDao().getAllRarities()

    /**
     * Searches the catalog by text, rarity (multi-select) and price ceiling. Results are already
     * ordered by National Pokédex id so they can be grouped per Pokémon like the main screen.
     */
    fun searchCatalogCards(
        query: String,
        rarities: Set<String>,
        maxPrice: Double?,
        limit: Int = CATALOG_SEARCH_LIMIT
    ): Flow<List<CardSearchRow>> {
        val trimmed = query.trim()
        val effectiveRarities = rarities.filter { it.isNotBlank() }
        val effectiveMaxPrice = maxPrice?.takeIf { it.isFinite() && it > 0.0 }
        // Empty query: keep legacy LIKE path (no FTS syntax to sanitize).
        if (trimmed.isEmpty()) {
            return db.cardDao().searchCatalogCardIds(
                query = "",
                rarities = effectiveRarities.ifEmpty { listOf(RARITY_FILTER_PLACEHOLDER) },
                hasRarityFilter = effectiveRarities.isNotEmpty(),
                maxPrice = effectiveMaxPrice,
                limit = limit
            )
        }
        val ftsQuery = buildFtsCatalogQuery(
            query = trimmed,
            rarities = effectiveRarities,
            maxPrice = effectiveMaxPrice,
            limit = limit
        )
        // In-memory test DBs (Room.inMemoryDatabaseBuilder) don't have the manual
        // cards_fts virtual table; catch the SQLiteException and fall back to LIKE.
        return db.cardDao().searchCatalogCardIdsFts(ftsQuery).catch { e ->
            if (e.message?.contains("no such table") == true || e.message?.contains("cards_fts") == true) {
                emitAll(
                    db.cardDao().searchCatalogCardIds(
                        query = trimmed,
                        rarities = effectiveRarities.ifEmpty { listOf(RARITY_FILTER_PLACEHOLDER) },
                        hasRarityFilter = effectiveRarities.isNotEmpty(),
                        maxPrice = effectiveMaxPrice,
                        limit = limit
                    )
                )
            } else throw e
        }
    }

    private fun sanitizeFtsQuery(raw: String): String {
        if (raw.isBlank()) return ""
        // Keep Unicode letters/digits; replace everything else with space to avoid FTS syntax errors
        // (quotes, hyphens, slashes, ampersands etc. break MATCH).
        val cleaned = raw.replace(Regex("[^\\p{L}0-9]+"), " ").trim()
        if (cleaned.isEmpty()) return ""
        val tokens = cleaned.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return ""
        // Prefix search on every token ("charizard 4*" -> charizard* AND 4*) so partial
        // typing on any word still matches (e.g. "chariz" -> chariz*).
        return tokens.joinToString(" ") { "$it*" }
    }

    private fun buildFtsCatalogQuery(
        query: String,
        rarities: List<String>,
        maxPrice: Double?,
        limit: Int
    ): SimpleSQLiteQuery {
        val tokens = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        // Fallback: empty after split (only whitespace/punct) -> use old whole-query logic
        val useTokens = tokens.isNotEmpty() && tokens.size > 1
        val sql = StringBuilder()
        sql.append("SELECT c.id AS cardId, MIN(cp.dexId) AS dexId FROM cards c ")
        sql.append("LEFT JOIN card_pokemon cp ON c.id = cp.cardId WHERE ")
        val args = mutableListOf<Any?>()
        if (rarities.isNotEmpty()) {
            sql.append("c.rarity IN (")
            sql.append(rarities.joinToString(",") { "?" })
            sql.append(") AND ")
            args.addAll(rarities)
        }
        if (maxPrice != null) {
            sql.append("c.marketPrice IS NOT NULL AND c.marketPrice <= ? AND ")
            args.add(maxPrice)
        }
        if (useTokens) {
            // Per-token search: each token must appear in at least one searchable column
            // (FTS for name/set/abbreviation OR LIKE for number/setId/abbreviation).
            // This makes "ME06 001/071" work: "ME06" matches setAbbreviation, "001" matches number.
            tokens.forEachIndexed { idx, token ->
                val ftsToken = sanitizeFtsQuery(token)
                if (ftsToken.isNotEmpty()) {
                    sql.append("(c.rowid IN (SELECT docid FROM cards_fts WHERE cards_fts MATCH ?) OR LOWER(c.number) LIKE '%' || LOWER(?) || '%' OR LOWER(COALESCE(c.setAbbreviation,'')) LIKE '%' || LOWER(?) || '%' OR LOWER(c.setId) LIKE '%' || LOWER(?) || '%')")
                    args.add(ftsToken)
                    args.add(token)
                    args.add(token)
                    args.add(token)
                } else {
                    sql.append("(LOWER(c.number) LIKE '%' || LOWER(?) || '%' OR LOWER(COALESCE(c.setAbbreviation,'')) LIKE '%' || LOWER(?) || '%' OR LOWER(c.setId) LIKE '%' || LOWER(?) || '%')")
                    args.add(token)
                    args.add(token)
                    args.add(token)
                }
                if (idx < tokens.lastIndex) sql.append(" AND ")
                else sql.append(" ")
            }
        } else {
            val ftsQuery = sanitizeFtsQuery(query)
            if (ftsQuery.isNotEmpty()) {
                sql.append("(c.rowid IN (SELECT docid FROM cards_fts WHERE cards_fts MATCH ?) OR LOWER(c.number) LIKE '%' || LOWER(?) || '%' OR LOWER(COALESCE(c.setAbbreviation,'')) LIKE '%' || LOWER(?) || '%' OR LOWER(c.setId) LIKE '%' || LOWER(?) || '%') ")
                args.add(ftsQuery)
                args.add(query)
                args.add(query)
                args.add(query)
            } else {
                sql.append("(LOWER(c.number) LIKE '%' || LOWER(?) || '%' OR LOWER(COALESCE(c.setAbbreviation,'')) LIKE '%' || LOWER(?) || '%' OR LOWER(c.setId) LIKE '%' || LOWER(?) || '%') ")
                args.add(query)
                args.add(query)
                args.add(query)
            }
        }
        sql.append("GROUP BY c.id ")
        sql.append("ORDER BY CASE WHEN MIN(cp.dexId) IS NULL THEN 1 ELSE 0 END, MIN(cp.dexId) ASC, ")
        sql.append("COALESCE(c.setReleaseDate, '') DESC, c.setName COLLATE NOCASE ASC, ")
        sql.append("CASE WHEN c.sortNumber = 0 THEN 9999 ELSE c.sortNumber END ASC, c.number COLLATE NOCASE ASC ")
        sql.append("LIMIT ?")
        args.add(limit)
        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    // ---- Image-hash fallback (Variante 1) ----

    /**
     * Finds cards whose `imageHash` is within [maxDistance] bits of [queryHash].
     * Pure in-Kotlin scan: loads only id+hash rows, computes hamming distance,
     * returns full entities for the closest candidates.
     * Null/invalid hashes yield empty result without DB hit.
     */
    suspend fun findCardsByImageHash(
        queryHash: String?,
        maxDistance: Int = ImageHash.DEFAULT_MAX_DISTANCE,
        limit: Int = 10
    ): List<CardEntity> {
        if (!ImageHash.isValidHash(queryHash)) return emptyList()
        val normalizedQuery = queryHash!!.lowercase()
        val rows = db.cardDao().getAllImageHashRows()
        if (rows.isEmpty()) return emptyList()
        val scored = rows.mapNotNull { row ->
            val dist = ImageHash.hammingDistance(normalizedQuery, row.imageHash.lowercase())
            if (dist <= maxDistance) row.id to dist else null
        }.sortedBy { it.second }
            .take(limit)
            .map { it.first }
        if (scored.isEmpty()) return emptyList()
        val byId = db.cardDao().getCardsByIds(scored).associateBy { it.id }
        // Preserve distance order.
        return scored.mapNotNull { byId[it] }
    }

    suspend fun findCardsByImageHashExact(hash: String?, limit: Int = 10): List<CardEntity> {
        if (!ImageHash.isValidHash(hash)) return emptyList()
        return db.cardDao().getCardsByImageHashExact(hash!!.lowercase(), limit)
    }

    suspend fun getCardsWithImageHashCount(): Int =
        db.cardDao().getAllImageHashRows().size

    private companion object {
        const val CATALOG_SEARCH_LIMIT = 400
        const val RARITY_FILTER_PLACEHOLDER = ""
    }
}
