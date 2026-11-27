package com.tangem.blockchain.collectibles.providers.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.solana.SolanaNetworkService
import com.tangem.blockchain.blockchains.solana.SolanaTransactionHelper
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
import org.p2p.solanaj.programs.Program

internal class SolanaCollectiblesVaultProviderGaslessTest {

    private val provider = SolanaCollectiblesVaultProvider(
        owner = PublicKey(OWNER),
        program = GachaVaultProgram.DEVNET,
        multiNetworkProvider = MultiNetworkProvider(
            providers = listOf(networkService()),
            blockchain = Blockchain.SolanaTestnet,
        ),
    )

    @Test
    fun `GIVEN init vault tx WHEN gacha rules applied THEN sponsor pays the vault and its USDC account`() = runTest {
        // Arrange
        val compiled = provider.buildInitCollectiblesVault(SESSION_KEY, perSpinCap = 1, dailyCap = 2).bytes()
        val sponsored = SolanaTransactionHelper.prependFeePayer(compiled, SPONSOR.bytes(), BLOCKHASH.bytes()).data()

        // Act
        val result = SolanaTransactionHelper.applyGaslessInstructionRules(
            transaction = sponsored,
            walletPublicKey = OWNER.bytes(),
            rules = provider.getGaslessInstructionRules(),
        ).data()

        // Assert
        val message = Message.parse(SolanaTransactionHelper.extractMessage(result))
        assertThat(
            message.accountsOf(GachaVaultProgram.DEVNET.programId)[INIT_VAULT_PAYER_SLOT],
        ).isEqualTo(SPONSOR_INDEX)
        assertThat(message.accountsOf(Program.Id.splAssociatedTokenAccount)[ATA_PAYER_SLOT]).isEqualTo(SPONSOR_INDEX)
    }

    @Test
    fun `GIVEN purchase pack WHEN signGaslessPurchasePack THEN sponsor leads and only the session slot is signed`() =
        runTest {
            // Arrange
            var signedMessage = ByteArray(0)

            // Act
            val result = provider.signGaslessPurchasePack(
                sessionKey = SESSION_KEY,
                amount = 1,
                feeAmount = 1,
                memo = "memo",
                feePayer = SPONSOR,
                signer = { message ->
                    signedMessage = message
                    Result.Success(SIGNATURE)
                },
            ).data()

            // Assert
            val transaction = result.transaction
            val message = SolanaTransactionHelper.extractMessage(transaction)
            assertThat(signedMessage).isEqualTo(message)
            assertThat(Message.parse(message).signers).containsExactly(SPONSOR, SESSION_KEY).inOrder()
            assertThat(transaction.copyOfRange(1, 1 + SIGNATURE_LENGTH)).isEqualTo(ByteArray(SIGNATURE_LENGTH))
            assertThat(transaction.copyOfRange(1 + SIGNATURE_LENGTH, 1 + 2 * SIGNATURE_LENGTH)).isEqualTo(SIGNATURE)
            assertThat(result.lastValidBlockHeight).isEqualTo(LAST_VALID_BLOCK_HEIGHT)
        }

    @Test
    fun `GIVEN withdraw to another wallet WHEN gacha rules applied THEN sponsor pays the recipient ATA`() = runTest {
        // Arrange
        val compiled = provider.buildWithdrawCollectiblesVault(
            mint = USDC_MINT,
            recipient = RECIPIENT,
            amount = 1,
        ).bytes()

        // Act
        val message = sponsoredMessage(compiled)

        // Assert
        assertThat(message.signers).containsExactly(SPONSOR, OWNER).inOrder()
        assertThat(
            message.accountsOf(Program.Id.splAssociatedTokenAccount)[ATA_PAYER_SLOT],
        ).isEqualTo(SPONSOR_INDEX)
        assertThat(message.accountsOf(GachaVaultProgram.DEVNET.programId)).doesNotContain(SPONSOR_INDEX)
    }

    @Test
    fun `GIVEN withdraw to a wallet with a USDC account WHEN buildWithdrawCollectiblesVault THEN no ATA is created`() =
        runTest {
            // Act
            val compiled = provider.buildWithdrawCollectiblesVault(
                mint = USDC_MINT,
                recipient = RECIPIENT_WITH_ATA,
                amount = 1,
            ).bytes()

            // Assert
            val message = Message.parse(SolanaTransactionHelper.extractMessage(compiled))
            assertThat(message.instructions.map { it.program }).doesNotContain(
                Program.Id.splAssociatedTokenAccount.toBase58(),
            )
        }

    @Test
    fun `GIVEN recipient ATA lookup fails WHEN buildWithdrawCollectiblesVault THEN failure`() = runTest {
        // Act
        val result = provider.buildWithdrawCollectiblesVault(
            mint = USDC_MINT,
            recipient = RECIPIENT_UNREACHABLE,
            amount = 1,
        )

        // Assert
        assertThat((result as Result.Failure).error).isEqualTo(RPC_ERROR)
    }

    @Test
    fun `GIVEN withdraw to the owner itself WHEN gacha rules applied THEN sponsor pays the ATA`() = runTest {
        // Arrange
        val compiled = provider.buildWithdrawCollectiblesVault(
            mint = USDC_MINT,
            recipient = OWNER,
            amount = 1,
        ).bytes()

        // Act
        val message = sponsoredMessage(compiled)

        // Assert
        assertThat(message.accountsOf(Program.Id.splAssociatedTokenAccount)[ATA_PAYER_SLOT]).isEqualTo(SPONSOR_INDEX)
    }

    @Test
    fun `GIVEN withdraw to a token account WHEN gacha rules applied THEN only the fee payer changes`() = runTest {
        // Arrange
        val compiled = provider.buildWithdrawCollectiblesVault(
            mint = USDC_MINT,
            recipient = RECIPIENT_TOKEN_ACCOUNT,
            amount = 1,
        ).bytes()
        val withFeePayer = SolanaTransactionHelper.prependFeePayer(compiled, SPONSOR.bytes(), BLOCKHASH.bytes()).data()

        // Act
        val result = SolanaTransactionHelper.applyGaslessInstructionRules(
            transaction = withFeePayer,
            walletPublicKey = OWNER.bytes(),
            rules = provider.getGaslessInstructionRules(),
        ).data()

        // Assert
        assertThat(result).isEqualTo(withFeePayer)
        val message = Message.parse(SolanaTransactionHelper.extractMessage(result))
        assertThat(message.signers).containsExactly(SPONSOR, OWNER).inOrder()
        assertThat(message.instructions.map { it.program }).doesNotContain(
            Program.Id.splAssociatedTokenAccount.toBase58(),
        )
    }

    private fun sponsoredMessage(compiled: ByteArray): Message {
        val withFeePayer = SolanaTransactionHelper.prependFeePayer(compiled, SPONSOR.bytes(), BLOCKHASH.bytes()).data()
        val result = SolanaTransactionHelper.applyGaslessInstructionRules(
            transaction = withFeePayer,
            walletPublicKey = OWNER.bytes(),
            rules = provider.getGaslessInstructionRules(),
        ).data()
        return Message.parse(SolanaTransactionHelper.extractMessage(result))
    }

    private fun networkService(): SolanaNetworkService = mockk {
        every { baseUrl } returns "https://provider.test/rpc"
        coEvery { getAccountInfoIfExist(match { it.toBase58() == CONFIG_ADDRESS }) } returns Result.Success(
            NewSolanaAccountInfo.Value(
                hashMapOf<String, Any>(
                    "data" to listOf(CONFIG_DATA, "base64"),
                    "executable" to false,
                    "lamports" to 1L,
                    "owner" to GachaVaultProgram.DEVNET.programId.toBase58(),
                    "space" to 0L,
                ),
            ),
        )
        coEvery { getLatestBlockhashInfo(any()) } returns Result.Success(
            SolanaBlockhashInfo(blockhash = BLOCKHASH, slot = 1, lastValidBlockHeight = LAST_VALID_BLOCK_HEIGHT),
        )
        coEvery { getTokenAccountInfoIfExist(any()) } returns Result.Failure(BlockchainSdkError.AccountNotFound())
        coEvery { getTokenAccountInfoIfExist(match { it.toBase58() == RECIPIENT_TOKEN_ACCOUNT }) } returns
            Result.Success(usdcTokenAccount())
        coEvery { getTokenAccountInfoIfExist(match { it.toBase58() == ataOf(RECIPIENT_WITH_ATA) }) } returns
            Result.Success(usdcTokenAccount())
        coEvery { getTokenAccountInfoIfExist(match { it.toBase58() == ataOf(RECIPIENT_UNREACHABLE) }) } returns
            Result.Failure(RPC_ERROR)
    }

    private fun ataOf(wallet: String): String = createAssociatedSolanaTokenAddress(
        account = PublicKey(wallet),
        mint = PublicKey(USDC_MINT),
        tokenProgramId = SolanaTokenProgram.ID.TOKEN,
    ).getOrThrow().toBase58()

    private fun usdcTokenAccount(): SolanaSplAccountInfo {
        val value = mockk<NewSolanaTokenResultObjects.Value> {
            every { owner } returns TOKEN_PROGRAM
            every { data.parsed.info.mint } returns USDC_MINT
        }
        return SolanaSplAccountInfo(value, PublicKey(RECIPIENT_TOKEN_ACCOUNT))
    }

    /** Just enough of a legacy message to read who pays: signer keys and each instruction's account indexes. */
    private class Message(val signers: List<String>, val instructions: List<Ix>) {

        class Ix(val program: String, val accounts: List<Int>)

        fun accountsOf(program: PublicKey): List<Int> =
            instructions.single { it.program == program.toBase58() }.accounts

        companion object {
            fun parse(message: ByteArray): Message {
                var position = 0
                fun next(): Int = message[position++].toInt() and 0xFF
                fun bytes(count: Int) = message.copyOfRange(position, position + count).also { position += count }

                val requiredSignatures = next()
                position += 2
                val keys = List(next()) { PublicKey(bytes(PUBLIC_KEY_LENGTH)).toBase58() }
                position += PUBLIC_KEY_LENGTH
                val instructions = List(next()) {
                    val program = keys[next()]
                    val accounts = List(next()) { next() }
                    bytes(next())
                    Ix(program, accounts)
                }
                return Message(keys.take(requiredSignatures), instructions)
            }
        }
    }

    private fun Result<TransactionData.Compiled>.bytes(): ByteArray =
        (data().value as TransactionData.Compiled.Data.Bytes).data

    private fun <T> Result<T>.data(): T = when (this) {
        is Result.Success -> data
        is Result.Failure -> error("Expected success: ${error.customMessage}")
    }

    private fun String.bytes(): ByteArray = PublicKey(this).toByteArray()

    private companion object {
        const val PUBLIC_KEY_LENGTH = 32
        const val OWNER = "CfzgiAsor8k46oAr1zLybapCbAK44892DYxBJUerNX31"
        val SESSION_KEY: String = PublicKey(ByteArray(PUBLIC_KEY_LENGTH) { 0x21 }).toBase58()
        val SPONSOR: String = PublicKey(ByteArray(PUBLIC_KEY_LENGTH) { 0x22 }).toBase58()
        val BLOCKHASH: String = PublicKey(ByteArray(PUBLIC_KEY_LENGTH) { 0x23 }).toBase58()
        const val CONFIG_ADDRESS = "2jrR9vtzhxYiuxB5aTKWQvgH8FVp3xcC9EinhMGwbsZt"
        const val LAST_VALID_BLOCK_HEIGHT = 123L
        const val SPONSOR_INDEX = 0
        val RECIPIENT: String = PublicKey(ByteArray(PUBLIC_KEY_LENGTH) { 0x24 }).toBase58()
        val RECIPIENT_TOKEN_ACCOUNT: String = PublicKey(ByteArray(PUBLIC_KEY_LENGTH) { 0x25 }).toBase58()
        val RECIPIENT_WITH_ATA: String = PublicKey(ByteArray(PUBLIC_KEY_LENGTH) { 0x26 }).toBase58()
        val RECIPIENT_UNREACHABLE: String = PublicKey(ByteArray(PUBLIC_KEY_LENGTH) { 0x27 }).toBase58()
        val RPC_ERROR = BlockchainSdkError.CustomError("RPC is down")
        const val USDC_MINT = "Gh9ZwEmdLJ8DscKNTkTqPbNwLNNBjuSzaG9Vp2KGtKJr"
        const val TOKEN_PROGRAM = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
        const val INIT_VAULT_PAYER_SLOT = 2
        const val ATA_PAYER_SLOT = 0
        const val SIGNATURE_LENGTH = 64
        val SIGNATURE = ByteArray(SIGNATURE_LENGTH) { 0x5A }

        /** The real devnet `Config` account, the same bytes [GachaConfigParserTest] parses. */
        const val CONFIG_DATA = "mwyq4B76zIKtbdnm3fQfKiZwulw19xJe+Y62TcL9MF5YyYuupu7XZOkoOVUJZf/U1krKr0bUXfcxjltP" +
            "V8kMSH1gYl2Cm4N7fy0cuyqWE898cxB+2eWbsly3UMvNn28ivBeM36RXWJqDYns9odIGonY0uuju24A9Rmp0PzTCH4ogzNL9" +
            "Zgl/mGQA9AEA/wAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
    }
}