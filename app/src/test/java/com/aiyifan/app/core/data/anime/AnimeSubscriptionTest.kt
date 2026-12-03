package com.aiyifan.app.core.data.anime

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimeSubscriptionTest {
    @Test
    fun `reading never fetches and invalid updates keep the saved subscription`() = runBlocking {
        var saved: String? = null
        var requests = 0
        val valid = """{"schemaVersion":2,"mediaSources":[{"id":"sample","factoryId":"web-selector","arguments":{"name":"Sample","searchConfig":{"searchUrl":"https://example.com/?q={keyword}","subjectFormatId":"a","selectorSubjectFormatA":{"selectLists":"a"},"channelFormatId":"no-channel","selectorChannelFormatNoChannel":{"selectEpisodes":"a"},"matchVideo":{"matchVideoUrl":"mp4"}}}}]}"""
        fun open() = AnimeSubscription(
            AnimeTransport { _, _, _ -> if (++requests == 1) valid else "{}" },
            readCache = { saved },
            writeCache = { saved = it },
        )
        val subscription = open()
        assertTrue(subscription.current().sources.isEmpty())
        assertEquals(0, requests)
        subscription.update()
        assertEquals(valid, saved)
        assertTrue(runCatching { subscription.update() }.isFailure)
        assertEquals(listOf("sample"), open().current().sources.map { it.id })
        assertEquals(2, requests)
    }

    @Test
    fun `source identities distinguish equal entries and survive round trips`() {
        val id = "https://example.com/动画/8?q=a:b"
        val key = AnimeSourceKey("sample", id).encode()
        assertTrue(key.isAnimeKey())
        assertEquals(AnimeSourceKey("sample", id), AnimeSourceKey.parse(key))
        assertEquals(null, AnimeSourceKey.parse("bangumi:42"))
    }
}
