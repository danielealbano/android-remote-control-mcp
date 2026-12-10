package com.danielealbano.androidremotecontrolmcp.utils

import android.icu.text.ListFormatter
import java.util.Locale

/** [items] as one list in the language of [locale] ("a, b and c", "a、b、c"); a single item as it is. */
fun formatList(
    items: List<String>,
    locale: Locale = Locale.getDefault(),
): String = if (items.size <= 1) items.firstOrNull().orEmpty() else ListFormatter.getInstance(locale).format(items)
