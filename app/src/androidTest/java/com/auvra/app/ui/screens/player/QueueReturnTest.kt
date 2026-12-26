package com.auvra.app.ui.screens.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class QueueReturnTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var list: LazyListState
    private lateinit var scope: CoroutineScope

    private fun openQueue(first: Int) {
        compose.setContent {
            list = rememberLazyListState(first)
            scope = rememberCoroutineScope()
            LazyColumn(
                modifier = Modifier.height(320.dp),
                state = list,
                contentPadding = PaddingValues(top = 28.dp, bottom = 24.dp)
            ) {
                items(200) { Box(Modifier.height(60.dp)) }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun reveal(index: Int) = compose.runOnIdle {
        scope.launch { list.revealPlayingItem(index) }
    }

    @Test
    fun visibleRowAndMissingTrackReturnImmediatelyWithoutMoving() {
        openQueue(10)
        for (index in listOf(12, -1, 200)) {
            val job = reveal(index)
            compose.runOnIdle {
                assertTrue(job.isCompleted)
                assertEquals(10, list.firstVisibleItemIndex)
                assertEquals(0, list.firstVisibleItemScrollOffset)
            }
        }
    }

    @Test
    fun nearbyRowBelowScrollsToTheLowerEdgeBeforeReturning() {
        openQueue(10)
        val job = reveal(15)
        compose.mainClock.advanceTimeBy(96)
        assertTrue(job.isActive)
        compose.mainClock.advanceTimeBy(176)
        compose.runOnIdle {
            assertTrue(job.isCompleted)
            val info = list.layoutInfo
            val row = info.visibleItemsInfo.single { it.index == 15 }
            assertEquals(info.viewportEndOffset - info.beforeContentPadding, row.offset + row.size)
        }
    }

    @Test
    fun partiallyClippedRowClearsTheBlurBeforeReturning() {
        openQueue(10)
        val job = reveal(14)
        compose.mainClock.advanceTimeBy(256)
        compose.runOnIdle {
            assertTrue(job.isCompleted)
            val info = list.layoutInfo
            val row = info.visibleItemsInfo.single { it.index == 14 }
            assertEquals(info.viewportEndOffset - info.beforeContentPadding, row.offset + row.size)
        }
    }

    @Test
    fun distantRowAboveScrollsToTheUpperEdgeWithBoundedDuration() {
        openQueue(180)
        val job = reveal(4)
        compose.mainClock.advanceTimeBy(160)
        compose.runOnIdle {
            assertTrue(job.isActive)
            assertTrue(list.firstVisibleItemIndex in 5..179)
        }
        compose.mainClock.advanceTimeBy(224)
        compose.runOnIdle {
            assertTrue(job.isCompleted)
            assertEquals(4, list.firstVisibleItemIndex)
            assertEquals(0, list.firstVisibleItemScrollOffset)
        }
    }
}
