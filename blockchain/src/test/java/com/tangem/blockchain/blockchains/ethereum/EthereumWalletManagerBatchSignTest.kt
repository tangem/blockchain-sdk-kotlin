package com.tangem.blockchain.blockchains.ethereum

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.ethereum.network.EthereumNetworkProvider
import com.tangem.blockchain.blockchains.ethereum.txbuilder.EthereumCompiledTxInfo
import com.tangem.blockchain.blockchains.ethereum.txbuilder.EthereumTransactionBuilder
import com.tangem.blockchain.blockchains.ethereum.txbuilder.EthereumTransactionValidator
import com.tangem.blockchain.blockchains.mantle.MantleWalletManager
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.common.TransactionData
import com.tangem.blockchain.common.TransactionSender
import com.tangem.blockchain.common.TransactionSigner
import com.tangem.blockchain.common.Wallet
import com.tangem.blockchain.common.address.Address
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.pendingtransactions.PendingTransactionsProvider
import com.tangem.common.CompletionResult
import com.tangem.common.core.TangemSdkError
import com.tangem.operations.sign.SignData
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.math.BigDecimal
import java.math.BigInteger
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.kethereum.keccakshortcut.keccak
import org.komputing.khex.extensions.toHexString

/**
 * The builder is faked so that every artefact carries its nonce: a transaction with nonce `n` signs hash `[n]`, gets
 * signature `[n, n]` and becomes raw `[n, n, n]`. This pins which nonce, hash and signature end up in which raw.
 */
internal class EthereumWalletManagerBatchSignTest {

    private val networkProvider: EthereumNetworkProvider = mockk {
        coEvery { getPendingTxCount(ADDRESS) } returns Result.Success(PENDING_COUNT)
    }
    private val signer = FakeSigner()

    private val wallet = Wallet(
        blockchain = Blockchain.Ethereum,
        addresses = setOf(Address(ADDRESS)),
        publicKey = Wallet.PublicKey(seedKey = ByteArray(size = 65) { 1 }, derivationType = null),
        tokens = emptySet(),
    )

    private val transactionBuilder: EthereumTransactionBuilder = mockk {
        every { buildForSign(any()) } answers {
            val nonce = firstArg<TransactionData>().nonce()
            mockk<EthereumCompiledTxInfo> { every { hash } returns byteArrayOf(nonce) }
        }
        every { buildForSend(any(), any(), any()) } answers {
            val nonce = firstArg<TransactionData>().nonce()
            check(secondArg<ByteArray>().contentEquals(byteArrayOf(nonce, nonce))) { "Foreign signature" }
            raw(nonce)
        }
    }

    private val validator: EthereumTransactionValidator = mockk {
        coEvery { validate(any()) } returns kotlin.Result.success(Unit)
    }

    private val manager = EthereumWalletManager(
        wallet = wallet,
        transactionBuilder = transactionBuilder,
        networkProvider = networkProvider,
        supportsENS = false,
        pendingTransactionsProvider = mockk<PendingTransactionsProvider>(relaxed = true),
        ethereumTransactionValidator = validator,
    )

    @Test
    fun `GIVEN a batch WHEN signMultipleForBroadcast THEN it is signed once with consecutive nonces and not sent`() =
        runBlocking {
            // Act
            val actual = manager.signMultipleForBroadcast(listOf(transaction(), transaction(), transaction()), signer)

            // Assert
            val expected = listOf<Byte>(5, 6, 7).map { nonce ->
                EthereumSignedTransaction(
                    rawTransaction = raw(nonce).toHexString(),
                    txHash = raw(nonce).keccak().toHexString(),
                    nonce = BigInteger.valueOf(nonce.toLong()),
                )
            }
            assertThat((actual as Result.Success).data).containsExactlyElementsIn(expected).inOrder()
            assertThat(signer.batches).hasSize(1)
            coVerify(exactly = 0) { networkProvider.sendTransaction(any()) }
        }

    @Test
    fun `GIVEN a step with its own nonce WHEN signMultipleForBroadcast THEN the pending nonce replaces it`() =
        runBlocking {
            // Arrange
            val ownNonce = transaction().copy(extras = EthereumTransactionExtras(nonce = BigInteger.valueOf(42)))

            // Act
            val actual = manager.signMultipleForBroadcast(listOf(ownNonce), signer)

            // Assert
            assertThat((actual as Result.Success).data.single().nonce).isEqualTo(BigInteger.valueOf(PENDING_COUNT))
        }

    @Test
    fun `GIVEN the signer fails WHEN signMultipleForBroadcast THEN the batch fails`() = runBlocking {
        // Arrange
        val error = TangemSdkError.UserCancelled()
        signer.failure = error

        // Act
        val actual = manager.signMultipleForBroadcast(listOf(transaction(), transaction()), signer)

        // Assert
        assertThat((actual as Result.Failure).error).isEqualTo(BlockchainSdkError.WrappedTangemError(error))
    }

    @Test
    fun `GIVEN the pending count is unavailable WHEN signMultipleForBroadcast THEN nothing is signed`() = runBlocking {
        // Arrange
        coEvery { networkProvider.getPendingTxCount(ADDRESS) } returns
            Result.Failure(BlockchainSdkError.CustomError("timeout"))

        // Act
        val actual = manager.signMultipleForBroadcast(listOf(transaction()), signer)

        // Assert
        assertThat((actual as Result.Failure).error).isEqualTo(BlockchainSdkError.FailedToBuildTx)
        assertThat(signer.batches).isEmpty()
    }

    @Test
    fun `GIVEN a pending count WHEN getPendingNonce THEN it is the next nonce of the wallet address`() = runBlocking {
        // Act
        val actual = manager.getPendingNonce()

        // Assert
        assertThat((actual as Result.Success).data).isEqualTo(BigInteger.valueOf(PENDING_COUNT))
    }

    @Test
    fun `GIVEN the pending count is unavailable WHEN getPendingNonce THEN the provider error is returned`() =
        runBlocking {
            // Arrange
            val error = BlockchainSdkError.CustomError("timeout")
            coEvery { networkProvider.getPendingTxCount(ADDRESS) } returns Result.Failure(error)

            // Act
            val actual = manager.getPendingNonce()

            // Assert
            assertThat((actual as Result.Failure).error).isEqualTo(error)
        }

    @Test
    fun `GIVEN an invalid step WHEN signMultipleForBroadcast THEN nothing is signed`() = runBlocking {
        // Arrange
        coEvery { validator.validate(any()) } returns kotlin.Result.failure(BlockchainSdkError.FailedToBuildTx)

        // Act
        val actual = manager.signMultipleForBroadcast(listOf(transaction()), signer)

        // Assert
        assertThat((actual as Result.Failure).error).isEqualTo(BlockchainSdkError.FailedToBuildTx)
        assertThat(signer.batches).isEmpty()
    }

    @Test
    fun `GIVEN a compiled step WHEN signMultipleForBroadcast THEN it fails without signing`() = runBlocking {
        // Arrange
        val compiled = TransactionData.Compiled(value = TransactionData.Compiled.Data.RawString("{}"))

        // Act
        val actual = manager.signMultipleForBroadcast(listOf(transaction(), compiled), signer)

        // Assert
        assertThat((actual as Result.Failure).error).isEqualTo(BlockchainSdkError.FailedToBuildTx)
        assertThat(signer.batches).isEmpty()
    }

    @Test
    fun `GIVEN the builder rejects a step WHEN signMultipleForBroadcast THEN it fails without signing`() = runBlocking {
        // Arrange
        val error = BlockchainSdkError.CustomError("Fail to parse amount")
        every { transactionBuilder.buildForSign(any()) } throws error

        // Act
        val actual = manager.signMultipleForBroadcast(listOf(transaction()), signer)

        // Assert
        assertThat((actual as Result.Failure).error).isEqualTo(error)
        assertThat(signer.batches).isEmpty()
    }

    @Test
    fun `GIVEN no steps WHEN signMultipleForBroadcast THEN nothing is asked of the network or the signer`() =
        runBlocking {
            // Act
            val actual = manager.signMultipleForBroadcast(emptyList(), signer)

            // Assert
            assertThat((actual as Result.Success).data).isEmpty()
            assertThat(signer.batches).isEmpty()
            coVerify(exactly = 0) { networkProvider.getPendingTxCount(any()) }
        }

    @Test
    fun `GIVEN a network that signs one by one WHEN signMultipleForBroadcast THEN it is refused`() = runBlocking {
        // Arrange
        val mantle = MantleWalletManager(
            wallet = wallet,
            transactionBuilder = transactionBuilder,
            networkProvider = networkProvider,
        )

        // Act
        val actual = mantle.signMultipleForBroadcast(listOf(transaction()), signer)

        // Assert
        assertThat((actual as Result.Failure).error).isInstanceOf(BlockchainSdkError.UnsupportedOperation::class.java)
        assertThat(signer.batches).isEmpty()
    }

    @Test
    fun `GIVEN a batch WHEN sendMultiple THEN the signed steps are sent in nonce order`() = runBlocking {
        // Arrange
        val sent = mutableListOf<String>()
        coEvery { networkProvider.sendTransaction(capture(sent)) } returns Result.Success("0x")

        // Act
        val actual = manager.sendMultiple(listOf(transaction(), transaction()), signer, SEND_MODE)

        // Assert
        assertThat(sent).containsExactly(raw(5).toHexString(), raw(6).toHexString()).inOrder()
        val hashes = (actual as Result.Success).data.hashes
        assertThat(hashes).containsExactly(raw(5).keccak().toHexString(), raw(6).keccak().toHexString()).inOrder()
    }

    @Test
    fun `GIVEN the second step fails to build WHEN sendMultiple THEN nothing is sent`() = runBlocking {
        // Arrange
        every { transactionBuilder.buildForSend(match { it.nonce() == 6.toByte() }, any(), any()) } throws
            BlockchainSdkError.FailedToBuildTx

        // Act
        val actual = manager.sendMultiple(listOf(transaction(), transaction()), signer, SEND_MODE)

        // Assert
        assertThat((actual as Result.Failure).error).isEqualTo(BlockchainSdkError.FailedToBuildTx)
        coVerify(exactly = 0) { networkProvider.sendTransaction(any()) }
    }

    private fun TransactionData.nonce(): Byte {
        val extras = requireUncompiled().extras as? EthereumTransactionExtras
        return requireNotNull(extras?.nonce).toByte()
    }

    private fun raw(nonce: Byte) = byteArrayOf(nonce, nonce, nonce)

    private fun transaction() = TransactionData.Uncompiled(
        amount = Amount(value = BigDecimal.ONE, blockchain = Blockchain.Ethereum),
        fee = null,
        sourceAddress = ADDRESS,
        destinationAddress = RECIPIENT,
    )

    private class FakeSigner : TransactionSigner {

        val batches = mutableListOf<List<ByteArray>>()
        var failure: TangemSdkError? = null

        override suspend fun sign(
            hashes: List<ByteArray>,
            publicKey: Wallet.PublicKey,
        ): CompletionResult<List<ByteArray>> {
            failure?.let { return CompletionResult.Failure(it) }
            batches += hashes
            return CompletionResult.Success(hashes.map { byteArrayOf(it.single(), it.single()) })
        }

        override suspend fun sign(hash: ByteArray, publicKey: Wallet.PublicKey): CompletionResult<ByteArray> =
            error("A batch is signed in one call")

        override suspend fun sign(
            publicKey: Wallet.PublicKey,
            hashesProvider: suspend () -> List<ByteArray>,
        ): CompletionResult<List<ByteArray>> = sign(hashesProvider(), publicKey)

        override suspend fun multiSign(
            dataToSign: List<SignData>,
            publicKey: Wallet.PublicKey,
        ): CompletionResult<Map<ByteArray, ByteArray>> = error("Not used")
    }

    private companion object {
        const val ADDRESS = "0xe7411b2aB7b76a11ca0E6174697714983fC09Cb2"
        const val RECIPIENT = "0x1111111111111111111111111111111111111111"
        const val PENDING_COUNT = 5L
        val SEND_MODE = TransactionSender.MultipleTransactionSendMode.DEFAULT
    }
}