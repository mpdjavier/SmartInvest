package com.smartinvest.ui.util

import androidx.compose.ui.graphics.Color
import com.smartinvest.ui.theme.Sky

fun colorFromHex(hex: String, fallback: Color = Sky): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)
