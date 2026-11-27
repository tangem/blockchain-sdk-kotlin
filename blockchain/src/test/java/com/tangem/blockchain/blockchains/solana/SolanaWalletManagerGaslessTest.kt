package com.tangem.blockchain.blockchains.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessInstructionRule
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessSimulation
import com.tangem.blockchain.blockchains.solana.nft.SolanaNFTTransferExtras
import com.tangem.blockchain.blockchains.solana.solanaj.core.createAssociatedSolanaTokenAddress
import com.tangem.blockchain.blockchains.solana.solanaj.model.SimulatedTransaction
import com.tangem.blockchain.blockchains.solana.solanaj.model.SolanaBlockhashInfo
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaTokenProgram
import com.tangem.blockchain.blockchains.solana.solanaj.rpc.SolanaRpcApi
import com.tangem.blockchain.blockchains.solana.solanaj.rpc.SolanaRpcClient
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainFeatureToggles
import com.tangem.blockchain.common.BlockchainSdkConfig
import com.tangem.blockchain.common.Token
import com.tangem.blockchain.common.TransactionData
import com.tangem.blockchain.common.TransactionSigner
import com.tangem.blockchain.common.Wallet
import com.tangem.blockchain.common.address.Address
import com.tangem.blockchain.common.di.DepsContainer
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.extensions.encodeBase58
import com.tangem.common.CompletionResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.bitcoinj.core.Base58
import org.p2p.solanaj.core.PublicKey
import org.p2p.solanaj.programs.Program
import org.p2p.solanaj.rpc.types.config.Commitment
import org.junit.Test
import java.math.BigDecimal

internal class SolanaWalletManagerGaslessTest {

    private val publicKey = ByteArray(32) { 0x11 }
    private val program = ByteArray(32) { 0x22 }
    private val feePayer = ByteArray(32) { 0x33 }.encodeBase58()
    private val usdc =
        Token(symbol = "USDC", contractAddress = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v", decimals = 6)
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
    fun `GIVEN uncompiled coin transfer WHEN signGaslessTransaction THEN failure without signing`() = runTest {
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
    fun `GIVEN uncompiled NFT transfer WHEN signGaslessTransaction THEN failure without signing`() = runTest {
        val nftTransfer = TransactionData.Uncompiled(
            amount = Amount(
                token = Token(symbol = "NFT", contractAddress = feePayer, decimals = 0),
                value = BigDecimal.ONE,
            ),
            fee = null,
            sourceAddress = publicKey.encodeBase58(),
            destinationAddress = feePayer,
            extras = SolanaNFTTransferExtras,
        )

        val result = walletManager.signGaslessTransaction(
            transactionData = nftTransfer,
            feePayer = feePayer,
            signer = signer,
            instructionRules = emptyList(),
        )

        assertThat(result).isInstanceOf(Result.Failure::class.java)
        coVerify(exactly = 0) { signer.sign(any<ByteArray>(), any()) }
        verify(exactly = 0) { rpcApi.simulateTransaction(any<ByteArray>(), any<Commitment>()) }
    }

    @Test
    fun `GIVEN SPL transfer WHEN simulateGaslessTransaction THEN fee payer leads the wallet built tx`() = runTest {
        // Arrange
        stubTokenTransferNetwork()
        var simulated = ByteArray(0)
        every { rpcApi.simulateTransaction(any<ByteArray>(), any<Commitment>()) } answers {
            simulated = firstArg()
            simulation(err = null)
        }

        // Act
        val result = walletManager.simulateGaslessTransaction(tokenTransfer(), feePayer, instructionRules = emptyList())

        // Assert
        assertThat((result as Result.Success).data).isEqualTo(SolanaGaslessSimulation.Succeeded)
        assertThat(SolanaTransactionHelper.requiredSignerCount(simulated)).isEqualTo(2)
        assertThat(SolanaTransactionHelper.isRequiredSigner(simulated, publicKey)).isTrue()
    }

    @Test
    fun `GIVEN recipient without token account WHEN simulateGaslessTransaction with ATA rules THEN sponsor pays its rent`() =
        runTest {
            // Arrange
            stubTokenTransferNetwork()
            val simulated = mutableListOf<ByteArray>()
            every { rpcApi.simulateTransaction(any<ByteArray>(), any<Commitment>()) } answers {
                simulated += firstArg<ByteArray>()
                simulation(err = null)
            }

            // Act
            walletManager.simulateGaslessTransaction(tokenTransfer(), feePayer, instructionRules = emptyList())
            walletManager.simulateGaslessTransaction(
                tokenTransfer(),
                feePayer,
                instructionRules = SolanaGaslessInstructionRule.ASSOCIATED_TOKEN_ACCOUNT,
            )

            // Assert
            val ataProgram = Program.Id.splAssociatedTokenAccount.toByteArray().toList()
            assertThat(simulated[0].toList().windowed(ataProgram.size).any { it == ataProgram }).isTrue()
            assertThat(simulated[1].size).isEqualTo(simulated[0].size)
            val changed = simulated[0].indices.filter { simulated[0][it] != simulated[1][it] }
            assertThat(changed).hasSize(1)
            assertThat(simulated[1][changed.single()]).isEqualTo(0.toByte())
        }

    @Test
    fun `GIVEN SPL transfer WHEN signGaslessTransaction THEN wallet signs the sponsored tx`() = runTest {
        // Arrange
        stubTokenTransferNetwork()
        coEvery { signer.sign(any<ByteArray>(), any()) } returns CompletionResult.Success(ByteArray(64) { 0x77 })

        // Act
        val result = walletManager.signGaslessTransaction(
            transactionData = tokenTransfer(),
            feePayer = feePayer,
            signer = signer,
            instructionRules = emptyList(),
        )

        // Assert
        val signed = (result as Result.Success).data.transaction
        assertThat(SolanaTransactionHelper.requiredSignerCount(signed)).isEqualTo(2)
        assertThat(signed.copyOfRange(1, 65)).isEqualTo(ByteArray(64))
        assertThat(signed.copyOfRange(65, 129)).isEqualTo(ByteArray(64) { 0x77 })
        coVerify(exactly = 1) { signer.sign(any<ByteArray>(), any()) }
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

    private fun tokenTransfer() = TransactionData.Uncompiled(
        amount = Amount(token = usdc, value = BigDecimal.ONE),
        fee = null,
        sourceAddress = publicKey.encodeBase58(),
        destinationAddress = RECIPIENT,
    )

    /** The wallet holds the mint in its Token-program ATA; the recipient has neither an account nor an ATA. */
    private fun stubTokenTransferNetwork() {
        val walletTokenAccount = createAssociatedSolanaTokenAddress(
            account = PublicKey(publicKey),
            mint = PublicKey(usdc.contractAddress),
            tokenProgramId = SolanaTokenProgram.ID.TOKEN,
        ).getOrThrow()
        every { rpcClient.call("getAccountInfo", any()) } answers {
            if (secondArg<List<Any>>().first() == walletTokenAccount.toBase58()) walletTokenAccountJson() else NO_ACCOUNT_JSON
        }
        every { rpcApi.getLatestBlockhashInfo(any()) } returns SolanaBlockhashInfo(
            blockhash = ByteArray(32) { 0x44 }.encodeBase58(),
            slot = 1,
            lastValidBlockHeight = 100,
        )
    }

    private fun walletTokenAccountJson() = """
        {"jsonrpc":"2.0","id":1,"result":{"context":{"slot":1},"value":{"data":{"parsed":{"info":{
        "isNative":false,"mint":"${usdc.contractAddress}","owner":"${publicKey.encodeBase58()}","state":"initialized",
        "tokenAmount":{"amount":"5000000","decimals":6,"uiAmount":5.0,"uiAmountString":"5"}},"type":"account"},
        "program":"spl-token","space":165},"executable":false,"lamports":2039280,
        "owner":"TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"}}}
    """.trimIndent()

    private fun compiled(transaction: ByteArray) =
        TransactionData.Compiled(value = TransactionData.Compiled.Data.Bytes(transaction))

    private fun simulation(err: Any?, logs: List<String> = emptyList()): SimulatedTransaction = mockk {
        every { value } returns mockk {
            every { this@mockk.err } returns err
            every { this@mockk.logs } returns logs
        }
    }

    private companion object {
        const val USDC_MINT = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        const val RECIPIENT = "A9Jn6HqVd5oPdT3YTJjnDMh3vZDVpz8j1HnxygsNxdBo"
        const val NO_ACCOUNT_JSON = """{"jsonrpc":"2.0","id":1,"result":{"context":{"slot":1},"value":null}}"""

        /** The payer is the first of six account indexes, followed by the data length and one data byte. */
        const val ATA_PAYER_OFFSET_FROM_END = 8
    }
}