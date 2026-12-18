package com.shieldstream.tv.settings.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TransferHandshakeTest {
    @Test
    fun `both sides agree on a fresh session password without sending the code`() {
        val first = pair("472819", "472819")
        val second = pair("472819", "472819")
        assertEquals(first.first.sessionPassword(), first.second.sessionPassword())
        assertNotEquals(first.first.sessionPassword(), second.first.sessionPassword())
        assertEquals(64, first.first.sessionPassword().length)
    }

    @Test
    fun `wrong code cannot pass mutual confirmation`() {
        val (sender, receiver) = exchangeUntilConfirmation("472819", "472820")
        val senderProof = sender.confirmation()
        val receiverProof = receiver.confirmation()
        assertThrows(Exception::class.java) { receiver.acceptConfirmation(senderProof) }
        assertThrows(Exception::class.java) { sender.acceptConfirmation(receiverProof) }
        assertThrows(IllegalStateException::class.java) { sender.sessionPassword() }
    }

    @Test
    fun `tampered pairing data is rejected before backup export`() {
        val sender = TransferHandshake("sender", "472819")
        val receiver = TransferHandshake("receiver", "472819")
        val senderHello = sender.round1()
        receiver.round1()
        senderHello.put("x1", "0")
        assertThrows(Exception::class.java) { receiver.acceptRound1(senderHello) }
        assertThrows(IllegalStateException::class.java) { receiver.sessionPassword() }
    }

    private fun pair(senderCode: String, receiverCode: String): Pair<TransferHandshake, TransferHandshake> {
        val (sender, receiver) = exchangeUntilConfirmation(senderCode, receiverCode)
        val senderProof = sender.confirmation()
        val receiverProof = receiver.confirmation()
        sender.acceptConfirmation(receiverProof)
        receiver.acceptConfirmation(senderProof)
        return sender to receiver
    }

    private fun exchangeUntilConfirmation(senderCode: String, receiverCode: String): Pair<TransferHandshake, TransferHandshake> {
        val sender = TransferHandshake("sender", senderCode)
        val receiver = TransferHandshake("receiver", receiverCode)
        val senderHello = sender.round1()
        val receiverHello = receiver.round1()
        sender.acceptRound1(receiverHello)
        receiver.acceptRound1(senderHello)
        val senderRound2 = sender.round2()
        val receiverRound2 = receiver.round2()
        sender.acceptRound2(receiverRound2)
        receiver.acceptRound2(senderRound2)
        return sender to receiver
    }
}
