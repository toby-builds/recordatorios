package de.jeanlucmakiola.floret.components

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

class PresetColorsTest {

    private val presets = PresetColors.all

    @Test
    fun `twelve distinct opaque presets`() {
        assertThat(presets).hasSize(12)
        assertThat(presets.toSet()).hasSize(12)
        presets.forEach { assertThat(it ushr 24).isEqualTo(0xFF) }
    }

    @Test
    fun `presets stay apart as they are`() {
        assertMinDistance("raw", MIN_DISTANCE) { it }
    }

    @Test
    fun `no two presets merge under a colour-vision deficiency`() {
        for ((name, matrix) in CVD) assertMinDistance(name, MIN_CVD_DISTANCE) { simulate(it, matrix) }
    }

    @Test
    fun `naturally light presets sit well above the rest`() {
        val light = setOf(PresetColors.Amber, PresetColors.Cyan, PresetColors.Pink)
        presets.forEach {
            if (it in light) assertThat(oklab(it)[0]).isAtLeast(0.75) else assertThat(oklab(it)[0]).isAtMost(0.71)
        }
    }

    @Test
    fun `a stored preset matches whatever its alpha`() {
        assertThat(PresetColors.presetOf(PresetColors.Blue and 0x00FFFFFF)).isEqualTo(PresetColors.Blue)
    }

    @Test
    fun `anything else is custom`() {
        assertThat(PresetColors.presetOf(0xFF35A06A.toInt())).isNull()
        assertThat(PresetColors.presetOf(null)).isNull()
    }

    @Test
    fun `sameColor compares rgb only`() {
        assertThat(sameColor(0xFF112233.toInt(), 0x00112233)).isTrue()
        assertThat(sameColor(0xFF112233.toInt(), 0xFF112234.toInt())).isFalse()
        assertThat(sameColor(null, null)).isFalse()
    }

    private fun assertMinDistance(label: String, min: Double, transform: (Int) -> Int) {
        val labs = presets.map { oklab(transform(it)) }
        for (i in labs.indices) for (j in i + 1 until labs.size) {
            val d = sqrt((0..2).sumOf { (labs[i][it] - labs[j][it]).pow(2) })
            assertWithMessage("$label: ${formatHexColor(presets[i])} vs ${formatHexColor(presets[j])}")
                .that(d).isAtLeast(min)
        }
    }

    private fun linear(argb: Int) = listOf(16, 8, 0).map {
        val c = ((argb shr it) and 0xFF) / 255.0
        if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun oklab(argb: Int): DoubleArray {
        val (r, g, b) = linear(argb)
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        val a = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
        val bb = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
        return doubleArrayOf(0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s, a, bb)
    }

    /** Machado et al. (2009) severity-1 dichromacy on linear RGB. */
    private fun simulate(argb: Int, m: Array<DoubleArray>): Int {
        val rgb = linear(argb)
        val out = m.map { row -> row.indices.sumOf { row[it] * rgb[it] } }.map {
            val c = it.coerceIn(0.0, 1.0)
            val s = if (c <= 0.0031308) 12.92 * c else 1.055 * c.pow(1 / 2.4) - 0.055
            (s * 255.0).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (out[0] shl 16) or (out[1] shl 8) or out[2]
    }

    private companion object {
        /** Oklab distance between presets as stored. */
        const val MIN_DISTANCE = 0.08
        /** Twelve hues can't all stay far apart for a dichromat; this rules out two merging. */
        const val MIN_CVD_DISTANCE = 0.01

        val CVD = mapOf(
            "protanopia" to arrayOf(
                doubleArrayOf(0.152286, 1.052583, -0.204868),
                doubleArrayOf(0.114503, 0.786281, 0.099216),
                doubleArrayOf(-0.003882, -0.048116, 1.051998),
            ),
            "deuteranopia" to arrayOf(
                doubleArrayOf(0.367322, 0.860646, -0.227968),
                doubleArrayOf(0.280085, 0.672501, 0.047413),
                doubleArrayOf(-0.011820, 0.042940, 0.968881),
            ),
            "tritanopia" to arrayOf(
                doubleArrayOf(1.255528, -0.076749, -0.178779),
                doubleArrayOf(-0.078411, 0.930809, 0.147602),
                doubleArrayOf(0.004733, 0.691367, 0.303900),
            ),
        )
    }
}
