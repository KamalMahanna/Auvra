package com.auvra.app.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import com.auvra.app.data.model.Lyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LyricsPanelTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun scrollLeadsButHighlightWaitsForTimestampAndFollowsSeeks() {
        val lyrics = Lyrics.parse("[00:01]First\n[00:03]Second\n[00:06]Third", null)
        val position = mutableLongStateOf(0)
        compose.setContent {
            Box(Modifier.background(Color.Black)) {
                CompositionLocalProvider(LocalContentColor provides Color.White) {
                    LyricsPanel(lyrics, position, playing = true) { position.longValue = it }
                }
            }
        }
        val first = compose.onNodeWithText("First")
        val second = compose.onNodeWithText("Second")
        first.assertIsNotSelected()
        compose.runOnIdle { position.longValue = 1_000 }
        first.assertIsSelected()
        val start = second.getUnclippedBoundsInRoot().top
        compose.runOnIdle { position.longValue = 2_900 }
        assertTrue(second.getUnclippedBoundsInRoot().top < start)
        first.assertIsSelected()
        val before = second.brightness()
        assertTrue(first.brightness() > before)

        compose.mainClock.autoAdvance = false
        compose.runOnIdle { position.longValue = 3_000 }
        compose.mainClock.advanceTimeBy(144)
        second.assertIsSelected()
        val during = second.brightness()
        compose.mainClock.autoAdvance = true
        val after = second.brightness()
        assertTrue(before < during && during < after)
        assertTrue(after > first.brightness())
        first.performClick()
        compose.runOnIdle { assertEquals(1_000L, position.longValue) }
        first.assertIsSelected()
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun wordsSweepIndependentlyAcrossWrappedRowsAndRewindOnSeek() {
        val lyrics = Lyrics.parse("[00:01]<00:01>MOON <00:02>MOON<00:03>", null)
        val position = mutableLongStateOf(1_000)
        compose.setContent {
            Box(Modifier.width(124.dp).background(Color.Black)) {
                LyricsPanel(lyrics, position, playing = false) { position.longValue = it }
            }
        }
        val row = compose.onNodeWithText("MOON MOON")
        fun litPixels(at: Long): Pair<Int, Int> {
            compose.runOnIdle { position.longValue = at }
            val pixels = row.captureToImage().toPixelMap()
            fun count(range: IntRange) = range.sumOf { y ->
                (0 until pixels.width step 2).count { x -> pixels[x, y].red > .8f }
            }
            return count(0 until pixels.height / 2) to count(pixels.height / 2 until pixels.height)
        }
        val start = litPixels(1_000)
        val during = litPixels(1_400)
        val between = litPixels(2_000)
        val end = litPixels(3_000)
        assertTrue(start.first < during.first && during.first < between.first)
        assertEquals(start.second, between.second)
        assertTrue(end.second > between.second)
        assertEquals(start, litPixels(1_000))
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun liveClockAdvancesBetweenPlayheadSamplesAndStopsOnPause() {
        val lyrics = Lyrics.parse("[00:01]<00:01>Stay<00:02>", null)
        val sampled = mutableLongStateOf(1_000)
        val live = mutableLongStateOf(1_000)
        val playing = mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Box(Modifier.background(Color.Black)) {
                LyricsPanel(lyrics, sampled, playing.value, livePosition = { live.longValue }) {}
            }
        }
        val row = compose.onNodeWithText("Stay")
        compose.mainClock.advanceTimeBy(64)
        val before = row.brightness()
        compose.runOnIdle { live.longValue = 1_500 }
        compose.mainClock.advanceTimeBy(64)
        assertTrue(row.brightness() > before)
        compose.runOnIdle {
            sampled.longValue = 1_000
            playing.value = false
        }
        compose.mainClock.advanceTimeBy(64)
        assertEquals(before, row.brightness(), .01f)
    }

    @Test
    fun plainLyricsStayUnselectedAndCannotSeek() {
        val lyrics = Lyrics.parse(null, "First\nSecond")
        val position = mutableLongStateOf(9_000)
        compose.setContent { LyricsPanel(lyrics, position, playing = true) { error("Unexpected seek") } }
        compose.onNodeWithText("First").assertIsDisplayed().assertHasNoClickAction()
        compose.onNodeWithText("Second").assertIsDisplayed().assertHasNoClickAction()
        compose.onAllNodes(isSelected()).assertCountEquals(0)
    }

    private fun SemanticsNodeInteraction.brightness(): Float {
        val pixels = captureToImage().toPixelMap()
        return (0 until pixels.height step 3).maxOf { y ->
            (0 until pixels.width step 3).maxOf { x -> pixels[x, y].red }
        }
    }
}
