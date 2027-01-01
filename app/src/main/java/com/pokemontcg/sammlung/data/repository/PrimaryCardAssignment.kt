package com.pokemontcg.sammlung.data.repository

import com.pokemontcg.sammlung.data.local.user.CardCategory
import com.pokemontcg.sammlung.data.local.user.UserCardEntityV2

/**
 * Decides how "make this card the favourite" is applied to the local collection.
 *
 * `user_cards` uses an auto-generated row id and has no unique key on
 * `(cardId, language)`, so inserting a second row for a card that is already owned
 * would duplicate the collection entry, reset its quantity to 1 and lose its notes.
 * Therefore an already owned card is updated in place and keeps its details.
 */
/**
 * `category` is null when the caller does not re-classify the card; an already stored category
 * then survives the assignment instead of being reset to NONE.
 */
internal fun planPrimaryCardAssignment(
    cardId: String,
    language: String,
    pokemonDexId: Int,
    pokemonId: String,
    existingCard: UserCardEntityV2?,
    now: Long,
    category: CardCategory? = null,
    quantity: Int = 1
): UserCardEntityV2 = if (existingCard != null) {
    // One of the copies represented by `quantity` is the row being promoted, so only the
    // remaining copies are genuinely new. With the default quantity of 1 the stored
    // quantity is preserved exactly (the long-standing single-scan behaviour).
    val additionalCopies = (quantity - 1).coerceAtLeast(0)
    existingCard.copy(
        pokemonDexId = if (pokemonDexId > 0) pokemonDexId else existingCard.pokemonDexId,
        pokemonId = if (pokemonId.isNotBlank()) pokemonId else existingCard.pokemonId,
        quantity = existingCard.quantity + additionalCopies,
        category = category?.name ?: existingCard.category,
        isPrimary = true
    )
} else {
    UserCardEntityV2(
        cardId = cardId,
        pokemonId = pokemonId,
        pokemonDexId = pokemonDexId,
        language = language,
        quantity = quantity.coerceAtLeast(1),
        category = (category ?: CardCategory.NONE).name,
        isPrimary = true,
        addedAt = now
    )
}

/** How an assignment must be persisted: a new row or an update of an existing row. */
internal sealed interface PrimaryCardPersistence {
    data class Insert(val card: UserCardEntityV2) : PrimaryCardPersistence
    data class Update(val card: UserCardEntityV2) : PrimaryCardPersistence
}

internal fun primaryCardPersistence(
    existingCard: UserCardEntityV2?,
    resolvedCard: UserCardEntityV2
): PrimaryCardPersistence = when {
    existingCard == null -> PrimaryCardPersistence.Insert(resolvedCard)
    resolvedCard.id > 0L -> PrimaryCardPersistence.Update(resolvedCard)
    else -> PrimaryCardPersistence.Update(resolvedCard.copy(id = existingCard.id))
}
