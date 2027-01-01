package com.pokemontcg.sammlung.data.api

import com.google.gson.annotations.SerializedName
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * PokéAPI access for the Pokémon name list. (The former TCGdex Retrofit API and its
 * DTOs lived here too; they were dead code — the catalog comes from the offline
 * pipeline — and were removed. `PokeApi` must stay: `ApiService.pokeapi` uses it.)
 */
interface PokeApi {
    @GET("pokemon-species")
    suspend fun getPokemonList(
        @Query("limit") limit: Int = 1025,
        @Query("offset") offset: Int = 0
    ): PokemonListResponse
}

data class PokemonListResponse(
    @SerializedName("results") val results: List<PokemonResult>
)

data class PokemonResult(
    @SerializedName("name") val name: String,
    @SerializedName("url") val url: String
)
