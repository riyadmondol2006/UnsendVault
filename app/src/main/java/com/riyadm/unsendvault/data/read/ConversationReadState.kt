package com.riyadm.unsendvault.data.read

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.riyadm.unsendvault.core.model.Conversation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import java.io.IOException

/**
 * When each chat was last opened in UnsendVault, to show chats with newer messages as unread.
 *
 * Holds only conversation ids and times (no titles, keys or text), in its own DataStore file. A chat with no mark is
 * compared with [ReadMarks.since], the first time this was used, so an existing archive starts out read.
 */
data class ReadMarks(
    /** First use; chats not opened since are unread only if they got a message after this. 0 = not started yet. */
    val since: Long = 0,
    /** Conversation id to the time it was last read. */
    val readAt: Map<Long, Long> = emptyMap(),
) {
    fun isUnread(conversation: Conversation): Boolean {
        if (since == 0L) return false
        // A mark older than the conversation belongs to an earlier chat with the same id (vault reset), so it is ignored.
        val read = readAt[conversation.id]?.takeIf { it >= conversation.createdAt } ?: since
        return conversation.lastMessageAt > read
    }

    fun unreadIds(conversations: List<Conversation>): Set<Long> =
        conversations.filterTo(ArrayList()) { isUnread(it) }.mapTo(HashSet()) { it.id }

    companion object {
        /** Before the store is read: nothing is shown as unread. */
        val NONE = ReadMarks()
    }
}

interface ConversationReadStore {
    val marks: Flow<ReadMarks>

    /** The chat was shown: everything in it up to now (or [lastMessageAt], if later) is read. */
    suspend fun markRead(conversationId: Long, lastMessageAt: Long = 0)
}

/** Process-wide Preferences DataStore "conversation_reads". A corrupt file is replaced with an empty one. */
val Context.conversationReadDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "conversation_reads",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class DataStoreConversationReadStore(
    private val dataStore: DataStore<Preferences>,
    private val clock: () -> Long = System::currentTimeMillis,
) : ConversationReadStore {

    override val marks: Flow<ReadMarks> = dataStore.data
        .onStart { ensureStarted() }
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map(::read)
        .distinctUntilChanged()

    override suspend fun markRead(conversationId: Long, lastMessageAt: Long) {
        val now = clock()
        val at = maxOf(now, lastMessageAt)
        dataStore.edit { p ->
            if (p[SINCE] == null) p[SINCE] = now
            val key = keyOf(conversationId)
            if ((p[key] ?: 0L) < at) p[key] = at
        }
    }

    private suspend fun ensureStarted() {
        try {
            dataStore.edit { p -> if (p[SINCE] == null) p[SINCE] = clock() }
        } catch (e: IOException) {
            // Read below falls back to "nothing unread".
        }
    }

    private fun read(p: Preferences): ReadMarks {
        val readAt = HashMap<Long, Long>()
        p.asMap().forEach { (key, value) ->
            if (key.name.startsWith(PREFIX) && value is Long) key.name.removePrefix(PREFIX).toLongOrNull()?.let { readAt[it] = value }
        }
        return ReadMarks(since = p[SINCE] ?: 0L, readAt = readAt)
    }

    private companion object {
        val SINCE = longPreferencesKey("since")
        const val PREFIX = "c"
        fun keyOf(id: Long) = longPreferencesKey("$PREFIX$id")
    }
}
