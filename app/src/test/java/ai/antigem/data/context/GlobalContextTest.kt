package ai.antigem.data.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobalContextTest {
    @Test fun entrySizeValidationUsesPromptVariableLimits() {
        assertEquals(PromptVariables.MAX_VALUE_LENGTH, GlobalContext.MAX_ENTRY_TITLE_LENGTH)
        assertEquals(PromptVariables.MAX_TEMPLATE_CHARS, GlobalContext.MAX_ENTRY_TEXT_LENGTH)
        val title = "t".repeat(GlobalContext.MAX_ENTRY_TITLE_LENGTH)
        val text = "x".repeat(GlobalContext.MAX_ENTRY_TEXT_LENGTH)

        assertTrue(GlobalContext.isEntryValid(GlobalContext.Entry(title = title, text = text)))
        assertFalse(GlobalContext.isEntryValid(GlobalContext.Entry(title = title + "t", text = text)))
        assertFalse(GlobalContext.isEntryValid(GlobalContext.Entry(title = title, text = text + "x")))
        assertFalse(GlobalContext.upsert(GlobalContext.Entry(title = title + "t", text = text)))
    }
}
