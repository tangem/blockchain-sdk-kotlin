package com.tangem.blockchain.blockchains.solana.solanaj.core

import org.bitcoinj.core.Base58
import org.p2p.solanaj.core.Account
import org.p2p.solanaj.core.PublicKey
import org.p2p.solanaj.core.Transaction

/**
[REDACTED_AUTHOR]
 */
class SolanaTransaction(
    feePayerPublicKey: PublicKey,
) : Transaction(SolanaMessage(feePayerPublicKey)) {

    @Deprecated("Instead, use getDataForSign and then addSignedDataSignature before submitting the transaction.")
    override fun sign(signer: Account?) {
        throw UnsupportedOperationException()
    }

    @Deprecated("Instead, use getDataForSign and then addSignedDataSignature before submitting the transaction.")
    override fun sign(signers: List<Account>) {
        throw UnsupportedOperationException()
    }

    fun setSerializedMessage(serializedMessage: ByteArray) {
        this.serializedMessage = serializedMessage
    }

    fun getSerializedMessage(): ByteArray {
        serializedMessage = message.serialize()
        return serializedMessage
    }

    /**
     * Wire bytes with every signature slot empty: solanaj serializes only signatures it already holds, so the slots
     * are reserved by hand. Their count is the first byte of the header — true for the legacy messages the builder
     * compiles, not for v0, which opens with a `0x80` prefix.
     */
    fun getUnsignedWireBytes(): ByteArray {
        val message = getSerializedMessage()
        val signatureCount = message.first().toInt() and BYTE_MASK

        return byteArrayOf(signatureCount.toByte()) + ByteArray(signatureCount * SIGNATURE_LENGTH) + message
    }

    fun addSignedDataSignature(signedSignature: ByteArray) {
        signatures.add(Base58.encode(signedSignature))
    }

    private companion object {
        const val SIGNATURE_LENGTH = 64
        const val BYTE_MASK = 0xFF
    }
}