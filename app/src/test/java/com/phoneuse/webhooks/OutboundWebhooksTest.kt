package com.phoneuse.webhooks

import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboundWebhooksTest {
    @Test
    fun validatesPersistsAndMatchesSubscriptions() = runTest {
        val file = File.createTempFile("hooks", ".json")
        val store = OutboundWebhookStore(file)
        val hook = store.add("local", "http://127.0.0.1:9999/hook", "secret", listOf("task.completed"))
        assertTrue(file.readText().contains("task.completed"))
        assertEquals(listOf(hook.id), OutboundWebhookStore(file).matching("task.completed").map { it.id })
        assertTrue(OutboundWebhookStore(file).matching("task.failed").isEmpty())
    }

    @Test
    fun rejectsInsecureRemoteUrl() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            OutboundWebhookStore.validate("http://example.com/hook")
        }
    }
}
