package com.phoneuse.memory

import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopedMemoryEmbeddingTest {
    @Test
    fun persistsEmbeddingsAndNewScopes() = runTest {
        val file = File.createTempFile("mem", ".json")
        val store = ScopedMemoryStore(file)
        val entry = store.save(MemoryScope.EPISODIC, "Build issue", "Release failed because lint complained", tags = listOf("build"))
        assertEquals(LocalSemanticEmbedder.DIMENSIONS, entry.embedding.size)
        assertTrue(file.readText().contains("EPISODIC"))
        val reloaded = ScopedMemoryStore(file)
        val hits = reloaded.retrieveRelevant("lint release failure")
        assertTrue(hits.any { it.id == entry.id })
        file.delete()
    }
}
