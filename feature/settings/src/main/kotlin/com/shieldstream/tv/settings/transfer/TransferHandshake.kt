package com.shieldstream.tv.settings.transfer

import org.bouncycastle.crypto.agreement.jpake.JPAKEParticipant
import org.bouncycastle.crypto.agreement.jpake.JPAKERound1Payload
import org.bouncycastle.crypto.agreement.jpake.JPAKERound2Payload
import org.bouncycastle.crypto.agreement.jpake.JPAKERound3Payload
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.security.MessageDigest

/** Version 2 of the transfer protocol. The six-digit code is never put on the wire.
 * J-PAKE validates knowledge of the code before either side uses the derived session key.
 * Each instance belongs to exactly one attempt; never reuse it after a failure.
 */
internal class TransferHandshake(role: String, code: String) {
    init {
        require(role == SENDER || role == RECEIVER)
        require(code.length == 6 && code.all(Char::isDigit))
    }

    private val participant = JPAKEParticipant(role, code.toCharArray())
    private val peer = if (role == SENDER) RECEIVER else SENDER
    private var keyingMaterial: BigInteger? = null

    fun round1(): JSONObject = participant.createRound1PayloadToSend().let { payload ->
        envelope().put("id", payload.participantId)
            .put("x1", hex(payload.gx1)).put("x2", hex(payload.gx2))
            .put("p1", proof(payload.knowledgeProofForX1))
            .put("p2", proof(payload.knowledgeProofForX2))
    }

    fun acceptRound1(message: JSONObject) {
        checkEnvelope(message)
        participant.validateRound1PayloadReceived(
            JPAKERound1Payload(peer, number(message, "x1"), number(message, "x2"),
                readProof(message, "p1"), readProof(message, "p2")),
        )
    }

    fun round2(): JSONObject = participant.createRound2PayloadToSend().let { payload ->
        envelope().put("id", payload.participantId).put("a", hex(payload.a))
            .put("proof", proof(payload.knowledgeProofForX2s))
    }

    fun acceptRound2(message: JSONObject) {
        checkEnvelope(message)
        participant.validateRound2PayloadReceived(
            JPAKERound2Payload(peer, number(message, "a"), readProof(message, "proof")),
        )
        keyingMaterial = participant.calculateKeyingMaterial()
    }

    fun confirmation(): JSONObject = participant.createRound3PayloadToSend(checkNotNull(keyingMaterial)).let { payload ->
        envelope().put("id", payload.participantId).put("tag", hex(payload.macTag))
    }

    fun acceptConfirmation(message: JSONObject) {
        checkEnvelope(message)
        participant.validateRound3PayloadReceived(
            JPAKERound3Payload(peer, parseNumber(message.getString("tag"), allowNegative = true)), checkNotNull(keyingMaterial),
        )
    }

    /** High-entropy password for the existing PBKDF2/AES-GCM backup format. Only use after confirmation. */
    fun sessionPassword(): String {
        check(participant.state == JPAKEParticipant.STATE_ROUND_3_VALIDATED)
        val key = checkNotNull(keyingMaterial).toByteArray()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("Bambi transfer v2 backup".toByteArray(Charsets.UTF_8) + key)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun envelope() = JSONObject().put("version", VERSION)

    private fun checkEnvelope(message: JSONObject) {
        require(message.optInt("version") == VERSION && message.optString("id") == peer) {
            "Incompatible transfer protocol"
        }
    }

    private fun hex(value: BigInteger) = value.toString(16)
    private fun proof(values: Array<BigInteger>) = JSONArray().put(hex(values[0])).put(hex(values[1]))
    private fun number(message: JSONObject, field: String) = parseNumber(message.getString(field))
    private fun readProof(message: JSONObject, field: String): Array<BigInteger> {
        val values = message.getJSONArray(field)
        require(values.length() == 2)
        return arrayOf(parseNumber(values.getString(0)), parseNumber(values.getString(1)))
    }

    private fun parseNumber(value: String, allowNegative: Boolean = false): BigInteger {
        val digits = if (allowNegative) value.removePrefix("-") else value
        require(digits.isNotEmpty() && digits.length <= 768 && digits.all { it in '0'..'9' || it in 'a'..'f' })
        return BigInteger(value, 16)
    }

    private companion object {
        const val VERSION = 2
        const val SENDER = "sender"
        const val RECEIVER = "receiver"
    }
}
