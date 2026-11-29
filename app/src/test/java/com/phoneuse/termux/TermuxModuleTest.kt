package com.phoneuse.termux

import com.phoneuse.risk.RiskCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxModuleTest {
    @Test fun dangerousAndSystemChangingCommandsAreClassified() {
        assertEquals(RiskCategory.DELETE, TermuxSafety.risk("rm -rf /storage/emulated/0/Download/x"))
        assertEquals(RiskCategory.CHANGE, TermuxSafety.risk("pip install requests"))
        assertEquals(RiskCategory.CHANGE, TermuxSafety.risk("pkg upgrade -y"))
        assertNull(TermuxSafety.risk("python3 -m pytest"))
    }

    @Test fun outputFormattingIncludesExitStdoutAndStderr() {
        val formatted = TermuxModule.format(TermuxResult("id", "hello", "bad", 7, 0, null))
        assertTrue(formatted.contains("exit: 7"))
        assertTrue(formatted.contains("stdout:\nhello"))
        assertTrue(formatted.contains("stderr:\nbad"))
    }
}
