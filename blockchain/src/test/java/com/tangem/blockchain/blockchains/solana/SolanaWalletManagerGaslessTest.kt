package com.tangem.blockchain.blockchains.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessInstructionRule
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessSimulation
import com.tangem.blockchain.blockchains.solana.solanaj.model.SimulatedTransaction
import com.tangem.blockchain.blockchains.solana.solanaj.rpc.SolanaRpcApi
import com.tangem.blockchain.blockchains.solana.solanaj.rpc.SolanaRpcClient
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainFeatureToggles
import com.tangem.blockchain.common.BlockchainSdkConfig
import com.tangem.blockchain.common.TransactionData
import com.tangem.blockchain.common.TransactionSigner
import com.tangem.blockchain.common.Wallet
import com.tangem.blockchain.common.address.Address
import com.tangem.blockchain.common.di.DepsContainer
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.extensions.encodeBase58
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.bitcoinj.core.Base58
import org.p2p.solanaj.rpc.types.config.Commitment
import org.junit.Test

internal class SolanaWalletManagerGaslessTest {

    private val publicKey = ByteArray(32) { 0x11 }
    private val program = ByteArray(32) { 0x22 }
    private val feePayer = ByteArray(32) { 0x33 }.encodeBase58()
    private val signer: TransactionSigner = mockk()
    private val rpcApi: SolanaRpcApi = mockk()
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
    fun `GIVEN uncompiled transaction WHEN signGaslessTransaction THEN failure without signing`() = runTest {
        val uncompiled = TransactionData.Uncompiled(
            amount = Amount(Blockchain.Solana),
            fee = null,
            sourceAddress = publicKey.encodeBase58(),
            destinationAddress = publicKey.encodeBase58(),
        )

        val result = walletManager.signGaslessTransaction(
            transactionData = uncompiled,
            feePayer = "FeePayer",
            signer = signer,
            instructionRules = emptyList(),
        )

        assertThat(result).isInstanceOf(Result.Failure::class.java)
        coVerify(exactly = 0) { signer.sign(any<ByteArray>(), any()) }
    }

    @Test
    fun `GIVEN node simulates without error WHEN simulateGaslessTransaction THEN succeeded`() = runTest {
        every { rpcApi.simulateTransaction(any<ByteArray>(), any<Commitment>()) } returns simulation(err = null)

        val result = walletManager.simulateGaslessTransaction(
            compiled(providerTx()),
            feePayer,
            instructionRules = emptyList(),
        )

        assertThat((result as Result.Success).data).isEqualTo(SolanaGaslessSimulation.Succeeded)
    }

    @Test
    fun `GIVEN node reports error WHEN simulateGaslessTransaction THEN failed with logs`() = runTest {
        val logs = listOf("Program 11111111111111111111111111111111 failed: custom program error: 0x1")
        every { rpcApi.simulateTransaction(any<ByteArray>(), any<Commitment>()) } returns simulation(err = "InstructionError", logs = logs)

        val result = walletManager.simulateGaslessTransaction(
            compiled(providerTx()),
            feePayer,
            instructionRules = emptyList(),
        )

        assertThat((result as Result.Success).data)
            .isEqualTo(SolanaGaslessSimulation.Failed(error = "InstructionError", logs = logs))
    }

    @Test
    fun `GIVEN node simulates WHEN simulateGaslessTransaction THEN fee payer leads the simulated tx`() = runTest {
        var simulated = ByteArray(0)
        every { rpcApi.simulateTransaction(any<ByteArray>(), any<Commitment>()) } answers {
            simulated = firstArg()
            simulation(err = null)
        }

        walletManager.simulateGaslessTransaction(compiled(providerTx()), feePayer, instructionRules = emptyList())

        assertThat(SolanaTransactionHelper.requiredSignerCount(simulated)).isEqualTo(2)
        assertThat(SolanaTransactionHelper.isRequiredSigner(simulated, publicKey)).isTrue()
    }

    @Test
    fun `GIVEN provider tx already signed WHEN simulateGaslessTransaction THEN failed without node call`() = runTest {
        val signed = providerTx().also { it[1] = 1 }

        val result = walletManager.simulateGaslessTransaction(
            compiled(signed),
            feePayer,
            instructionRules = emptyList(),
        )

        assertThat((result as Result.Success).data).isInstanceOf(SolanaGaslessSimulation.Failed::class.java)
        verify(exactly = 0) { rpcApi.simulateTransaction(any<ByteArray>(), any<Commitment>()) }
    }

    @Test
    fun `GIVEN node unreachable WHEN simulateGaslessTransaction THEN failure`() = runTest {
        every { rpcApi.simulateTransaction(any<ByteArray>(), any<Commitment>()) } throws IllegalStateException("timeout")

        val result = walletManager.simulateGaslessTransaction(
            compiled(providerTx()),
            feePayer,
            instructionRules = emptyList(),
        )

        assertThat(result).isInstanceOf(Result.Failure::class.java)
    }

    @Test
    fun `GIVEN ATA rules WHEN simulateGaslessTransaction THEN node gets the ATA paid by the fee payer`() = runTest {
        var simulated = ByteArray(0)
        every { rpcApi.simulateTransaction(any<ByteArray>(), any<Commitment>()) } answers {
            simulated = firstArg()
            simulation(err = null)
        }

        walletManager.simulateGaslessTransaction(
            compiled(ataCreateTx()),
            feePayer,
            instructionRules = SolanaGaslessInstructionRule.ASSOCIATED_TOKEN_ACCOUNT,
        )

        assertThat(simulated[simulated.size - ATA_PAYER_OFFSET_FROM_END]).isEqualTo(0.toByte())
    }

    @Test
    fun `GIVEN no rules WHEN simulateGaslessTransaction THEN node gets the ATA paid by the wallet`() = runTest {
        var simulated = ByteArray(0)
        every { rpcApi.simulateTransaction(any<ByteArray>(), any<Commitment>()) } answers {
            simulated = firstArg()
            simulation(err = null)
        }

        walletManager.simulateGaslessTransaction(compiled(ataCreateTx()), feePayer, instructionRules = emptyList())

        assertThat(simulated[simulated.size - ATA_PAYER_OFFSET_FROM_END]).isEqualTo(1.toByte())
    }

    @Test
    fun `GIVEN rent rewrite fails WHEN simulateGaslessTransaction THEN failed without node call`() = runTest {
        // Lookups are copied verbatim by the fee payer rewrite, so only the rent rewrite sees the trailing byte
        val legacyMessage = providerTx().drop(65).toByteArray()
        val transaction = byteArrayOf(1) + ByteArray(64) + byteArrayOf(0x80.toByte()) + legacyMessage + byteArrayOf(0, 1)

        val result = walletManager.simulateGaslessTransaction(
            compiled(transaction),
            feePayer,
            instructionRules = SolanaGaslessInstructionRule.ASSOCIATED_TOKEN_ACCOUNT,
        )

        assertThat((result as Result.Success).data).isInstanceOf(SolanaGaslessSimulation.Failed::class.java)
        verify(exactly = 0) { rpcApi.simulateTransaction(any<ByteArray>(), any<Commitment>()) }
    }

    /**
     * One unsigned slot + legacy message: header(1, 0, 4), [wallet, ata, mint, system, token, ata program], blockhash,
     * ix(program=5, [wallet, ata, wallet, mint, system, token], CreateIdempotent).
     */
    private fun ataCreateTx(): ByteArray = byteArrayOf(1) + ByteArray(64) +
        byteArrayOf(1, 0, 4, 6) + publicKey + ByteArray(32) { 0x55 } + ByteArray(32) { 0x66 } + ByteArray(32) +
        Base58.decode("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA") +
        Base58.decode("ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL") + ByteArray(32) { 0x44 } +
        byteArrayOf(1, 5, 6, 0, 1, 0, 2, 3, 4, 1, 1)

    /** One unsigned slot + legacy message: header(1, 0, 1), [wallet, program], blockhash, ix(program=1, [0], 0x0A). */
    private fun providerTx(): ByteArray = byteArrayOf(1) + ByteArray(64) +
        byteArrayOf(1, 0, 1, 2) + publicKey + program + ByteArray(32) { 0x44 } +
        byteArrayOf(1, 1, 1, 0, 1, 0x0A)

    private fun compiled(transaction: ByteArray) =
        TransactionData.Compiled(value = TransactionData.Compiled.Data.Bytes(transaction))

    private fun simulation(err: Any?, logs: List<String> = emptyList()): SimulatedTransaction = mockk {
        every { value } returns mockk {
            every { this@mockk.err } returns err
            every { this@mockk.logs } returns logs
        }
    }

    private companion object {
        /** The payer is the first of six account indexes, followed by the data length and one data byte. */
        const val ATA_PAYER_OFFSET_FROM_END = 8
    }
}