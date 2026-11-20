package com.tangem.blockchain.collectibles.providers.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.solana.SolanaNetworkService
import com.tangem.blockchain.blockchains.solana.solanaj.core.createAssociatedSolanaTokenAddress
import com.tangem.blockchain.blockchains.solana.solanaj.model.NewSolanaAccountInfo
import com.tangem.blockchain.blockchains.solana.solanaj.model.NewSolanaTokenResultObjects
import com.tangem.blockchain.blockchains.solana.solanaj.model.SolanaBlockhashInfo
import com.tangem.blockchain.blockchains.solana.solanaj.model.SolanaSplAccountInfo
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaTokenProgram
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.common.TransactionData
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.network.MultiNetworkProvider
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.p2p.solanaj.core.PublicKey
import java.math.BigDecimal

/**
 * The expected addresses were derived by a separate implementation of `findProgramAddress`, not by the code under
 * test. That implementation reproduces the previous deployment's config and vault addresses, and this one's config
 * address published in the program README.
 *
 * The network mock answers for the config address only. Reading any other account is left unstubbed on purpose, so
 * a derivation that drifts to the wrong account fails the test instead of being served the config anyway.
 */
internal class SolanaCollectiblesVaultProviderTest {

    @Test
    fun `GIVEN a config account WHEN reading the usdc account THEN its mint and the vault ATA are returned`() =
        runTest {
            // Arrange
            val provider = createProvider(configAccount())

            // Act
            val result = provider.getCollectiblesVaultUsdc()

            // Assert
            val account = (result as Result.Success).data
            assertThat(account.mint).isEqualTo(USDC_MINT)
            assertThat(account.address).isEqualTo(VAULT_USDC)
        }

    @Test
    fun `GIVEN no config account WHEN reading the usdc account THEN the miss is not reported as a missing account`() =
        runTest {
            // Arrange
            // A missing vault means "not onboarded"; a missing config means the program is not where we think it is.
            // Letting AccountNotFound through would let a caller mistake the second for the first.
            val provider = createProvider(absentAccount())

            // Act
            val result = provider.getCollectiblesVaultUsdc()

            // Assert
            val error = (result as Result.Failure).error
            assertThat(error).isInstanceOf(BlockchainSdkError.CustomError::class.java)
            assertThat(error).isNotInstanceOf(BlockchainSdkError.AccountNotFound::class.java)
        }

    @Test
    fun `GIVEN a recipient with no account yet WHEN building withdraw THEN its ATA is created and receives the USDC`() =
        runTest {
            // Arrange
            val provider = createProvider(withdrawNetwork(Result.Failure(BlockchainSdkError.AccountNotFound())))

            // Act
            val result = provider.buildWithdrawCollectiblesVault(
                mint = USDC_MINT,
                recipient = RECIPIENT,
                amount = AMOUNT,
            )

            // Assert
            Message.parse(result.wireBytes()).assertWithdrawToNewAta()
        }

    @Test
    fun `GIVEN a wallet recipient WHEN building withdraw THEN its ATA is created and receives the USDC`() = runTest {
        // Arrange
        val provider = createProvider(withdrawNetwork(Result.Success(recipientAccount(owner = SYSTEM_PROGRAM))))

        // Act
        val result = provider.buildWithdrawCollectiblesVault(
            mint = USDC_MINT,
            recipient = RECIPIENT,
            amount = AMOUNT,
        )

        // Assert
        Message.parse(result.wireBytes()).assertWithdrawToNewAta()
    }

    @Test
    fun `GIVEN a token account recipient WHEN building withdraw THEN it is the destination and no ATA is created`() =
        runTest {
            // Arrange
            val provider = createProvider(withdrawNetwork(Result.Success(recipientAccount(owner = TOKEN_PROGRAM))))

            // Act
            val result = provider.buildWithdrawCollectiblesVault(
                mint = USDC_MINT,
                recipient = DESTINATION_TOKEN_ACCOUNT,
                amount = AMOUNT,
            )

            // Assert
            val message = Message.parse(result.wireBytes())
            assertThat(message.instructions.map { it.program })
                .containsExactly(COMPUTE_BUDGET, COMPUTE_BUDGET, PROGRAM_ID)
                .inOrder()
            message.assertWithdraw(message.instructions[2], destination = DESTINATION_TOKEN_ACCOUNT)
        }

    @Test
    fun `GIVEN a token account of another mint WHEN building withdraw THEN it fails`() = runTest {
        // Arrange
        val provider = createProvider(
            withdrawNetwork(Result.Success(recipientAccount(owner = TOKEN_PROGRAM, mint = OTHER_KEY))),
        )

        // Act
        val result = provider.buildWithdrawCollectiblesVault(
            mint = USDC_MINT,
            recipient = DESTINATION_TOKEN_ACCOUNT,
            amount = AMOUNT,
        )

        // Assert
        assertThat(result).isInstanceOf(Result.Failure::class.java)
    }

    @Test
    fun `GIVEN an account owned by a program WHEN building withdraw THEN it fails`() = runTest {
        // Arrange
        val provider = createProvider(withdrawNetwork(Result.Success(recipientAccount(owner = OTHER_KEY))))

        // Act
        val result = provider.buildWithdrawCollectiblesVault(
            mint = USDC_MINT,
            recipient = RECIPIENT,
            amount = AMOUNT,
        )

        // Assert
        assertThat(result).isInstanceOf(Result.Failure::class.java)
    }

    @Test
    fun `GIVEN a token program account without parsed data WHEN building withdraw THEN it fails without throwing`() =
        runTest {
            // Arrange
            val value = mockk<NewSolanaTokenResultObjects.Value> {
                every { owner } returns TOKEN_PROGRAM
                every { data } returns null
            }
            val account = SolanaSplAccountInfo(value, PublicKey(DESTINATION_TOKEN_ACCOUNT))
            val provider = createProvider(withdrawNetwork(Result.Success(account)))

            // Act
            val result = provider.buildWithdrawCollectiblesVault(
                mint = USDC_MINT,
                recipient = DESTINATION_TOKEN_ACCOUNT,
                amount = AMOUNT,
            )

            // Assert
            assertThat(result).isInstanceOf(Result.Failure::class.java)
        }

    @Test
    fun `GIVEN a non positive amount WHEN building withdraw THEN it fails before reading the network`() = runTest {
        // Arrange
        val provider = createProvider(absentAccount())

        listOf(0L, -1L).forEach { amount ->
            // Act
            val result = provider.buildWithdrawCollectiblesVault(
                mint = USDC_MINT,
                recipient = RECIPIENT,
                amount = amount,
            )

            // Assert
            assertThat((result as Result.Failure).error.customMessage).contains("Amount")
        }
    }

    @Test
    fun `GIVEN the vault USDC account as destination WHEN building withdraw THEN it fails`() = runTest {
        // Arrange
        val provider = createProvider(withdrawNetwork(Result.Success(recipientAccount(owner = TOKEN_PROGRAM))))

        // Act
        val result = provider.buildWithdrawCollectiblesVault(
            mint = USDC_MINT,
            recipient = VAULT_USDC,
            amount = AMOUNT,
        )

        // Assert
        assertThat(result).isInstanceOf(Result.Failure::class.java)
    }

    @Test
    fun `GIVEN an invalid recipient address WHEN building withdraw THEN it fails`() = runTest {
        // Arrange
        val provider = createProvider(configAccount())

        // Act
        val result = provider.buildWithdrawCollectiblesVault(
            mint = USDC_MINT,
            recipient = "not-a-key",
            amount = AMOUNT,
        )

        // Assert
        assertThat(result).isInstanceOf(Result.Failure::class.java)
    }

    @Test
    fun `GIVEN a funded vault USDC account WHEN reading the token balance THEN decimals are applied`() = runTest {
        // Arrange
        val provider = createProvider(vaultUsdcAccount(Result.Success(tokenAccount(amount = "1234567"))))

        // Act
        val result = provider.getCollectiblesVaultTokenBalance(USDC_MINT)

        // Assert
        assertThat((result as Result.Success).data).isEqualTo(BigDecimal("1.234567"))
    }

    @Test
    fun `GIVEN an empty vault USDC account WHEN reading the token balance THEN it is zero`() = runTest {
        // Arrange
        val provider = createProvider(vaultUsdcAccount(Result.Success(tokenAccount(amount = "0"))))

        // Act
        val result = provider.getCollectiblesVaultTokenBalance(USDC_MINT)

        // Assert
        assertThat((result as Result.Success).data.signum()).isEqualTo(0)
    }

    @Test
    fun `GIVEN no vault USDC account WHEN reading the token balance THEN it is zero`() = runTest {
        // Arrange
        val provider = createProvider(vaultUsdcAccount(Result.Failure(BlockchainSdkError.AccountNotFound())))

        // Act
        val result = provider.getCollectiblesVaultTokenBalance(USDC_MINT)

        // Assert
        assertThat((result as Result.Success).data.signum()).isEqualTo(0)
    }

    @Test
    fun `GIVEN an RPC failure WHEN reading the token balance THEN it fails instead of reading zero`() = runTest {
        // Arrange
        val provider = createProvider(
            vaultUsdcAccount(Result.Failure(BlockchainSdkError.CustomError("RPC is down"))),
        )

        // Act
        val result = provider.getCollectiblesVaultTokenBalance(USDC_MINT)

        // Assert
        assertThat(result).isInstanceOf(Result.Failure::class.java)
    }

    @Test
    fun `GIVEN an account of another mint WHEN reading the token balance THEN it fails`() = runTest {
        // Arrange
        val provider = createProvider(
            vaultUsdcAccount(Result.Success(tokenAccount(amount = "1", mint = OTHER_KEY))),
        )

        // Act
        val result = provider.getCollectiblesVaultTokenBalance(USDC_MINT)

        // Assert
        assertThat(result).isInstanceOf(Result.Failure::class.java)
    }

    @Test
    fun `GIVEN an account of another owner WHEN reading the token balance THEN it fails`() = runTest {
        // Arrange
        val provider = createProvider(
            vaultUsdcAccount(Result.Success(tokenAccount(amount = "1", owner = OTHER_KEY))),
        )

        // Act
        val result = provider.getCollectiblesVaultTokenBalance(USDC_MINT)

        // Assert
        assertThat(result).isInstanceOf(Result.Failure::class.java)
    }

    @Test
    fun `GIVEN an invalid mint WHEN reading the token balance THEN it fails before reading the network`() = runTest {
        // Arrange
        val provider = createProvider(vaultUsdcAccount(Result.Success(tokenAccount(amount = "1"))))

        // Act
        val result = provider.getCollectiblesVaultTokenBalance("not-a-key")

        // Assert
        assertThat(result).isInstanceOf(Result.Failure::class.java)
    }

    private fun vaultUsdcAccount(answer: Result<SolanaSplAccountInfo>): SolanaNetworkService = mockk {
        every { baseUrl } returns "https://provider.test/rpc"
        coEvery { getTokenAccountInfoIfExist(match { it.toBase58() == VAULT_USDC }) } returns answer
    }

    private fun tokenAccount(
        amount: String,
        mint: String = USDC_MINT,
        owner: String = GachaVaultProgram.DEVNET.vaultAddress(PublicKey(OWNER)).getOrThrow().toBase58(),
    ): SolanaSplAccountInfo {
        val value = mockk<NewSolanaTokenResultObjects.Value> {
            every { data.parsed.info.mint } returns mint
            every { data.parsed.info.owner } returns owner
            every { data.parsed.info.tokenAmount.amount } returns amount
            every { data.parsed.info.tokenAmount.decimals } returns USDC_DECIMALS
        }
        return SolanaSplAccountInfo(value, PublicKey(VAULT_USDC))
    }

    /** The first lookup is the recipient itself, the next one its USDC ATA (missing unless [recipientAta] says so). */
    private fun withdrawNetwork(
        recipientAccount: Result<SolanaSplAccountInfo>,
        recipientAta: Result<SolanaSplAccountInfo> = Result.Failure(BlockchainSdkError.AccountNotFound()),
    ): SolanaNetworkService = configAccount().also { service ->
        coEvery { service.getTokenAccountInfoIfExist(any()) } returnsMany listOf(recipientAccount, recipientAta)
    }

    private fun recipientAccount(owner: String, mint: String = USDC_MINT): SolanaSplAccountInfo {
        val value = mockk<NewSolanaTokenResultObjects.Value> {
            every { this@mockk.owner } returns owner
            every { data.parsed.info.mint } returns mint
        }
        return SolanaSplAccountInfo(value, PublicKey(DESTINATION_TOKEN_ACCOUNT))
    }

    private fun Message.assertWithdrawToNewAta() {
        assertThat(instructions.map { it.program })
            .containsExactly(COMPUTE_BUDGET, COMPUTE_BUDGET, ATA_PROGRAM, PROGRAM_ID)
            .inOrder()

        val createAta = instructions[2]
        assertThat(createAta.data).isEqualTo(byteArrayOf(1))
        assertThat(keysOf(createAta)).containsExactly(
            OWNER,
            recipientAta(),
            RECIPIENT,
            USDC_MINT,
            SYSTEM_PROGRAM,
            TOKEN_PROGRAM,
        ).inOrder()
        assertThat(isSigner(createAta.accounts[0])).isTrue()
        assertThat(isWritable(createAta.accounts[0])).isTrue()

        assertWithdraw(instructions[3], destination = recipientAta())
    }

    private fun Message.assertWithdraw(withdraw: Message.Ix, destination: String) {
        val vault = GachaVaultProgram.DEVNET.vaultAddress(PublicKey(OWNER)).getOrThrow().toBase58()
        assertThat(keysOf(withdraw))
            .containsExactly(vault, OWNER, VAULT_USDC, USDC_MINT, destination, TOKEN_PROGRAM)
            .inOrder()
        assertThat(withdraw.accounts.map(::isSigner)).containsExactly(false, true, false, false, false, false).inOrder()
        assertThat(withdraw.accounts.map(::isWritable))
            .containsExactly(false, true, true, false, true, false)
            .inOrder()
        // amount as little-endian u64 after the discriminator
        assertThat(withdraw.data).isEqualTo(
            byteArrayOf(136.toByte(), 235.toByte(), 181.toByte(), 5, 101, 109, 57, 81) +
                byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8),
        )
    }

    private fun recipientAta(): String = createAssociatedSolanaTokenAddress(
        account = PublicKey(RECIPIENT),
        mint = PublicKey(USDC_MINT),
        tokenProgramId = SolanaTokenProgram.ID.TOKEN,
    ).getOrThrow().toBase58()

    private fun Result<TransactionData.Compiled>.wireBytes(): ByteArray = when (this) {
        is Result.Success -> (data.value as TransactionData.Compiled.Data.Bytes).data
        is Result.Failure -> error("Expected success: ${error.customMessage}")
    }

    /** A legacy message: header, account keys, and each instruction's program, accounts and data. */
    private class Message(
        private val header: IntArray,
        val keys: List<String>,
        val instructions: List<Ix>,
    ) {

        class Ix(val program: String, val accounts: List<Int>, val data: ByteArray)

        fun keysOf(ix: Ix): List<String> = ix.accounts.map(keys::get)

        fun isSigner(index: Int): Boolean = index < header[0]

        fun isWritable(index: Int): Boolean = if (isSigner(index)) {
            index < header[0] - header[1]
        } else {
            index < keys.size - header[2]
        }

        companion object {
            fun parse(wire: ByteArray): Message {
                val message = wire.copyOfRange(1 + wire[0] * SIGNATURE_LENGTH, wire.size)
                var position = 0
                fun next(): Int = message[position++].toInt() and 0xFF
                fun bytes(count: Int) = message.copyOfRange(position, position + count).also { position += count }

                val header = IntArray(3) { next() }
                val keys = List(next()) { PublicKey(bytes(PUBLIC_KEY_LENGTH)).toBase58() }
                position += PUBLIC_KEY_LENGTH
                val instructions = List(next()) {
                    val program = keys[next()]
                    val accounts = List(next()) { next() }
                    Ix(program, accounts, bytes(next()))
                }
                return Message(header, keys, instructions)
            }
        }
    }

    private fun createProvider(networkService: SolanaNetworkService) = SolanaCollectiblesVaultProvider(
        owner = PublicKey(OWNER),
        program = GachaVaultProgram.DEVNET,
        multiNetworkProvider = MultiNetworkProvider(
            providers = listOf(networkService),
            blockchain = Blockchain.SolanaTestnet,
        ),
    )

    private fun configAccount(): SolanaNetworkService = networkService(
        Result.Success(accountValue(owner = GachaVaultProgram.DEVNET.programId.toBase58(), data = CONFIG_DATA)),
    )

    private fun absentAccount(): SolanaNetworkService =
        networkService(Result.Failure(BlockchainSdkError.AccountNotFound()))

    private fun networkService(answer: Result<NewSolanaAccountInfo.Value>): SolanaNetworkService = mockk {
        every { baseUrl } returns "https://provider.test/rpc"
        coEvery { getAccountInfoIfExist(match { it.toBase58() == CONFIG_ADDRESS }) } returns answer
        coEvery { getLatestBlockhashInfo(any()) } returns Result.Success(
            SolanaBlockhashInfo(blockhash = BLOCKHASH, slot = 1, lastValidBlockHeight = 1),
        )
    }

    private fun accountValue(owner: String, data: String): NewSolanaAccountInfo.Value = NewSolanaAccountInfo.Value(
        hashMapOf<String, Any>(
            "data" to listOf(data, "base64"),
            "executable" to false,
            "lamports" to 1L,
            "owner" to owner,
            "space" to 0L,
        ),
    )

    private companion object {
        const val OWNER = "CfzgiAsor8k46oAr1zLybapCbAK44892DYxBJUerNX31"
        const val CONFIG_ADDRESS = "2jrR9vtzhxYiuxB5aTKWQvgH8FVp3xcC9EinhMGwbsZt"
        const val USDC_MINT = "Gh9ZwEmdLJ8DscKNTkTqPbNwLNNBjuSzaG9Vp2KGtKJr"
        const val VAULT_USDC = "DDNGkb4JqVArVD5rBkMrMjEyoRu7uyvHzQjTZ1hVvSw2"
        const val USDC_DECIMALS = 6
        val OTHER_KEY: String = PublicKey(ByteArray(32) { 0x31 }).toBase58()
        const val PROGRAM_ID = "FKWs2cd5E9Fi8t2Gqbq6SkgekL4MJwZgkRMrGFcPGVvt"
        const val COMPUTE_BUDGET = "ComputeBudget111111111111111111111111111111"
        const val ATA_PROGRAM = "ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL"
        const val TOKEN_PROGRAM = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
        const val SYSTEM_PROGRAM = "11111111111111111111111111111111"
        const val PUBLIC_KEY_LENGTH = 32
        const val SIGNATURE_LENGTH = 64
        const val AMOUNT = 0x0807060504030201L
        val RECIPIENT: String = PublicKey(ByteArray(PUBLIC_KEY_LENGTH) { 0x31 }).toBase58()
        val DESTINATION_TOKEN_ACCOUNT: String = PublicKey(ByteArray(PUBLIC_KEY_LENGTH) { 0x32 }).toBase58()
        val BLOCKHASH: String = PublicKey(ByteArray(PUBLIC_KEY_LENGTH) { 0x33 }).toBase58()

        /** The real devnet `Config` account, the same bytes [GachaConfigParserTest] parses. */
        const val CONFIG_DATA = "mwyq4B76zIKtbdnm3fQfKiZwulw19xJe+Y62TcL9MF5YyYuupu7XZOkoOVUJZf/U1krKr0bUXfcxjltP" +
            "V8kMSH1gYl2Cm4N7fy0cuyqWE898cxB+2eWbsly3UMvNn28ivBeM36RXWJqDYns9odIGonY0uuju24A9Rmp0PzTCH4ogzNL9" +
            "Zgl/mGQA9AEA/wAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
    }
}