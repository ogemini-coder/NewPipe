package org.schabi.newpipe.error

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.R

class ErrorInfoTest {
    @Test fun `short stack trace is preserved unchanged`() {
        val trace = "java.lang.RuntimeException: boom\n\tat com.example.Test.run(Test.kt:1)"
        assertEquals(trace, ErrorInfo.truncateStackTrace(trace))
    }

    @Test fun `oversized single stack trace is truncated keeping head and tail`() {
        val hugeMessage = "HEAD_MARKER " + "x".repeat(200_000) + " TAIL_MARKER"
        val errorInfo = ErrorInfo(
            RuntimeException(hugeMessage),
            UserAction.REQUESTED_STREAM,
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        )

        assertEquals(1, errorInfo.stackTraces.size)
        val truncated = errorInfo.stackTraces[0]
        assertTrue(truncated.length <= ErrorInfo.MAX_STACK_TRACE_CHARS)
        assertTrue(truncated.contains("HEAD_MARKER"))
        assertTrue(truncated.contains("[truncated "))
        assertTrue(truncated.contains("ErrorInfoTest"))
    }

    @Test fun `multiple oversized throwables respect total stack trace budget`() {
        val throwables = List(20) { index ->
            RuntimeException("error-$index " + "y".repeat(25_000))
        }
        val errorInfo = ErrorInfo(
            throwables,
            UserAction.REQUESTED_STREAM,
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        )

        assertTrue(errorInfo.stackTraces.size < throwables.size)
        assertTrue(errorInfo.stackTraces.last().contains("additional stack trace(s) omitted"))
        val totalChars = errorInfo.stackTraces.sumOf { it.length }
        assertTrue(totalChars <= ErrorInfo.MAX_TOTAL_STACK_TRACES_CHARS + 128)
    }

    @Test fun `manual stackTraces constructor caps oversized stack traces`() {
        val hugeTrace = "START_" + "z".repeat(100_000) + "_END"
        val errorInfo = ErrorInfo(
            arrayOf(hugeTrace),
            UserAction.UI_ERROR,
            "manual",
            null,
            R.string.app_ui_crash
        )

        assertEquals(1, errorInfo.stackTraces.size)
        val truncated = errorInfo.stackTraces[0]
        assertTrue(truncated.length <= ErrorInfo.MAX_STACK_TRACE_CHARS)
        assertTrue(truncated.startsWith("START_"))
        assertTrue(truncated.endsWith("_END"))
    }

    @Test fun `empty throwable list produces empty stack traces`() {
        val errorInfo = ErrorInfo(
            emptyList(),
            UserAction.REQUESTED_STREAM,
            "empty"
        )

        assertEquals(0, errorInfo.stackTraces.size)
    }
}
