package com.tangem.blockchain.collectibles.providers.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.solana.SolanaNetworkService
import com.tangem.blockchain.blockchains.solana.solanaj.model.NewSolanaAccountInfo
import com.tangem.blockchain.blockchains.solana.solanaj.model.NewSolanaTokenResultObjects
import com.tangem.blockchain.blockchains.solana.solanaj.model.SolanaSplAccountInfo
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkError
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

        /** The real devnet `Config` account, the same bytes [GachaConfigParserTest] parses. */
        const val CONFIG_DATA = "mwyq4B76zIKtbdnm3fQfKiZwulw19xJe+Y62TcL9MF5YyYuupu7XZOkoOVUJZf/U1krKr0bUXfcxjltP" +
            "V8kMSH1gYl2Cm4N7fy0cuyqWE898cxB+2eWbsly3UMvNn28ivBeM36RXWJqDYns9odIGonY0uuju24A9Rmp0PzTCH4ogzNL9" +
            "Zgl/mGQA9AEA/wAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
    }
}