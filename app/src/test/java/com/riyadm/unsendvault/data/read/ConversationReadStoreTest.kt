package com.riyadm.unsendvault.data.read

import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import com.riyadm.unsendvault.core.model.Conversation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ConversationReadStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun tearDown() = scope.cancel()

    private var now = 1_000L

    private fun store(name: String) = DataStoreConversationReadStore(
        PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = scope,
            produceFile = { File(tmp.root, "$name.preferences_pb") },
        ),
        clock = { now },
    )

    private fun conversation(id: Long, lastMessageAt: Long, createdAt: Long = 0) =
        Conversation(id, "pkg", "App", "key$id", "Chat $id", false, lastMessageAt, 1, "text", createdAt)

    @Test
    fun nothingIsUnreadBeforeTheStoreIsRead() {
        assertFalse(ReadMarks.NONE.isUnread(conversation(1, lastMessageAt = Long.MAX_VALUE)))
    }

    @Test
    fun existingChatsStartReadAndNewMessagesMakeThemUnread() = runBlocking {
        val store = store("a")
        val marks = store.marks.first()
        assertEquals(1_000L, marks.since)
        assertFalse(marks.isUnread(conversation(1, lastMessageAt = 900)))
        assertTrue(marks.isUnread(conversation(1, lastMessageAt = 1_100)))
    }

    @Test
    fun openingAChatMarksItRead() = runBlocking {
        val store = store("b")
        store.marks.first()
        now = 2_000L
        store.markRead(1)
        val marks = store.marks.first()
        assertFalse(marks.isUnread(conversation(1, lastMessageAt = 1_500)))
        assertTrue(marks.isUnread(conversation(1, lastMessageAt = 2_500)))
        // Other chats are not affected.
        assertTrue(marks.isUnread(conversation(2, lastMessageAt = 1_500)))
    }

    @Test
    fun aMessageTimeInTheFutureIsCoveredByTheMark() = runBlocking {
        val store = store("c")
        store.markRead(1, lastMessageAt = 5_000)
        assertFalse(store.marks.first().isUnread(conversation(1, lastMessageAt = 5_000)))
    }

    @Test
    fun aMarkNeverMovesBack() = runBlocking {
        val store = store("d")
        now = 3_000L
        store.markRead(1)
        now = 2_000L
        store.markRead(1)
        assertEquals(3_000L, store.marks.first().readAt[1])
    }

    @Test
    fun aMarkFromBeforeTheConversationExistedIsIgnored() = runBlocking {
        // Same id after a vault reset: the old mark is older than the new conversation.
        val marks = ReadMarks(since = 1_000, readAt = mapOf(1L to 2_000L))
        assertTrue(marks.isUnread(conversation(1, lastMessageAt = 3_500, createdAt = 3_000)))
        assertFalse(marks.isUnread(conversation(1, lastMessageAt = 1_500, createdAt = 1_200)))
    }

    @Test
    fun unreadIds() {
        val marks = ReadMarks(since = 1_000, readAt = mapOf(2L to 5_000L))
        val ids = marks.unreadIds(listOf(conversation(1, 2_000), conversation(2, 4_000), conversation(3, 500)))
        assertEquals(setOf(1L), ids)
    }
}
