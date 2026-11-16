package com.tangem.blockchain.blockchains.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.extensions.Result
import org.junit.Test

internal class SolanaTransactionHelperPrependFeePayerTest {

    private val user = ByteArray(32) { 0x11 }
    private val program = ByteArray(32) { 0x22 }
    private val oldBlockhash = ByteArray(32) { 0x33 }
    private val newBlockhash = ByteArray(32) { 0x44 }
    private val feePayer = ByteArray(32) { 0xAA.toByte() }
    private val lookupTable = ByteArray(32) { 0x55 }

    @Test
    fun `GIVEN legacy single-signer tx WHEN prependFeePayer THEN fee payer first, indexes shifted, blockhash replaced`() {
        val tx = unsignedTx(legacyMessage(accountIndexes = byteArrayOf(0)), signatureCount = 1)

        val result = SolanaTransactionHelper.prependFeePayer(tx, feePayer, newBlockhash)

        val expected = byteArrayOf(2) + ByteArray(128) +
            byteArrayOf(2, 0, 1) + byteArrayOf(3) + feePayer + user + program + newBlockhash +
            byteArrayOf(1) + byteArrayOf(2) + byteArrayOf(1, 1) + byteArrayOf(1, 0x0A)
        assertThat((result as Result.Success).data).isEqualTo(expected)
    }

    @Test
    fun `GIVEN v0 tx with lookup table WHEN prependFeePayer THEN loaded indexes shifted and lookups kept`() {
        val lookups = byteArrayOf(1) + lookupTable + byteArrayOf(1, 5) + byteArrayOf(1, 0)
        val message = byteArrayOf(0x80.toByte()) + legacyMessage(accountIndexes = byteArrayOf(0, 2)) + lookups
        val tx = unsignedTx(message, signatureCount = 1)

        val result = SolanaTransactionHelper.prependFeePayer(tx, feePayer, newBlockhash)

        val expected = byteArrayOf(2) + ByteArray(128) +
            byteArrayOf(0x80.toByte()) + byteArrayOf(2, 0, 1) + byteArrayOf(3) + feePayer + user + program +
            newBlockhash + byteArrayOf(1) + byteArrayOf(2) + byteArrayOf(2, 1, 3) + byteArrayOf(1, 0x0A) + lookups
        assertThat((result as Result.Success).data).isEqualTo(expected)
    }

    @Test
    fun `GIVEN tx with non-zero signature WHEN prependFeePayer THEN GaslessTransactionAlreadySigned`() {
        val tx = byteArrayOf(1) + ByteArray(64) { 0x01 } + legacyMessage(accountIndexes = byteArrayOf(0))

        val result = SolanaTransactionHelper.prependFeePayer(tx, feePayer, newBlockhash)

        assertThat((result as Result.Failure).error)
            .isEqualTo(BlockchainSdkError.Solana.GaslessTransactionAlreadySigned)
    }

    @Test
    fun `GIVEN fee payer already among keys WHEN prependFeePayer THEN GaslessFeePayerAlreadyPresent`() {
        val tx = unsignedTx(legacyMessage(accountIndexes = byteArrayOf(0)), signatureCount = 1)

        val result = SolanaTransactionHelper.prependFeePayer(tx, program, newBlockhash)

        assertThat((result as Result.Failure).error).isEqualTo(BlockchainSdkError.Solana.GaslessFeePayerAlreadyPresent)
    }

    @Test
    fun `GIVEN message over 931 bytes WHEN prependFeePayer THEN GaslessMessageTooLarge`() {
        val message = legacyMessage(accountIndexes = byteArrayOf(0), data = ByteArray(900))
        val tx = unsignedTx(message, signatureCount = 1)
        assertThat(message.size).isGreaterThan(SolanaTransactionHelper.MAX_GASLESS_MESSAGE_SIZE)

        val result = SolanaTransactionHelper.prependFeePayer(tx, feePayer, newBlockhash)

        assertThat((result as Result.Failure).error).isEqualTo(BlockchainSdkError.Solana.GaslessMessageTooLarge)
    }

    @Test
    fun `GIVEN v1 message WHEN prependFeePayer THEN UnsupportedMessageVersion`() {
        val tx = unsignedTx(byteArrayOf(0x81.toByte()) + legacyMessage(accountIndexes = byteArrayOf(0)), 1)

        val result = SolanaTransactionHelper.prependFeePayer(tx, feePayer, newBlockhash)

        assertThat((result as Result.Failure).error).isEqualTo(BlockchainSdkError.Solana.UnsupportedMessageVersion)
    }

    @Test
    fun `GIVEN account index 255 WHEN prependFeePayer THEN failure`() {
        val tx = unsignedTx(legacyMessage(accountIndexes = byteArrayOf(0xFF.toByte())), signatureCount = 1)

        val result = SolanaTransactionHelper.prependFeePayer(tx, feePayer, newBlockhash)

        assertThat(result).isInstanceOf(Result.Failure::class.java)
    }

    /** header(1 signer, 0, 1 readonly unsigned) + [user, program] + blockhash + 1 ix(program=1, accounts, data). */
    private fun legacyMessage(accountIndexes: ByteArray, data: ByteArray = byteArrayOf(0x0A)): ByteArray =
        byteArrayOf(1, 0, 1) + byteArrayOf(2) + user + program + oldBlockhash +
            byteArrayOf(1) + byteArrayOf(1) + shortVec(accountIndexes.size) + accountIndexes +
            shortVec(data.size) + data

    @Test
    fun `GIVEN rewritten single-signer tx WHEN requiredSignerCount THEN counts fee payer and wallet`() {
        val tx = unsignedTx(legacyMessage(accountIndexes = byteArrayOf(0)), signatureCount = 1)
        val rewritten = (SolanaTransactionHelper.prependFeePayer(tx, feePayer, newBlockhash) as Result.Success).data

        assertThat(SolanaTransactionHelper.requiredSignerCount(tx)).isEqualTo(1)
        assertThat(SolanaTransactionHelper.requiredSignerCount(rewritten)).isEqualTo(2)
    }

    @Test
    fun `GIVEN malformed tx WHEN requiredSignerCount THEN zero`() {
        assertThat(SolanaTransactionHelper.requiredSignerCount(ByteArray(0))).isEqualTo(0)
        val truncatedTx = byteArrayOf(1) + ByteArray(64) + byteArrayOf(1)
        assertThat(SolanaTransactionHelper.requiredSignerCount(truncatedTx)).isEqualTo(0)
    }

    private fun unsignedTx(message: ByteArray, signatureCount: Int): ByteArray =
        byteArrayOf(signatureCount.toByte()) + ByteArray(signatureCount * 64) + message

    private fun shortVec(value: Int): ByteArray = org.p2p.solanaj.utils.ShortvecEncoding.encodeLength(value)
}