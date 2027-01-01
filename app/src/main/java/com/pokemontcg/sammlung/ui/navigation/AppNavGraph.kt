package com.pokemontcg.sammlung.ui.navigation

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.pokemontcg.sammlung.R
import com.pokemontcg.sammlung.TCGApp
import com.pokemontcg.sammlung.data.local.entities.CardEntity
import com.pokemontcg.sammlung.data.local.entities.PokemonEntity
import com.pokemontcg.sammlung.data.local.user.CardCategory
import com.pokemontcg.sammlung.di.AppContainer
import com.pokemontcg.sammlung.ui.about.AboutAndSourcesDialog
import com.pokemontcg.sammlung.ui.cards.BatchScanItem
import com.pokemontcg.sammlung.ui.cards.CardCategoryDialog
import com.pokemontcg.sammlung.ui.cards.CardMatchCandidate
import com.pokemontcg.sammlung.ui.cards.CardScannerScreen
import com.pokemontcg.sammlung.ui.cards.adjustBatchItemCount
import com.pokemontcg.sammlung.ui.cards.isCurrentScannerRequest
import com.pokemontcg.sammlung.ui.cards.mergeBatchScanItem
import com.pokemontcg.sammlung.ui.cards.rankCardMatches
import com.pokemontcg.sammlung.ui.cards.resolveDexIdsForScanner
import com.pokemontcg.sammlung.ui.cards.resolveScannerMatchesWithImageFallback
import com.pokemontcg.sammlung.ui.cards.totalBatchCards
import com.pokemontcg.sammlung.ui.catalog.CatalogManagerScreen
import com.pokemontcg.sammlung.ui.detail.PokemonDetailScreen
import com.pokemontcg.sammlung.ui.detail.PokemonDetailViewModel
import com.pokemontcg.sammlung.ui.diagnostics.DiagnosticsScreen
import com.pokemontcg.sammlung.ui.main.MainScreen
import com.pokemontcg.sammlung.ui.main.MainViewModel
import com.pokemontcg.sammlung.ui.sets.SetDetailScreen
import com.pokemontcg.sammlung.ui.sets.SetDetailViewModel
import com.pokemontcg.sammlung.ui.sets.SetProgressViewModel
import com.pokemontcg.sammlung.ui.sets.setLabelWithAbbreviation
import com.pokemontcg.sammlung.ui.settings.SettingsScreen
import com.pokemontcg.sammlung.ui.settings.SettingsViewModel
import com.pokemontcg.sammlung.ui.wishlist.WishlistScreen
import com.pokemontcg.sammlung.ui.wishlist.WishlistViewModel
import com.pokemontcg.sammlung.worker.UpdateScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object AppDestinations {
    const val MAIN = "main"
    const val POKEMON_DETAIL = "pokemon/{dexId}"
    const val SETTINGS = "settings"
    const val CATALOG_MANAGER = "catalog-manager"
    const val DIAGNOSE = "diagnose"
    const val WISHLIST = "wishlist"
    const val SCANNER = "scanner"
    const val SET_DETAIL = "set/{setId}"

    fun pokemonDetail(dexId: Int) = "pokemon/$dexId"
    fun setDetail(setId: String) = "set/$setId"
}

@Composable
fun AppNavGraph(
    navController: NavHostController,
    container: AppContainer,
    applicationContext: android.content.Context
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var showAboutDialog by rememberSaveable { mutableStateOf(false) }
    var scannedCardMatches by remember { mutableStateOf<List<CardEntity>>(emptyList()) }
    var showScanResults by remember { mutableStateOf(false) }
    var selectedScannedCard by remember { mutableStateOf<CardEntity?>(null) }
    var scanLookupFailed by remember { mutableStateOf(false) }
    var lastScanDetectedNumber by remember { mutableStateOf<String?>(null) }
    var lastScanRawText by remember { mutableStateOf<String?>(null) }
    var lastScanImageHash by remember { mutableStateOf<String?>(null) }
    var scannerBatchActive by rememberSaveable { mutableStateOf(false) }
    var scannerBatchItems by remember { mutableStateOf<List<BatchScanItem>>(emptyList()) }
    var showBatchResults by remember { mutableStateOf(false) }
    var pendingPrimarySwitch by remember { mutableStateOf<Triple<CardEntity, String, String>?>(null) }
    var pendingScannerCategory by remember { mutableStateOf<Pair<CardEntity, PokemonEntity>?>(null) }
    var pendingScannerIsPrimary by remember { mutableStateOf(false) }
    var pendingScannerCurrentPrimaryName by remember { mutableStateOf<String?>(null) }
    var pendingMultiPokemonCard by remember { mutableStateOf<CardEntity?>(null) }
    var pendingMultiPokemonOptions by remember { mutableStateOf<List<PokemonEntity>>(emptyList()) }
    var scannerRequestSequence by remember { mutableLongStateOf(0L) }
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStackEntry?.destination?.route

    LaunchedEffect(currentBackStackEntry?.id) {
        if (currentRoute != AppDestinations.SCANNER) {
            scannerRequestSequence += 1L
            scannedCardMatches = emptyList()
            showScanResults = false
            selectedScannedCard = null
            scanLookupFailed = false
            showBatchResults = false
            pendingPrimarySwitch = null
            pendingScannerCategory = null
            pendingMultiPokemonCard = null
            pendingMultiPokemonOptions = emptyList()
        }
    }

    val settingsViewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.Factory(container.preferencesRepository, container.catalogRepository, applicationContext)
    )
    val mainViewModel: MainViewModel = viewModel(
        factory = MainViewModel.Factory(container.catalogRepository, container.collectionRepository, container.priceRepository, container.syncRepository, container.preferencesRepository)
    )

    if (showAboutDialog) {
        AboutAndSourcesDialog(onDismiss = { showAboutDialog = false })
    }

    LaunchedEffect(Unit) {
        val wifi = container.preferencesRepository.wifiOnlyFlow.first()
        UpdateScheduler.schedulePeriodicSync(applicationContext, wifi)
    }

    NavHost(navController = navController, startDestination = AppDestinations.MAIN) {
        composable(AppDestinations.MAIN) {
            val setProgressViewModel: SetProgressViewModel = viewModel(
                factory = SetProgressViewModel.Factory(container.catalogRepository, container.collectionRepository)
            )
            MainScreen(
                viewModel = mainViewModel,
                onNavigateToPokemonDetail = { dexId -> navController.navigate(AppDestinations.pokemonDetail(dexId)) },
                onNavigateToSettings = { navController.navigate(AppDestinations.SETTINGS) },
                onNavigateToWishlist = { navController.navigate(AppDestinations.WISHLIST) },
                onNavigateToCatalogManager = { navController.navigate(AppDestinations.CATALOG_MANAGER) },
                onNavigateToScanner = { navController.navigate(AppDestinations.SCANNER) },
                onNavigateToSetDetail = { setId -> navController.navigate(AppDestinations.setDetail(setId)) },
                setProgressViewModel = setProgressViewModel
            )
        }
        composable(
            route = AppDestinations.POKEMON_DETAIL,
            arguments = listOf(navArgument("dexId") { type = NavType.IntType })
        ) {
            val pokemonDetailViewModel: PokemonDetailViewModel = viewModel(
                factory = PokemonDetailViewModel.Factory(container.catalogRepository, container.collectionRepository, container.priceRepository, container.preferencesRepository)
            )
            val pokemon by pokemonDetailViewModel.pokemon.collectAsState()
            val cards by pokemonDetailViewModel.cards.collectAsState()
            val mergedCards by pokemonDetailViewModel.mergedCards.collectAsState()
            val uCards by pokemonDetailViewModel.userCards.collectAsState()
            val wishlistCardIds by pokemonDetailViewModel.wishlistCardIds.collectAsState()
            val totalPrice by pokemonDetailViewModel.totalPrice.collectAsState()
            val detailPriceHistory by pokemonDetailViewModel.priceHistory.collectAsState()
            val showEnglishNames by pokemonDetailViewModel.showEnglishNames.collectAsState()
            if (pokemon != null) {
                PokemonDetailScreen(
                    pokemon = pokemon!!,
                    cards = cards,
                    mergedCards = mergedCards,
                    showEnglishNames = showEnglishNames,
                    userCards = uCards,
                    wishlistCardIds = wishlistCardIds,
                    totalPrice = totalPrice,
                    priceHistory = detailPriceHistory,
                    onBackClick = { navController.popBackStack() },
                    onSelectPrimary = { card, category -> pokemonDetailViewModel.setPrimaryCard(card, category) },
                    onRemovePrimary = { pokemonDetailViewModel.removePrimaryCard() },
                    onAddSecondary = { card, category -> pokemonDetailViewModel.addSecondaryCard(card, category) },
                    onRemoveSecondary = { rowId -> pokemonDetailViewModel.removeSecondaryCard(rowId) },
                    onToggleWishlist = { card -> pokemonDetailViewModel.toggleWishlist(card) },
                    onUpdateCardDetails = { rowId, quantity, condition, language, notes, category, grading ->
                        pokemonDetailViewModel.updateCardDetails(rowId, quantity, condition, language, notes, category, grading)
                    },
                    onClassificationChange = { category -> pokemonDetailViewModel.updatePrimaryCategory(category) }
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
        composable(AppDestinations.SETTINGS) {
            SettingsScreen(
                viewModel = settingsViewModel,
                collectionRepo = container.collectionRepository,
                catalogRepo = container.catalogRepository,
                onNavigateToDiagnostics = { navController.navigate(AppDestinations.DIAGNOSE) },
                onNavigateToCatalogManager = { navController.navigate(AppDestinations.CATALOG_MANAGER) },
                onTriggerSync = { mainViewModel.triggerSync() },
                onShowAbout = { showAboutDialog = true },
                onBackClick = { navController.popBackStack() }
            )
        }
        composable(AppDestinations.CATALOG_MANAGER) {
            val catalogManagerState by mainViewModel.catalogManagerState.collectAsState()
            CatalogManagerScreen(
                state = catalogManagerState,
                onUpdateClick = { mainViewModel.triggerSync() },
                onDismissError = { mainViewModel.dismissSyncError() },
                onBackClick = { navController.popBackStack() }
            )
        }
        composable(AppDestinations.DIAGNOSE) {
            DiagnosticsScreen(dataCheckRepository = container.dataCheckRepository, onBackClick = { navController.popBackStack() })
        }
        composable(AppDestinations.WISHLIST) {
            val wishlistViewModel: WishlistViewModel = viewModel(
                factory = WishlistViewModel.Factory(container.catalogRepository, container.collectionRepository, container.preferencesRepository)
            )
            WishlistScreen(viewModel = wishlistViewModel, onBackClick = { navController.popBackStack() })
        }
        composable(AppDestinations.SCANNER) {
            CardScannerScreen(
                onCardDetected = { detectedNumber, rawOcrText, imageHash ->
                    val scannerEntryId = navController.currentBackStackEntry?.id
                    scannerRequestSequence += 1L
                    val requestedSequence = scannerRequestSequence
                    showScanResults = false
                    selectedScannedCard = null
                    scope.launch {
                        val matches = runCatching {
                            resolveScannerMatchesWithImageFallback(
                                detectedNumber = detectedNumber,
                                rawOcrText = rawOcrText,
                                imageHash = imageHash,
                                lookupByNumber = container.catalogRepository::getCardsByNumber,
                                lookupByOcrText = container.catalogRepository::getCardsByOcrText,
                                lookupByImageHash = { hash -> container.catalogRepository.findCardsByImageHash(hash) }
                            )
                        }.getOrElse { emptyList() }
                        if (!isCurrentScannerRequest(
                                currentRoute = navController.currentDestination?.route,
                                currentEntryId = navController.currentBackStackEntry?.id,
                                requestedEntryId = scannerEntryId,
                                currentRequestSequence = scannerRequestSequence,
                                requestedRequestSequence = requestedSequence
                            )
                        ) return@launch
                        val rankedIds = rankCardMatches(
                            candidates = matches.map { card -> CardMatchCandidate(card.id, card.name, card.setName, card.number, card.language) },
                            detectedNumber = detectedNumber,
                            rawOcrText = rawOcrText
                        ).map { it.id }
                        val matchesById = matches.associateBy { it.id }
                        val rankedMatches = rankedIds.mapNotNull(matchesById::get)
                        if (scannerBatchActive) {
                            val topMatch = rankedMatches.firstOrNull()
                            if (topMatch == null) {
                                Toast.makeText(context, context.getString(R.string.ui_scanner_no_match), Toast.LENGTH_SHORT).show()
                            } else {
                                scannerBatchItems = mergeBatchScanItem(scannerBatchItems, topMatch)
                                Toast.makeText(context, context.getString(R.string.scanner_batch_added_toast, topMatch.name), Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            scannedCardMatches = rankedMatches
                            scanLookupFailed = matches.isEmpty()
                            lastScanDetectedNumber = detectedNumber
                            lastScanRawText = rawOcrText
                            lastScanImageHash = imageHash
                            showScanResults = true
                        }
                    }
                },
                onDismiss = { navController.popBackStack() },
                batchMode = scannerBatchActive,
                onBatchModeChange = { enabled ->
                    scannerBatchActive = enabled
                    if (!enabled) showBatchResults = false
                },
                batchCount = totalBatchCards(scannerBatchItems),
                lastBatchName = scannerBatchItems.lastOrNull()?.card?.name,
                onFinishBatch = { if (scannerBatchItems.isNotEmpty()) showBatchResults = true }
            )
        }
        composable(
            route = AppDestinations.SET_DETAIL,
            arguments = listOf(navArgument("setId") { type = NavType.StringType })
        ) { backStackEntry ->
            val setId = backStackEntry.arguments?.getString("setId").orEmpty()
            val setDetailViewModel: SetDetailViewModel = viewModel(
                factory = SetDetailViewModel.Factory(container.catalogRepository, container.collectionRepository, container.preferencesRepository, setId)
            )
            SetDetailScreen(viewModel = setDetailViewModel, onBackClick = { navController.popBackStack() })
        }
    }

    // --- Scanner dialogs (hoisted here so they survive NavHost recomposition) ---
    if (showScanResults) {
        AlertDialog(
            onDismissRequest = { showScanResults = false },
            title = { Text(stringResource(R.string.ui_scanner_matches_title), modifier = Modifier.semantics { heading() }) },
            text = {
                if (scanLookupFailed) {
                    androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.ui_scanner_no_match))
                        androidx.compose.material3.HorizontalDivider()
                        Text(
                            stringResource(R.string.ui_scanner_debug_info, lastScanDetectedNumber ?: "–", if (lastScanImageHash != null) "ja" else "nein"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        lastScanRawText?.takeIf { it.isNotBlank() }?.let { raw ->
                            Text(
                                stringResource(R.string.ui_scanner_debug_ocr, raw.take(180)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(stringResource(R.string.ui_scanner_debug_tip), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                } else {
                    androidx.compose.foundation.lazy.LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        items(scannedCardMatches, key = { it.id }) { card ->
                            androidx.compose.material3.TextButton(
                                onClick = { selectedScannedCard = card; showScanResults = false },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                androidx.compose.foundation.layout.Column {
                                    Text(card.name, style = MaterialTheme.typography.bodyLarge)
                                    Text(stringResource(R.string.ui_scanner_card_candidate, setLabelWithAbbreviation(card.setName, card.setAbbreviation), card.number, card.language.uppercase()), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { showScanResults = false }) { Text(stringResource(R.string.ui_close)) } }
        )
    }
    selectedScannedCard?.let { card ->
        AlertDialog(
            onDismissRequest = { selectedScannedCard = null },
            title = { Text(stringResource(R.string.ui_scanner_confirm_title), modifier = Modifier.semantics { heading() }) },
            text = { Text(stringResource(R.string.ui_scanner_confirm_text, card.name, setLabelWithAbbreviation(card.setName, card.setAbbreviation), card.number)) },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        val dexIds = resolveDexIdsForScanner(card, container.catalogRepository)
                        if (dexIds.isEmpty()) {
                            Toast.makeText(context, context.getString(R.string.ui_scanner_pokemon_missing), Toast.LENGTH_LONG).show()
                            selectedScannedCard = null
                            return@launch
                        }
                        if (dexIds.size > 1) {
                            val options = dexIds.mapNotNull { container.catalogRepository.getPokemonByDexId(it) }
                            if (options.isEmpty()) {
                                Toast.makeText(context, context.getString(R.string.ui_scanner_pokemon_missing), Toast.LENGTH_LONG).show()
                                selectedScannedCard = null
                            } else if (options.size == 1) {
                                val pokemon = options.first()
                                val userCards = container.collectionRepository.getAllUserCardsOnce()
                                val alreadyCollected = userCards.any { it.cardId == card.id && (it.pokemonId == pokemon.id || it.pokemonDexId == pokemon.dexId) }
                                if (alreadyCollected) {
                                    Toast.makeText(context, context.getString(R.string.ui_scanner_already_collected), Toast.LENGTH_LONG).show()
                                    selectedScannedCard = null
                                } else {
                                    val currentPrimary = userCards.firstOrNull { it.isPrimary && (it.pokemonId == pokemon.id || it.pokemonDexId == pokemon.dexId) }
                                    pendingScannerIsPrimary = currentPrimary == null
                                    pendingScannerCurrentPrimaryName = currentPrimary?.let { container.catalogRepository.getCardsByIds(listOf(it.cardId)).firstOrNull()?.name ?: it.cardId }
                                    pendingScannerCategory = card to pokemon
                                    selectedScannedCard = null
                                }
                            } else {
                                pendingMultiPokemonCard = card
                                pendingMultiPokemonOptions = options
                            }
                            return@launch
                        }
                        val pokemon = dexIds.singleOrNull()?.let { container.catalogRepository.getPokemonByDexId(it) }
                        if (pokemon == null) {
                            Toast.makeText(context, context.getString(R.string.ui_scanner_pokemon_missing), Toast.LENGTH_LONG).show()
                            selectedScannedCard = null
                        } else {
                            val userCards = container.collectionRepository.getAllUserCardsOnce()
                            val alreadyCollected = userCards.any { it.cardId == card.id && (it.pokemonId == pokemon.id || it.pokemonDexId == pokemon.dexId) }
                            if (alreadyCollected) {
                                Toast.makeText(context, context.getString(R.string.ui_scanner_already_collected), Toast.LENGTH_LONG).show()
                                selectedScannedCard = null
                            } else {
                                val currentPrimary = userCards.firstOrNull { it.isPrimary && (it.pokemonId == pokemon.id || it.pokemonDexId == pokemon.dexId) }
                                pendingScannerIsPrimary = currentPrimary == null
                                pendingScannerCurrentPrimaryName = currentPrimary?.let { container.catalogRepository.getCardsByIds(listOf(it.cardId)).firstOrNull()?.name ?: it.cardId }
                                pendingScannerCategory = card to pokemon
                                selectedScannedCard = null
                            }
                        }
                    }
                }) { Text(stringResource(R.string.ui_scanner_add_to_collection)) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { selectedScannedCard = null }) { Text(stringResource(R.string.ui_cancel)) } }
        )
    }
    if (showBatchResults) {
        AlertDialog(
            onDismissRequest = { showBatchResults = false },
            title = { Text(stringResource(R.string.ui_scanner_batch_title), modifier = Modifier.semantics { heading() }) },
            text = {
                androidx.compose.foundation.lazy.LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(scannerBatchItems, key = { it.card.id }) { item ->
                        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            androidx.compose.foundation.layout.Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.ui_scanner_batch_entry, item.card.name, item.count), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    stringResource(R.string.ui_scanner_card_candidate, setLabelWithAbbreviation(item.card.setName, item.card.setAbbreviation), item.card.number, item.card.language.uppercase()),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            val increaseDescription = stringResource(R.string.ui_scanner_batch_increase)
                            val decreaseDescription = stringResource(R.string.ui_scanner_batch_decrease)
                            androidx.compose.material3.TextButton(
                                onClick = { scannerBatchItems = adjustBatchItemCount(scannerBatchItems, item.card.id, -1) },
                                modifier = Modifier.semantics { contentDescription = decreaseDescription }
                            ) { Text("−", style = MaterialTheme.typography.titleLarge) }
                            androidx.compose.material3.TextButton(
                                onClick = { scannerBatchItems = adjustBatchItemCount(scannerBatchItems, item.card.id, +1) },
                                modifier = Modifier.semantics { contentDescription = increaseDescription }
                            ) { Text("+", style = MaterialTheme.typography.titleLarge) }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showBatchResults = false
                    scope.launch {
                        var added = 0
                        var skipped = 0
                        for (item in scannerBatchItems) {
                            val card = item.card
                            val dexIds = resolveDexIdsForScanner(card, container.catalogRepository)
                            val dexId = dexIds.firstOrNull()
                            val pokemon = dexId?.let { container.catalogRepository.getPokemonByDexId(it) }
                            val userCards = container.collectionRepository.getAllUserCardsOnce()
                            val alreadyCollected = pokemon != null && userCards.any { it.cardId == card.id && (it.pokemonId == pokemon.id || it.pokemonDexId == pokemon.dexId) }
                            if (pokemon == null || alreadyCollected) { skipped += item.count; continue }
                            val currentPrimary = userCards.firstOrNull { it.isPrimary && (it.pokemonId == pokemon.id || it.pokemonDexId == pokemon.dexId) }
                            // The scanned multiplicity must reach the database: storing a
                            // single copy while reporting item.count would silently lose
                            // copies (and make the summary toast lie).
                            val stored = if (currentPrimary == null) {
                                container.collectionRepository.setAsPrimaryCard(card, pokemon.id, null, quantity = item.count)
                                true
                            } else {
                                container.collectionRepository.addSecondaryCard(
                                    cardId = card.id,
                                    pokemonId = pokemon.id,
                                    category = CardCategory.NONE,
                                    language = card.language,
                                    quantity = item.count
                                )
                            }
                            if (stored) added += item.count else skipped += item.count
                        }
                        Toast.makeText(context, context.getString(R.string.ui_scanner_batch_added_summary, added, skipped), Toast.LENGTH_LONG).show()
                        scannerBatchItems = emptyList()
                    }
                }) { Text(stringResource(R.string.ui_scanner_batch_add_all)) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { showBatchResults = false }) { Text(stringResource(R.string.ui_close)) } }
        )
    }
    if (pendingMultiPokemonCard != null && pendingMultiPokemonOptions.isNotEmpty()) {
        val card = pendingMultiPokemonCard!!
        val options = pendingMultiPokemonOptions
        AlertDialog(
            onDismissRequest = { pendingMultiPokemonCard = null; pendingMultiPokemonOptions = emptyList(); selectedScannedCard = null },
            title = { Text(stringResource(R.string.ui_scanner_multi_pokemon_title), modifier = Modifier.semantics { heading() }) },
            text = {
                androidx.compose.foundation.lazy.LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(options, key = { it.id }) { pokemon ->
                        androidx.compose.material3.TextButton(
                            onClick = {
                                scope.launch {
                                    val userCards = container.collectionRepository.getAllUserCardsOnce()
                                    val alreadyCollected = userCards.any { it.cardId == card.id && (it.pokemonId == pokemon.id || it.pokemonDexId == pokemon.dexId) }
                                    if (alreadyCollected) {
                                        Toast.makeText(context, context.getString(R.string.ui_scanner_already_collected), Toast.LENGTH_LONG).show()
                                        pendingMultiPokemonCard = null; pendingMultiPokemonOptions = emptyList(); selectedScannedCard = null
                                    } else {
                                        val currentPrimary = userCards.firstOrNull { it.isPrimary && (it.pokemonId == pokemon.id || it.pokemonDexId == pokemon.dexId) }
                                        pendingScannerIsPrimary = currentPrimary == null
                                        pendingScannerCurrentPrimaryName = currentPrimary?.let { container.catalogRepository.getCardsByIds(listOf(it.cardId)).firstOrNull()?.name ?: it.cardId }
                                        pendingScannerCategory = card to pokemon
                                        pendingMultiPokemonCard = null; pendingMultiPokemonOptions = emptyList(); selectedScannedCard = null
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(stringResource(R.string.ui_scanner_picker_entry, pokemon.dexId, pokemon.name), style = MaterialTheme.typography.bodyLarge) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { androidx.compose.material3.TextButton(onClick = { pendingMultiPokemonCard = null; pendingMultiPokemonOptions = emptyList(); selectedScannedCard = null }) { Text(stringResource(R.string.ui_cancel)) } }
        )
    }
    pendingScannerCategory?.let { (card, pokemon) ->
        CardCategoryDialog(
            card = card,
            initialCategory = CardCategory.NONE,
            onConfirm = { category ->
                val isPrimary = pendingScannerIsPrimary
                val primaryName = pendingScannerCurrentPrimaryName
                pendingScannerCategory = null
                scope.launch {
                    val userCards = container.collectionRepository.getAllUserCardsOnce()
                    val currentPrimary = userCards.firstOrNull { it.isPrimary && (it.pokemonId == pokemon.id || it.pokemonDexId == pokemon.dexId) }
                    when {
                        isPrimary && currentPrimary == null -> {
                            container.collectionRepository.setAsPrimaryCard(card, pokemon.id, category)
                            Toast.makeText(context, context.getString(R.string.ui_scanner_added_as_primary, card.name), Toast.LENGTH_LONG).show()
                        }
                        isPrimary && currentPrimary != null -> {
                            container.collectionRepository.addSecondaryCard(cardId = card.id, pokemonId = pokemon.id, category = category, language = card.language)
                            Toast.makeText(context, context.getString(R.string.ui_scanner_added, card.name), Toast.LENGTH_LONG).show()
                        }
                        !isPrimary && currentPrimary != null -> {
                            container.collectionRepository.addSecondaryCard(cardId = card.id, pokemonId = pokemon.id, category = category, language = card.language)
                            Toast.makeText(context, context.getString(R.string.ui_scanner_added, card.name), Toast.LENGTH_LONG).show()
                            pendingPrimarySwitch = Triple(card, primaryName ?: currentPrimary.cardId, pokemon.id)
                        }
                        else -> {
                            container.collectionRepository.setAsPrimaryCard(card, pokemon.id, category)
                            Toast.makeText(context, context.getString(R.string.ui_scanner_added_as_primary, card.name), Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onDismiss = { pendingScannerCategory = null }
        )
    }
    pendingPrimarySwitch?.let { (card, currentPrimaryName, pokemonId) ->
        AlertDialog(
            onDismissRequest = { pendingPrimarySwitch = null },
            title = { Text(stringResource(R.string.ui_scanner_primary_switch_title), modifier = Modifier.semantics { heading() }) },
            text = { Text(stringResource(R.string.ui_scanner_primary_switch_text, card.name, currentPrimaryName)) },
            confirmButton = {
                Button(onClick = {
                    pendingPrimarySwitch = null
                    scope.launch {
                        container.collectionRepository.setAsPrimaryCard(card, pokemonId, null)
                        Toast.makeText(context, context.getString(R.string.ui_scanner_added_as_primary, card.name), Toast.LENGTH_LONG).show()
                    }
                }) { Text(stringResource(R.string.ui_scanner_primary_switch_confirm)) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { pendingPrimarySwitch = null }) { Text(stringResource(R.string.ui_scanner_primary_switch_keep)) } }
        )
    }
}
