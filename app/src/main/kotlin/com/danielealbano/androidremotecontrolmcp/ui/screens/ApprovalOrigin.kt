package com.danielealbano.androidremotecontrolmcp.ui.screens

import android.content.res.Resources
import com.danielealbano.androidremotecontrolmcp.R

/** Where a request comes from in the language of [resources]: its [city] and [country], either alone, or none. */
internal fun originPlace(
    city: String?,
    country: String?,
    resources: Resources,
): String =
    if (city != null && country != null) {
        resources.getString(R.string.approval_origin_city_country, city, country)
    } else {
        city ?: country.orEmpty()
    }
