package com.zeny.desktop.design.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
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
}
