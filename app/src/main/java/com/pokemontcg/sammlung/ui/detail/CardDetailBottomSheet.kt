package com.pokemontcg.sammlung.ui.detail

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pokemontcg.sammlung.R
import com.pokemontcg.sammlung.data.local.entities.CardEntity
import com.pokemontcg.sammlung.data.local.user.CardGrading
import com.pokemontcg.sammlung.ui.cards.gradingLabel
import com.pokemontcg.sammlung.ui.components.TcgImage
import com.pokemontcg.sammlung.ui.sets.setLabelWithAbbreviation
import com.pokemontcg.sammlung.util.PriceFormatter
import com.pokemontcg.sammlung.data.local.user.CardCategory
import com.pokemontcg.sammlung.data.local.user.CardCondition
import com.pokemontcg.sammlung.data.local.user.GradingCompany
import com.pokemontcg.sammlung.data.local.user.MAX_GRADE_LENGTH
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardDetailBottomSheet(
    card: CardEntity,
    isPrimary: Boolean,
    category: String,
    initialQuantity: Int,
    initialCondition: String?,
    initialLanguage: String,
    initialNotes: String?,
    initialGrading: CardGrading,
    onPrimaryChange: (Boolean) -> Unit,
    onCategoryChange: (String) -> Unit,
    onDetailsChange: (quantity: Int, condition: String?, language: String, notes: String?, grading: CardGrading, category: String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var primary by remember { mutableStateOf(isPrimary) }
    var selectedCategory by remember { mutableStateOf(category) }
    var quantity by remember { mutableIntStateOf(initialQuantity.coerceAtLeast(1)) }
    var condition by remember { mutableStateOf(initialCondition ?: CardCondition.NEAR_MINT.name) }
    var language by remember { mutableStateOf(initialLanguage.ifBlank { "de" }) }
    var notes by remember { mutableStateOf(initialNotes.orEmpty()) }
    var gradingCompany by remember { mutableStateOf(initialGrading.gradingCompany.orEmpty()) }
    var grade by remember { mutableStateOf(initialGrading.grade.orEmpty()) }
    var certNumber by remember { mutableStateOf(initialGrading.certNumber.orEmpty()) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.ui_karte_in_sammlung_bearbeiten_7e5caa), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() }, fontWeight = FontWeight.Bold)
            TcgImage(model = card.largeImageUrl ?: card.imageUrl, contentDescription = stringResource(R.string.ui_card_image_description, card.name, card.number, card.setName), modifier = Modifier.fillMaxWidth().height(200.dp))
            Text(card.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.ui_card_set_number, setLabelWithAbbreviation(card.setName, card.setAbbreviation), card.number))
            Text(PriceFormatter.formatPrice(context, card.marketPrice, dateString = card.setReleaseDate), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.ui_anzahl_in_sammlung_ecc4a6), fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedIconButton(onClick = { if (quantity > 1) quantity-- }, enabled = quantity > 1, modifier = Modifier.semantics { contentDescription = context.getString(R.string.ui_quantity_decrease) }) { Text(stringResource(R.string.ui_text_3bc15c)) }
                    Spacer(Modifier.width(8.dp))
                    Text(quantity.toString(), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.width(8.dp))
                    OutlinedIconButton(onClick = { quantity++ }, modifier = Modifier.semantics { contentDescription = context.getString(R.string.ui_quantity_increase) }) { Text(stringResource(R.string.ui_text_a979ef)) }
                }
            }
            Text(stringResource(R.string.ui_kategorie_typ_4aa6c2), fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = selectedCategory == CardCategory.NONE.name, onClick = { selectedCategory = CardCategory.NONE.name; onCategoryChange(selectedCategory) }, label = { Text(stringResource(R.string.ui_ohne_f09dc5)) })
                FilterChip(selected = selectedCategory == CardCategory.COMMON.name, onClick = { selectedCategory = CardCategory.COMMON.name; onCategoryChange(selectedCategory) }, label = { Text(stringResource(R.string.ui_common_7de90a)) })
                FilterChip(selected = selectedCategory == CardCategory.FULLART.name, onClick = { selectedCategory = CardCategory.FULLART.name; onCategoryChange(selectedCategory) }, label = { Text(stringResource(R.string.ui_full_art_952d8e)) })
            }
            // Simplified condition/language – keep dropdowns but in sheet they work fine
            var conditionExpanded by remember { mutableStateOf(false) }
            var languageExpanded by remember { mutableStateOf(false) }
            val conditions = listOf(
                CardCondition.MINT.name to stringResource(R.string.ui_condition_mint),
                CardCondition.NEAR_MINT.name to stringResource(R.string.ui_condition_near_mint),
                CardCondition.EXCELLENT.name to stringResource(R.string.ui_condition_excellent),
                CardCondition.GOOD.name to stringResource(R.string.ui_condition_good),
                CardCondition.LIGHT_PLAYED.name to stringResource(R.string.ui_condition_light_played),
                CardCondition.PLAYED.name to stringResource(R.string.ui_condition_played),
                CardCondition.POOR.name to stringResource(R.string.ui_condition_poor)
            )
            ExposedDropdownMenuBox(expanded = conditionExpanded, onExpandedChange = { conditionExpanded = !conditionExpanded }) {
                OutlinedTextField(value = conditions.find { it.first == condition }?.second ?: condition, onValueChange = {}, readOnly = true, label = { Text(stringResource(R.string.ui_zustand_97574a)) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(conditionExpanded) }, modifier = Modifier.fillMaxWidth().menuAnchor())
                ExposedDropdownMenu(expanded = conditionExpanded, onDismissRequest = { conditionExpanded = false }) {
                    conditions.forEach { (k, l) -> DropdownMenuItem(text = { Text(l) }, onClick = { condition = k; conditionExpanded = false }) }
                }
            }
            val languages = listOf("de" to stringResource(R.string.ui_language_german), "en" to stringResource(R.string.ui_language_english), "ja" to stringResource(R.string.ui_language_japanese), "fr" to stringResource(R.string.ui_language_french), "es" to stringResource(R.string.ui_language_spanish), "it" to stringResource(R.string.ui_language_italian), "ko" to stringResource(R.string.ui_language_korean))
            ExposedDropdownMenuBox(expanded = languageExpanded, onExpandedChange = { languageExpanded = !languageExpanded }) {
                OutlinedTextField(value = languages.find { it.first == language }?.second ?: language, onValueChange = {}, readOnly = true, label = { Text(stringResource(R.string.ui_sprache_der_karte_b92289)) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(languageExpanded) }, modifier = Modifier.fillMaxWidth().menuAnchor())
                ExposedDropdownMenu(expanded = languageExpanded, onDismissRequest = { languageExpanded = false }) {
                    languages.forEach { (k, l) -> DropdownMenuItem(text = { Text(l) }, onClick = { language = k; languageExpanded = false }) }
                }
            }
            OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text(stringResource(R.string.ui_notizen_anmerkungen_9551be)) }, placeholder = { Text(stringResource(R.string.ui_z_b_first_edition_holo_zustand_detai_44009d)) }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
            Text(stringResource(R.string.ui_grading_header), fontWeight = FontWeight.Bold)
            var gradingExpanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(expanded = gradingExpanded, onExpandedChange = { gradingExpanded = !gradingExpanded }) {
                val opts = listOf(null) + GradingCompany.entries.map { it.name }
                OutlinedTextField(value = gradingCompany.takeIf { it in opts }?.let { stringResource(gradingLabel(it)) } ?: stringResource(R.string.ui_grading_none), onValueChange = {}, readOnly = true, label = { Text(stringResource(R.string.ui_grading_company)) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(gradingExpanded) }, modifier = Modifier.fillMaxWidth().menuAnchor())
                ExposedDropdownMenu(expanded = gradingExpanded, onDismissRequest = { gradingExpanded = false }) {
                    opts.forEach { o -> DropdownMenuItem(text = { Text(stringResource(gradingLabel(o))) }, onClick = { gradingCompany = o.orEmpty(); if (o == null) { grade = ""; certNumber = "" }; gradingExpanded = false }) }
                }
            }
            if (gradingCompany.isNotBlank()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = grade, onValueChange = { grade = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(MAX_GRADE_LENGTH) }, label = { Text(stringResource(R.string.ui_grading_grade)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = certNumber, onValueChange = { certNumber = it.take(24) }, label = { Text(stringResource(R.string.ui_grading_cert_number)) }, modifier = Modifier.weight(2f), singleLine = true)
                }
            }
            FilterChip(selected = primary, onClick = { primary = !primary; onPrimaryChange(primary) }, label = { Text(stringResource(R.string.ui_prim_rkarte_845a5e)) })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.ui_abbrechen_07af7c)) }
                Button(onClick = { onDetailsChange(quantity, condition, language, notes.ifBlank { null }, CardGrading(gradingCompany.ifBlank { null }, grade.ifBlank { null }, certNumber.ifBlank { null }), selectedCategory); onConfirm() }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.ui_speichern_70b73b)) }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
