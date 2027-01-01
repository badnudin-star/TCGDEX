package com.pokemontcg.sammlung.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.pokemontcg.sammlung.BuildConfig
import com.pokemontcg.sammlung.R
import com.pokemontcg.sammlung.data.api.ApiService
import com.pokemontcg.sammlung.data.importer.CatalogImporter
import com.pokemontcg.sammlung.data.importer.CatalogImportResult
import com.pokemontcg.sammlung.data.local.AppDatabase
import com.pokemontcg.sammlung.data.local.entities.PokemonEntity
import com.pokemontcg.sammlung.data.local.entities.PokemonNameEntity
import com.pokemontcg.sammlung.data.model.SyncStage
import com.pokemontcg.sammlung.worker.ResumableCatalogWorker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class SyncRepository(
    private val db: AppDatabase,
    private val context: Context
) {

    private val workManager by lazy { WorkManager.getInstance(context.applicationContext) }
    private val catalogImporter = CatalogImporter(context, db)

    fun hasNetworkConnection(): Boolean {
        return try {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(network) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    fun startResumableCatalogSync() {
        // A manual sync must always re-check the remote manifest: a previous run whose
        // snapshot unit was blocked (e.g. schema mismatch) would otherwise be resumed
        // with that unit skipped for up to 24h.
        val request = OneTimeWorkRequestBuilder<ResumableCatalogWorker>()
            .addTag(ResumableCatalogWorker.SYNC_TAG)
            .setInputData(workDataOf(ResumableCatalogWorker.KEY_FORCE_NEW_RUN to true))
            .build()
        // Continuations used to live under their own unique name (older app versions);
        // cancel a possible leftover so it cannot import in parallel to this manual run.
        // REPLACE on UNIQUE_WORK_NAME already supersedes continuations enqueued by this
        // version (they share the name now).
        workManager.cancelUniqueWork(ResumableCatalogWorker.CONTINUATION_WORK_NAME)
        workManager.enqueueUniqueWork(
            ResumableCatalogWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    /**
     * All catalog sync requests (manual, periodic and continuation) share one tag so the
     * UI can observe the complete chain across the 8-minute work slices.
     */
    fun observeSyncWork(): Flow<List<WorkInfo>> =
        workManager.getWorkInfosByTagFlow(ResumableCatalogWorker.SYNC_TAG)

    suspend fun importStartCatalogIfNeeded(): CatalogImportResult {
        // Never replace an existing local catalog with the potentially older bundled snapshot.
        val hasSets = db.setDao().getAllSets().first().isNotEmpty()
        val hasCards = db.cardDao().getAllCardsOnce().isNotEmpty()
        if (hasSets && hasCards) return CatalogImportResult.AlreadyUpToDate
        val result = catalogImporter.importFromAsset("start_catalog.sqlite")
        // A build without a bundled starter catalog simply relies on the online catalog.
        // This is expected and must not fail the unit: a FAILED checkpoint here kept the
        // run from ever reaching "all DONE", which pinned the snapshot skip for 24h.
        if (result is CatalogImportResult.Error && result.message == "Asset not found") {
            com.pokemontcg.sammlung.util.AppLogger.log(
                "SyncRepository",
                "Kein Start-Katalog-Asset gebündelt – warte auf den Online-Katalog."
            )
            return CatalogImportResult.AlreadyUpToDate
        }
        return result
    }

    suspend fun ensurePokemonNamesLoaded(
        hasNetwork: () -> Boolean = { hasNetworkConnection() },
        loadPokemon: suspend () -> List<PokemonEntity> = { fetchPokemonList() }
    ): Boolean {
        if (db.pokemonDao().getPokemonCount() > 0) return true
        if (!hasNetwork()) return false
        return try {
            val pokemonList = loadPokemon()
            if (pokemonList.isNotEmpty()) {
                db.pokemonDao().insertAllIfAbsent(pokemonList)
                val names = pokemonList.map {
                    PokemonNameEntity(language = "en", name = it.name, dexId = it.dexId)
                }
                db.pokemonNameDao().insertAllIfAbsent(names)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun fetchPokemonList(): List<PokemonEntity> {
        val response = ApiService.pokeapi.getPokemonList()
        return response.results.mapIndexed { index, item ->
            val dexId = index + 1
            PokemonEntity(
                id = dexId.toString(),
                dexId = dexId,
                number = "%03d".format(dexId),
                name = item.name.replaceFirstChar { it.uppercase() },
                searchName = item.name.lowercase(),
                imageUrl = "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/$dexId.png",
                primaryCardImageUrl = null
            )
        }
    }

    suspend fun importRemoteCatalog(
        protectedCardIds: Set<String> = emptySet(),
        protectedPokemonIds: Set<String> = emptySet(),
        onProgress: suspend (
            stage: SyncStage,
            message: String,
            percent: Int,
            downloadedBytes: Long?,
            totalBytes: Long?
        ) -> Unit,
        shouldStop: suspend () -> Boolean = { false }
    ): Boolean {
        val manifestUrl = BuildConfig.CATALOG_MANIFEST_URL
        if (manifestUrl.isBlank()) {
            com.pokemontcg.sammlung.util.AppLogger.log(
                "SyncRepository", "kein Katalog-Manifest konfiguriert"
            )
            onProgress(
                SyncStage.CHECKING,
                context.getString(R.string.ui_sync_catalog_manifest_disabled),
                100,
                null,
                null
            )
            return true
        }

        onProgress(
            SyncStage.CHECKING,
            context.getString(R.string.ui_sync_catalog_checking),
            0,
            null,
            null
        )
        return when (
            val result = catalogImporter.importRemote(
                manifestUrl,
                protectedCardIds,
                protectedPokemonIds,
                onStage = { stage ->
                    onProgress(
                        stage,
                        context.getString(catalogStageMessageRes(stage)),
                        if (stage == SyncStage.DOWNLOADING) 0 else 100,
                        null,
                        null
                    )
                },
                onDownloadProgress = { downloadedBytes, totalBytes ->
                    val percent = if (totalBytes > 0L) {
                        ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
                    } else {
                        0
                    }
                    onProgress(
                        SyncStage.DOWNLOADING,
                        context.getString(R.string.ui_sync_catalog_downloading),
                        percent,
                        downloadedBytes,
                        totalBytes
                    )
                },
                shouldStop = shouldStop
            )
        ) {
            is CatalogImportResult.Success -> {
                onProgress(
                    SyncStage.IMPORTING,
                    context.getString(R.string.ui_sync_catalog_updated),
                    100,
                    null,
                    null
                )
                true
            }
            CatalogImportResult.AlreadyUpToDate -> {
                onProgress(
                    SyncStage.CHECKING,
                    context.getString(R.string.ui_sync_catalog_current),
                    100,
                    null,
                    null
                )
                true
            }
            is CatalogImportResult.RequiresAppUpdate -> {
                onProgress(
                    SyncStage.CHECKING,
                    context.getString(R.string.ui_sync_catalog_requires_app_update),
                    100,
                    null,
                    null
                )
                com.pokemontcg.sammlung.util.AppLogger.log(
                    "SyncRepository",
                    "Katalog-Update benötigt App-Update (Schema ${result.remoteSchemaVersion} != ${result.appSchemaVersion})"
                )
                // NOT a success: a DONE checkpoint here made every later sync in this run
                // skip the snapshot unit for up to 24h, so the catalog was never
                // re-downloaded once the server side caught up. Marking the unit failed
                // keeps it in the retry loop while the remaining units still run; the
                // diagnostics surface keeps showing the "app update required" state.
                false
            }
            CatalogImportResult.Deferred -> {
                com.pokemontcg.sammlung.util.AppLogger.log(
                    "SyncRepository",
                    "Katalog-Download für den Folgelauf zurückgestellt (Zeitscheibe/Stopp)"
                )
                false
            }
            is CatalogImportResult.Error -> {
                com.pokemontcg.sammlung.util.AppLogger.log(
                    "SyncRepository", "Katalog-Update fehlgeschlagen: ${result.message}"
                )
                false
            }
        }
    }

    private fun catalogStageMessageRes(stage: SyncStage): Int = when (stage) {
        SyncStage.CHECKING -> R.string.ui_sync_catalog_checking
        SyncStage.DOWNLOADING -> R.string.ui_sync_catalog_downloading
        SyncStage.VERIFYING -> R.string.ui_sync_catalog_verifying
        SyncStage.IMPORTING -> R.string.ui_sync_catalog_importing
        SyncStage.START_CATALOG -> R.string.ui_sync_unit_catalog
        SyncStage.NAMES -> R.string.ui_sync_unit_names
        SyncStage.PRICES -> R.string.ui_sync_unit_prices
    }

    suspend fun getLastUpdateTimestamp(): Long {
        return db.lastUpdateDao().getLastUpdate()?.lastUpdateTimestamp ?: 0L
    }
}
