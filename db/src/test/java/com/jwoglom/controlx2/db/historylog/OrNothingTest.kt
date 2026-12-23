package com.jwoglom.controlx2.db.historylog

import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteFullException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OrNothingTest {
    @Test
    fun `a page has nothing at first, and what there is once it can be read`() = runTest {
        var asked = 0
        val rows = flow {
            if (++asked < 4) throw SQLiteFullException("full")
            emit(listOf(1, 2))
        }
        assertEquals(listOf(emptyList(), listOf(1, 2)), rows.orNothing(emptyList()).take(2).toList())
        assertEquals("not in a hurry", 90_000L, currentTime)
    }

    @Test
    fun `what was read stays through an error that passes`() = runTest {
        var asked = 0
        val rows = flow {
            emit(listOf(++asked))
            if (asked == 1) throw SQLiteFullException("full")
        }
        assertEquals(listOf(listOf(1), listOf(2)), rows.orNothing(emptyList()).toList())
    }

    @Test
    fun `it goes when its file is gone`() = runTest {
        var asked = 0
        val rows = flow {
            emit(++asked)
            if (asked == 1) throw SQLiteDatabaseCorruptException("malformed")
        }
        assertEquals(listOf(1, 0, 2), rows.orNothing(0).toList())
    }

    @Test
    fun `an error of the machine itself is not hidden`() {
        assertThrows(OutOfMemoryError::class.java) { runTest { flow<Int> { throw OutOfMemoryError() }.orNothing(0).toList() } }
    }
}
