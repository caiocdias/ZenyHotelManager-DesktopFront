package com.zeny.desktop.design.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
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
import androidx.compose.ui.unit.sp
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
    fun usesNeutralSurfacesWithReadableHierarchy() =
        runComposeUiTest {
            lateinit var scheme: ColorScheme
            lateinit var typography: Typography
            setContent {
                ZenyTheme {
                    scheme = MaterialTheme.colorScheme
                    typography = MaterialTheme.typography
                }
            }
            waitForIdle()

            assertEquals(Color(0xFF921F1C), scheme.primary, "primary")
            assertEquals(Color.White, scheme.onPrimary, "onPrimary")
            assertEquals(Color(0xFFF5F5F4), scheme.background, "background")
            assertEquals(Color.White, scheme.surface, "surface")
            assertEquals(Color(0xFFFAFAF9), scheme.surfaceContainerLow, "surfaceContainerLow")
            assertEquals(Color(0xFFF0EFED), scheme.surfaceContainer, "surfaceContainer")
            assertEquals(Color(0xFFEAE9E7), scheme.surfaceContainerHigh, "surfaceContainerHigh")
            assertEquals(Color(0xFFE4E2DF), scheme.surfaceContainerHighest, "surfaceContainerHighest")
            assertEquals(Color(0xFFE4E2DF), scheme.surfaceDim, "surfaceDim")
            assertEquals(Color(0xFFEEECEA), scheme.surfaceVariant, "surfaceVariant")
            assertEquals(Color(0xFF231F20), scheme.onSurface, "onSurface")
            assertEquals(Color(0xFFF8DEDA), scheme.primaryContainer, "primaryContainer")
            assertEquals(Color(0xFFB3261E), scheme.error, "error")

            assertEquals(ZenyColors.Primary, scheme.primary)
            assertEquals(ZenyColors.OnPrimary, scheme.onPrimary)
            assertEquals(ZenyColors.Background, scheme.background)
            assertEquals(ZenyColors.Surface, scheme.surface)
            assertEquals(ZenyColors.OnSurface, scheme.onSurface)

            assertEquals(28.sp to 34.sp, typography.headlineMedium.fontSize to typography.headlineMedium.lineHeight)
            assertEquals(22.sp to 28.sp, typography.titleLarge.fontSize to typography.titleLarge.lineHeight)
            assertEquals(14.sp to 20.sp, typography.titleMedium.fontSize to typography.titleMedium.lineHeight)
            assertEquals(14.sp to 20.sp, typography.titleSmall.fontSize to typography.titleSmall.lineHeight)
            assertEquals(14.sp to 20.sp, typography.bodyMedium.fontSize to typography.bodyMedium.lineHeight)
            assertEquals(13.sp to 18.sp, typography.bodySmall.fontSize to typography.bodySmall.lineHeight)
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
                "error/background" to (s.error to s.background),
                "error/surface" to (s.error to s.surface),
            )
        textPairs.forEach { (name, pair) ->
            val ratio = contrast(pair.first, pair.second)
            assertTrue(ratio >= 4.5f, "contraste de $name é $ratio")
        }

        val neutralSurfaces =
            mapOf(
                "background" to s.background,
                "surface" to s.surface,
                "surfaceContainerLow" to s.surfaceContainerLow,
                "surfaceContainer" to s.surfaceContainer,
                "surfaceContainerHigh" to s.surfaceContainerHigh,
                "surfaceContainerHighest" to s.surfaceContainerHighest,
                "surfaceDim" to s.surfaceDim,
                "surfaceVariant" to s.surfaceVariant,
            )
        neutralSurfaces.forEach { (name, background) ->
            val bodyContrast = contrast(s.onSurface, background)
            val supportingContrast = contrast(s.onSurfaceVariant, background)
            val outlineContrast = contrast(s.outline, background)
            assertTrue(bodyContrast >= 4.5f, "contraste de onSurface/$name é $bodyContrast")
            assertTrue(supportingContrast >= 4.5f, "contraste de onSurfaceVariant/$name é $supportingContrast")
            assertTrue(outlineContrast >= 3f, "contraste de outline/$name é $outlineContrast")
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun primaryActionUsesBrandRedWithReadableText() =
        runComposeUiTest {
            var labelColor = Color.Unspecified
            setContent {
                ZenyTheme {
                    Button(onClick = {}, modifier = Modifier.testTag("primary-action")) {
                        labelColor = LocalContentColor.current
                        Text("Salvar")
                    }
                }
            }

            val pixels = onNodeWithTag("primary-action").captureToImage().toPixelMap()
            // Amostra à esquerda do rótulo, dentro do preenchimento.
            val fill = pixels[pixels.width / 8, pixels.height / 2]
            assertEquals(Color(0xFF921F1C), fill, "fundo do botão")
            assertEquals(Color.White, labelColor, "texto do botão")
            val ratio = contrast(labelColor, fill)
            assertTrue(ratio >= 4.5f, "contraste do texto do botão: $ratio")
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

            val expectedBackgrounds = mapOf("Hospedada" to Color(0xFFF5F5F4), "Testar" to Color.White)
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
