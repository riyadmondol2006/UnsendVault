package com.riyadm.unsendvault.data

import com.riyadm.unsendvault.data.Fx.T0
import com.riyadm.unsendvault.data.Fx.msg
import com.riyadm.unsendvault.data.Fx.parsed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Notifications without a shortcut id (name-based key) join the one shortcut-keyed chat with the same title. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NameKeyFallbackTest : RoomTestBase() {

    private suspend fun conversations() = repo.observeConversations().first()

    @Test
    fun reactionWithoutShortcut_joinsTheGroupWithThatTitle() = runBlocking {
        repo.ingest(parsed(msg("Happy new year", sender = "Bob", key = "shortcut:42", title = "Family", isGroup = true)), T0)
        // A reaction notification: title = group name, no shortcut id, not marked as a group.
        repo.ingest(
            parsed(msg("Carol reacted to your message in Family", sender = "Family", ts = T0 + 1_000, key = "name:family", title = "Family")),
            T0 + 1_000,
        )
        val conversation = conversations().single()
        assertEquals("shortcut:42", conversation.conversationKey)
        assertEquals("Family", conversation.title)
        assertTrue(conversation.isGroup)
        assertEquals(2, conversation.messageCount)
    }

    @Test
    fun noShortcutChatWithThatTitle_keepsItsOwnConversation() = runBlocking {
        repo.ingest(parsed(msg("hi", key = "shortcut:42", title = "Family", isGroup = true)), T0)
        repo.ingest(parsed(msg("hello", ts = T0 + 1_000, key = "name:alice", title = "Alice")), T0 + 1_000)
        assertEquals(setOf("shortcut:42", "name:alice"), conversations().mapTo(HashSet()) { it.conversationKey })
    }

    @Test
    fun twoShortcutChatsWithThatTitle_areNotGuessedBetween() = runBlocking {
        repo.ingest(parsed(msg("one", key = "shortcut:1", title = "Ana")), T0)
        repo.ingest(parsed(msg("two", ts = T0 + 1, key = "shortcut:2", title = "Ana")), T0)
        repo.ingest(parsed(msg("Ana reacted to your message", ts = T0 + 2, key = "name:ana", title = "Ana")), T0)
        assertEquals(setOf("shortcut:1", "shortcut:2", "name:ana"), conversations().mapTo(HashSet()) { it.conversationKey })
    }

    @Test
    fun otherAppsChatsAreNotUsed() = runBlocking {
        repo.ingest(parsed(msg("hi", key = "shortcut:42", title = "Family", pkg = "com.other"), pkg = "com.other"), T0)
        repo.ingest(parsed(msg("hello", ts = T0 + 1, key = "name:family", title = "Family")), T0)
        assertEquals(2, conversations().size)
    }
}
