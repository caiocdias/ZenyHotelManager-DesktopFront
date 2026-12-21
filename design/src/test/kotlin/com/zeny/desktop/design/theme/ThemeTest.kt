package com.zeny.desktop.design.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ThemeTest {
    private fun contrast(
        a: Color,
        b: Color,
    ): Float {
        val l1 = maxOf(a.luminance(), b.luminance())
        val l2 = minOf(a.luminance(), b.luminance())
        return (l1 + 0.05f) / (l2 + 0.05f)
    }

    @Test
    fun textContrastIsReadable() {
        val s = ZenyColorScheme
        val pairs =
            mapOf(
                "onSurface/surface" to (s.onSurface to s.surface),
                "onPrimary/primary" to (s.onPrimary to s.primary),
                "success" to (ZenyColors.OnSuccess to ZenyColors.Success),
                "warning" to (ZenyColors.OnWarning to ZenyColors.Warning),
                "danger" to (ZenyColors.OnDanger to ZenyColors.Danger),
                "info" to (ZenyColors.OnInfo to ZenyColors.Info),
                "neutral" to (ZenyColors.OnNeutral to ZenyColors.Neutral),
            )
        pairs.forEach { (name, p) ->
            val ratio = contrast(p.first, p.second)
            assertTrue(ratio >= 4.5f, "contraste de $name é $ratio")
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun themeProvidesZenyScheme() =
        runComposeUiTest {
            var primary: Color? = null
            setContent { ZenyTheme { primary = MaterialTheme.colorScheme.primary } }
            waitForIdle()
            assertEquals(ZenyColorScheme.primary, primary)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun zenyThemeProvidesBrandColors() =
        runComposeUiTest {
            lateinit var scheme: ColorScheme
            setContent { ZenyTheme { scheme = MaterialTheme.colorScheme } }
            waitForIdle()

            assertEquals(Color(0xFF921F1C), scheme.primary, "primary")
            assertEquals(Color.White, scheme.onPrimary, "onPrimary")
            assertEquals(Color.White, scheme.surface, "surface")
            assertEquals(Color(0xFF231F20), scheme.onSurface, "onSurface")
            assertEquals(Color(0xFFF8DEDA), scheme.primaryContainer, "primaryContainer")
            assertEquals(Color(0xFFF9EEE8), scheme.surfaceContainer, "surfaceContainer")
            assertEquals(Color(0xFFB3261E), scheme.error, "error")

            assertEquals(ZenyColors.Primary, scheme.primary)
            assertEquals(ZenyColors.OnPrimary, scheme.onPrimary)
            assertEquals(ZenyColors.Background, scheme.background)
            assertEquals(ZenyColors.Surface, scheme.surface)
            assertEquals(ZenyColors.OnSurface, scheme.onSurface)
        }

    @Test
    fun brandTextAndControlOutlinesAreReadable() {
        val s = ZenyColorScheme
        val textPairs =
            mapOf(
                "onBackground/background" to (s.onBackground to s.background),
                "onSecondary/secondary" to (s.onSecondary to s.secondary),
                "onPrimaryContainer/primaryContainer" to (s.onPrimaryContainer to s.primaryContainer),
                "onSecondaryContainer/secondaryContainer" to (s.onSecondaryContainer to s.secondaryContainer),
                "onTertiaryContainer/tertiaryContainer" to (s.onTertiaryContainer to s.tertiaryContainer),
                "onErrorContainer/errorContainer" to (s.onErrorContainer to s.errorContainer),
                "onSurfaceVariant/surface" to (s.onSurfaceVariant to s.surface),
                "onSurfaceVariant/background" to (s.onSurfaceVariant to s.background),
                "onSurfaceVariant/surfaceVariant" to (s.onSurfaceVariant to s.surfaceVariant),
                "error/background" to (s.error to s.background),
                "error/surface" to (s.error to s.surface),
            )
        textPairs.forEach { (name, pair) ->
            val ratio = contrast(pair.first, pair.second)
            assertTrue(ratio >= 4.5f, "contraste de $name é $ratio")
        }

        mapOf("surface" to s.surface, "background" to s.background).forEach { (name, background) ->
            val ratio = contrast(s.outline, background)
            assertTrue(ratio >= 3f, "contraste de outline/$name é $ratio")
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun materialControlBordersHaveEnoughContrast() =
        runComposeUiTest {
            lateinit var scheme: ColorScheme
            setContent {
                ZenyTheme {
                    scheme = MaterialTheme.colorScheme
                    Column {
                        Box(Modifier.background(scheme.background)) {
                            FilterChip(
                                selected = false,
                                onClick = {},
                                label = { Text("Hospedada") },
                                enabled = true,
                                modifier = Modifier.testTag("Hospedada").padding(4.dp),
                            )
                        }
                        Box(Modifier.background(scheme.surface)) {
                            OutlinedButton(
                                onClick = {},
                                enabled = true,
                                modifier = Modifier.testTag("Testar").padding(4.dp),
                            ) { Text("Testar") }
                        }
                    }
                }
            }
            waitForIdle()

            val expectedBackgrounds = mapOf("Hospedada" to Color(0xFFFFF8F5), "Testar" to Color.White)
            val scene = onRoot().captureToImage().toPixelMap()
            val samples =
                expectedBackgrounds.keys.associateWith { label ->
                    val control = onNodeWithTag(label)
                    val bounds = control.fetchSemanticsNode().boundsInRoot
                    val pixels = control.captureToImage().toPixelMap()
                    // Centro do trecho reto da borda superior e o pixel logo acima, no fundo.
                    val border = pixels[pixels.width / 2, 0]
                    val background = scene[bounds.center.x.toInt(), bounds.top.toInt() - 1]
                    border to background
                }
            assertEquals(expectedBackgrounds, samples.mapValues { (_, colors) -> colors.second }, "fundos adjacentes")
            val ratios = samples.mapValues { (_, colors) -> contrast(colors.first, colors.second) }
            val expectedBorder = Color(0xFF76645F)
            assertEquals(
                expectedBackgrounds.keys.associateWith { expectedBorder },
                samples.mapValues { (_, colors) -> colors.first },
                "contornos padrão (contrastes: $ratios)",
            )
            assertTrue(ratios.values.all { it >= 3f }, "contraste dos contornos: $ratios")
            assertEquals(ZenyColors.Outline, scheme.outlineVariant, "outlineVariant")
        }
}
