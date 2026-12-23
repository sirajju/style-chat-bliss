package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test

class GroupSettingsTest {
    private val owner = Member("1", "Alice", true, true, "")
    private val peer = Member("2", "Bob", false, false, "")
    private val otherAdmin = peer.copy(admin = true)

    @Test fun requireSuccessorWhenOtherMembersRemain() {
        assertFalse(canLeaveGroup(listOf(owner, peer)))
        assertTrue(canLeaveGroup(listOf(owner, otherAdmin)))
        assertTrue(canLeaveGroup(listOf(owner)))
        assertTrue(canLeaveGroup(listOf(owner.copy(admin = false), otherAdmin)))
        assertFalse(canLeaveGroup(listOf(peer)))
    }

    @Test fun rolesAndSelfProtection() {
        val members = listOf(owner, peer)
        assertTrue(canManage(members, peer, "promote"))
        assertFalse(canManage(members, peer, "demote"))
        assertTrue(canManage(listOf(owner, otherAdmin), otherAdmin, "demote"))
        assertTrue(canManage(members, peer, "remove"))
        assertFalse(canManage(members, owner, "remove"))
        assertFalse(canManage(members, owner, "demote"))
    }

    @Test fun rejectStaleConfirmations() {
        assertFalse(canManage(listOf(owner), peer, "remove"))
        assertFalse(canManage(listOf(owner, otherAdmin), peer, "promote"))
        assertFalse(canManage(listOf(owner.copy(admin = false), peer), peer, "remove"))
        assertFalse(canManage(listOf(owner, peer), null, "remove"))
    }

    @Test fun invitationsRespectAvailableSeats() {
        val one = groupEmails("ALICE@example.test, alice@example.test")
        assertTrue(validInvites(one, 99))
        assertFalse(validInvites(one, 100))
        assertFalse(validInvites(one + "bob@example.test", 99))
        assertFalse(validInvites(emptyList(), 1))
        for (address in listOf("@domain", "user@", "a@b@c", "no-domain"))
            assertFalse(validInvites(listOf(address), 1))
    }
}
