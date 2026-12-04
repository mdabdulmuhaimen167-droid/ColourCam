package com.colorcam.app

import android.graphics.ColorMatrix

data class Preset(
    val name: String,
    val sat: Float,
    val contrast: Float,
    val bright: Float,
    val warmth: Float
)

object ColorEngine {

    val presets = listOf(
        Preset("প্রাকৃতিক", 1.00f, 1.00f, 0f, 0.00f),
        Preset("আইফোন লুক", 1.20f, 1.12f, 6f, 0.03f),
        Preset("ভিভিড", 1.35f, 1.10f, 0f, 0.02f),
        Preset("পপ", 1.60f, 1.20f, 0f, 0.00f),
        Preset("ওয়ার্ম", 1.15f, 1.05f, 4f, 0.12f),
        Preset("কুল", 1.10f, 1.05f, 0f, -0.10f),
        Preset("সিনেমা", 0.90f, 1.20f, -6f, 0.05f),
        Preset("সাদা-কালো", 0.00f, 1.20f, 0f, 0.00f)
    )

    fun matrix(sat: Float, contrast: Float, bright: Float, warmth: Float): ColorMatrix {
        val m = ColorMatrix()
        m.setSaturation(sat)

        val t = (-0.5f * contrast + 0.5f) * 255f + bright
        val c = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, t,
                0f, contrast, 0f, 0f, t,
                0f, 0f, contrast, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
        m.postConcat(c)

        val w = ColorMatrix(
            floatArrayOf(
                1f + warmth, 0f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f, 0f,
                0f, 0f, 1f - warmth, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        m.postConcat(w)
        return m
    }
}
