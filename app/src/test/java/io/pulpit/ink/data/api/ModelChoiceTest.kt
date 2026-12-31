package io.pulpit.ink.data.api

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelChoiceTest {
    @Test
    fun downloadingAnotherModelDoesNotChangeTheOneInUse() {
        assertEquals("base", WhisperOptions.modelKey(null, setOf("base")))
        assertEquals("base", WhisperOptions.modelKey(null, linkedSetOf("tiny", "base", "small")))
    }

    @Test
    fun chosenModelStays() = assertEquals("small", WhisperOptions.modelKey("small", linkedSetOf("tiny", "base", "small")))

    @Test
    fun onlyModelOnTheDeviceIsUsed() {
        assertEquals("tiny", WhisperOptions.modelKey(null, setOf("tiny")))
        assertEquals("base", WhisperOptions.modelKey(null, emptySet()))
    }
}
