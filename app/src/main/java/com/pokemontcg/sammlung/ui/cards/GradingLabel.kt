package com.pokemontcg.sammlung.ui.cards

import com.pokemontcg.sammlung.R
import com.pokemontcg.sammlung.data.local.user.GradingCompany

internal fun gradingLabel(company: String?): Int = when (company) {
    GradingCompany.PSA.name -> R.string.ui_grading_psa
    GradingCompany.CGC.name -> R.string.ui_grading_cgc
    GradingCompany.BGS.name -> R.string.ui_grading_bgs
    else -> R.string.ui_grading_none
}
