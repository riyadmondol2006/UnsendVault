package com.riyadm.unsendvault.capture.adapter

import com.riyadm.unsendvault.capture.Fixtures.T0
import com.riyadm.unsendvault.capture.Fixtures.msg
import com.riyadm.unsendvault.capture.Fixtures.snapshot
import com.riyadm.unsendvault.capture.NotificationSnapshot
import com.riyadm.unsendvault.capture.parser.CapturePlaceholders
import com.riyadm.unsendvault.capture.parser.ParseOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Shapes taken from real Viber notifications (names replaced): every message has a sender, and
 * `android.selfDisplayName` holds the conversation's first sender rather than the device owner. Handled by the
 * generic unreliable-self-name rule in GenericNotificationParser, not by a Viber-specific adapter.
 */
class ViberAdapterTest {
    private val registry = AdapterRegistry.createDefault(CapturePlaceholders())
    private val you = CapturePlaceholders().selfSender
    private val viber = KnownApps.VIBER

    private fun parsed(s: NotificationSnapshot): ParseOutcome.Parsed {
        val result = registry.parse(s)
        assertEquals("viber", result.adapterId)
        return result.outcome as ParseOutcome.Parsed
    }

    @Test
    fun oneToOne_senderEqualToSelfDisplayName_isTheContact_notYou() {
        val p = parsed(
            snapshot(
                packageName = viber,
                title = "Alex Rivera",
                selfName = "Alex Rivera",
                shortcutId = "17;0;0;abc;3",
                messages = listOf(msg("Alex Rivera", "Hi", T0), msg("Alex Rivera", "Are you there?", T0 + 40_000)),
            ),
        )
        assertEquals(listOf("Alex Rivera", "Alex Rivera"), p.messages.map { it.sender })
        assertTrue(p.messages.none { it.sender == you })
        assertFalse(p.messages.first().isGroup)
    }

    @Test
    fun group_firstSenderIsNotYou_andSecondSenderKeepsName() {
        val p = parsed(
            snapshot(
                packageName = viber,
                title = "Book club: Sam Lee",
                conversationTitle = "Book club",
                isGroupConversation = true,
                selfName = "Alex Rivera",
                shortcutId = "25;123;1;;3",
                messages = listOf(
                    msg("Alex Rivera", "Hi all", T0),
                    msg("Alex Rivera", "Meeting at 6?", T0 + 30_000),
                    msg("Sam Lee", "Yes", T0 + 60_000),
                ),
            ),
        )
        assertEquals(listOf("Alex Rivera", "Alex Rivera", "Sam Lee"), p.messages.map { it.sender })
        assertTrue(p.messages.all { it.isGroup })
        assertEquals(setOf("Book club"), p.messages.map { it.conversationTitle }.toSet())
    }

    @Test
    fun messageWithoutSender_isStillTheUsersOwn() {
        val p = parsed(
            snapshot(
                packageName = viber,
                title = "Alex Rivera",
                selfName = "Alex Rivera",
                messages = listOf(msg("Alex Rivera", "Hi", T0), msg(null, "Hello back", T0 + 10_000)),
            ),
        )
        assertEquals(listOf("Alex Rivera", you), p.messages.map { it.sender })
    }

    @Test
    fun conversationKey_usesShortcut() {
        val s = snapshot(
            packageName = viber,
            title = "Alex Rivera",
            selfName = "Alex Rivera",
            shortcutId = "17;0;0;abc;3",
            messages = listOf(msg("Alex Rivera", "Hi", T0)),
        )
        assertEquals("shortcut:17;0;0;abc;3", parsed(s).messages.single().conversationKey)
    }

    @Test
    fun repostAfterSecondMember_keepsFirstSendersName() {
        // The same group notification re-posted after a second member wrote: the first sender must keep their name,
        // otherwise the earlier rows would be stored again under the self label.
        val p = parsed(
            snapshot(
                packageName = viber,
                title = "Book club: Sam Lee",
                conversationTitle = "Book club",
                isGroupConversation = true,
                selfName = "Alex Rivera",
                messages = listOf(msg("Alex Rivera", "Hi all", T0), msg("Sam Lee", "Yes", T0 + 60_000)),
            ),
        )
        assertEquals(listOf("Alex Rivera", "Sam Lee"), p.messages.map { it.sender })
    }
}
