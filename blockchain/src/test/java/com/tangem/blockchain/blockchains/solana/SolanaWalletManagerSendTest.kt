package com.tangem.blockchain.blockchains.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.solana.RecordingTransactionSigner.Companion.AUTHORIZED
import com.tangem.blockchain.blockchains.solana.RecordingTransactionSigner.Companion.SIGNED
import com.tangem.blockchain.blockchains.solana.solanaj.model.SolanaBlockhashInfo
import com.tangem.blockchain.blockchains.solana.solanaj.rpc.SolanaRpcApi
import com.tangem.blockchain.blockchains.solana.solanaj.rpc.SolanaRpcClient
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainFeatureToggles
import com.tangem.blockchain.common.BlockchainSdkConfig
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.common.TransactionData
import com.tangem.blockchain.common.TransactionSender
import com.tangem.blockchain.common.Wallet
import com.tangem.blockchain.common.address.Address
import com.tangem.blockchain.common.di.DepsContainer
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.extensions.encodeBase58
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.math.BigDecimal

internal class SolanaWalletManagerSendTest {

    private val publicKey = ByteArray(32) { 0x11 }
    private val coSigner = ByteArray(32) { 0x55 }
    private val program = ByteArray(32) { 0x22 }
    private val staleBlockhash = ByteArray(32) { 0x44 }
    private val freshBlockhash = ByteArray(32) { 0x66 }
    private val signature = ByteArray(64) { 0x77 }

    private val events = mutableListOf<String>()
    private val sentTransactions = mutableListOf<ByteArray>()
    private val signer = RecordingTransactionSigner(events, signature)
    private val rpcApi: SolanaRpcApi = mockk {
        every { getLatestBlockhashInfo(any()) } answers {
            events += BLOCKHASH
            SolanaBlockhashInfo(blockhash = freshBlockhash.encodeBase58(), slot = 1, lastValidBlockHeight = 1)
        }
        every { sendSignedTransaction(any(), any(), any(), any()) } answers {
            events += SENT
            sentTransactions += firstArg<ByteArray>()
            "hash"
        }
    }
    private val rpcClient: SolanaRpcClient = mockk(relaxed = true) { every { api } returns rpcApi }
    private val walletManager = SolanaWalletManager(
        wallet = Wallet(
            blockchain = Blockchain.Solana,
            addresses = setOf(Address(publicKey.encodeBase58())),
            publicKey = Wallet.PublicKey(seedKey = publicKey, derivationType = null),
            tokens = emptySet(),
        ),
        providers = listOf(rpcClient),
    )

    init {
        DepsContainer.onInit(
            config = BlockchainSdkConfig(),
            featureToggles = BlockchainFeatureToggles(isYieldSupplyEnabled = false),
        )
    }

    @Test
    fun `GIVEN wallet is the only signer WHEN send THEN signs and sends with a fresh blockhash`() = runTest {
        // Act
        val result = walletManager.send(compiled(singleSignerTx()), signer)

        // Assert
        assertThat(result).isInstanceOf(Result.Success::class.java)
        assertThat(sentTransactions.single()).isEqualTo(signedSingleSignerTx(freshBlockhash))
    }

    @Test
    fun `GIVEN compiled tx WHEN send THEN fetches the blockhash after authorization`() = runTest {
        // Act
        walletManager.send(compiled(singleSignerTx()), signer)

        // Assert
        assertThat(events).containsExactly(AUTHORIZED, BLOCKHASH, SIGNED, SENT).inOrder()
    }

    @Test
    fun `GIVEN coin transfer WHEN send THEN fetches the blockhash after authorization and sends it`() = runTest {
        // Act
        val result = walletManager.send(coinTransfer(), signer)

        // Assert
        assertThat(result).isInstanceOf(Result.Success::class.java)
        assertThat(events).containsExactly(AUTHORIZED, BLOCKHASH, SIGNED, SENT).inOrder()
        assertThat(sentTransactions.single().containsSequence(freshBlockhash)).isTrue()
    }

    @Test
    fun `GIVEN blockhash fetch fails WHEN send THEN returns the fetch error without signing`() = runTest {
        // Arrange
        every { rpcApi.getLatestBlockhashInfo(any()) } throws IllegalStateException("node is down")

        // Act
        val result = walletManager.send(coinTransfer(), signer)

        // Assert
        assertThat((result as Result.Failure).error).isInstanceOf(BlockchainSdkError.Solana.Api::class.java)
        assertThat(events).containsExactly(AUTHORIZED)
        assertThat(sentTransactions).isEmpty()
    }

    @Test
    fun `GIVEN signer wraps the blockhash failure WHEN send THEN returns the fetch error`() = runTest {
        // Arrange
        every { rpcApi.getLatestBlockhashInfo(any()) } throws IllegalStateException("node is down")
        val wrappingSigner = RecordingTransactionSigner(events, signature, wrapsProviderErrors = true)

        // Act
        val result = walletManager.send(coinTransfer(), wrappingSigner)

        // Assert
        assertThat((result as Result.Failure).error).isInstanceOf(BlockchainSdkError.Solana.Api::class.java)
        assertThat(sentTransactions).isEmpty()
    }

    @Test
    fun `GIVEN co-signer WHEN send THEN sends the original blockhash without fetching one`() = runTest {
        // Arrange
        val transaction = twoSignerTx()

        // Act
        walletManager.send(compiled(transaction), signer)

        // Assert
        val expected = transaction.copyOf().also { signature.copyInto(it, destinationOffset = 1) }
        assertThat(sentTransactions.single()).isEqualTo(expected)
        verify(exactly = 0) { rpcApi.getLatestBlockhashInfo(any()) }
    }

    @Test
    fun `GIVEN several single-signer txs WHEN sendMultiple THEN every tx gets the fresh blockhash`() = runTest {
        // Act
        walletManager.sendMultiple(
            transactionDataList = listOf(compiled(singleSignerTx()), compiled(singleSignerTx())),
            signer = signer,
            sendMode = TransactionSender.MultipleTransactionSendMode.DEFAULT,
        )

        // Assert
        assertThat(sentTransactions).hasSize(2)
        sentTransactions.forEach { assertThat(it).isEqualTo(signedSingleSignerTx(freshBlockhash)) }
        assertThat(events).containsExactly(AUTHORIZED, BLOCKHASH, SIGNED, SENT, SENT).inOrder()
    }

    @Test
    fun `GIVEN wallet is the only signer WHEN prepareAndSign THEN signs the original message`() = runTest {
        // Arrange
        val transaction = singleSignerTx()

        // Act
        walletManager.prepareAndSign(compiled(transaction), signer)

        // Assert
        assertThat(signer.signedHashes.single()).isEqualTo(SolanaTransactionHelper.extractMessage(transaction))
        verify(exactly = 0) { rpcApi.getLatestBlockhashInfo(any()) }
    }

    @Test
    fun `GIVEN wallet slot already filled WHEN send THEN sends a fresh blockhash with the new signature`() = runTest {
        // Arrange
        val transaction = singleSignerTx().also { it[1] = 0x01 }

        // Act
        val result = walletManager.send(compiled(transaction), signer)

        // Assert
        assertThat(result).isInstanceOf(Result.Success::class.java)
        assertThat(sentTransactions.single()).isEqualTo(signedSingleSignerTx(freshBlockhash))
    }

    @Test
    fun `GIVEN durable nonce tx WHEN send THEN sends the nonce untouched without fetching a blockhash`() = runTest {
        // Arrange
        val transaction = durableNonceTx()

        // Act
        walletManager.send(compiled(transaction), signer)

        // Assert
        val expected = transaction.copyOf().also { signature.copyInto(it, destinationOffset = 1) }
        assertThat(sentTransactions.single()).isEqualTo(expected)
        verify(exactly = 0) { rpcApi.getLatestBlockhashInfo(any()) }
    }

    @Test
    fun `GIVEN sole signer is not the wallet WHEN send THEN fails without fetching a blockhash`() = runTest {
        // Arrange
        val transaction = singleSignerTx().also { coSigner.copyInto(it, destinationOffset = 69) }

        // Act
        val result = walletManager.send(compiled(transaction), signer)

        // Assert
        assertThat(result).isInstanceOf(Result.Failure::class.java)
        verify(exactly = 0) { rpcApi.getLatestBlockhashInfo(any()) }
    }

    @Test
    fun `GIVEN wallet is the only signer WHEN prepareForSend THEN signs the original blockhash`() = runTest {
        // Act
        val result = walletManager.prepareForSend(compiled(singleSignerTx()), signer)

        // Assert
        assertThat((result as Result.Success).data).isEqualTo(signedSingleSignerTx(staleBlockhash))
        verify(exactly = 0) { rpcApi.getLatestBlockhashInfo(any()) }
    }

    @Test
    fun `GIVEN wallet is the only signer WHEN prepareForSendMultiple THEN signs the original blockhash`() = runTest {
        // Act
        val result = walletManager.prepareForSendMultiple(listOf(compiled(singleSignerTx())), signer)

        // Assert
        assertThat((result as Result.Success).data.single()).isEqualTo(signedSingleSignerTx(staleBlockhash))
        verify(exactly = 0) { rpcApi.getLatestBlockhashInfo(any()) }
    }

    /** One unsigned slot + legacy message: header(1, 0, 1), [wallet, program], blockhash, ix(program=1, [0], 0x0A). */
    private fun singleSignerTx(blockhash: ByteArray = staleBlockhash): ByteArray = byteArrayOf(1) + ByteArray(64) +
        byteArrayOf(1, 0, 1, 2) + publicKey + program + blockhash +
        byteArrayOf(1, 1, 1, 0, 1, 0x0A)

    private fun signedSingleSignerTx(blockhash: ByteArray): ByteArray =
        singleSignerTx(blockhash).also { signature.copyInto(it, destinationOffset = 1) }

    /** Wallet slot unsigned, co-signer slot signed; legacy message: header(2, 0, 1), [wallet, coSigner, program]. */
    private fun twoSignerTx(): ByteArray = byteArrayOf(2) + ByteArray(64) + ByteArray(64) { 0x09 } +
        byteArrayOf(2, 0, 1, 3) + publicKey + coSigner + program + staleBlockhash +
        byteArrayOf(1, 2, 2, 0, 1, 1, 0x0A)

    /** One unsigned slot; first instruction is SystemProgram::AdvanceNonceAccount (program = zero key, data 04000000). */
    private fun durableNonceTx(): ByteArray = byteArrayOf(1) + ByteArray(64) +
        byteArrayOf(1, 0, 1, 2) + publicKey + ByteArray(32) + staleBlockhash +
        byteArrayOf(1, 1, 1, 0, 4, 0x04, 0x00, 0x00, 0x00)

    private fun compiled(transaction: ByteArray) =
        TransactionData.Compiled(value = TransactionData.Compiled.Data.Bytes(transaction))

    private fun coinTransfer() = TransactionData.Uncompiled(
        amount = Amount(BigDecimal("0.01"), Blockchain.Solana),
        fee = null,
        sourceAddress = publicKey.encodeBase58(),
        destinationAddress = coSigner.encodeBase58(),
    )

    private fun ByteArray.containsSequence(sequence: ByteArray): Boolean =
        (0..size - sequence.size).any { start -> sequence.indices.all { this[start + it] == sequence[it] } }

    private companion object {
        const val BLOCKHASH = "blockhash"
        const val SENT = "sent"
    }
}