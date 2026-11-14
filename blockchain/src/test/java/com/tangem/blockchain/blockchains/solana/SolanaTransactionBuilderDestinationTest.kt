package com.tangem.blockchain.blockchains.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.solana.solanaj.core.createAssociatedSolanaTokenAddress
import com.tangem.blockchain.blockchains.solana.solanaj.model.NewSolanaTokenResultObjects
import com.tangem.blockchain.blockchains.solana.solanaj.model.SolanaSplAccountInfo
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaTokenProgram
import com.tangem.blockchain.collectibles.providers.solana.GachaVaultProgram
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

internal class SolanaTransactionBuilderDestinationTest {

    @Test
    fun `GIVEN an account of the gacha program WHEN resolving the destination THEN its token account is derived`() =
        runTest {
            // Arrange
            val builder = createBuilder(accountOwnedBy = GachaVaultProgram.MAINNET.programId.toBase58())
            val expected = createAssociatedSolanaTokenAddress(DESTINATION, MINT, SolanaTokenProgram.ID.TOKEN)
                .getOrThrow()

            // Act
            val actual = builder.getDestinationAssociatedSolanaTokenAddressIfNeeded(
                destinationAccount = DESTINATION,
                mint = MINT,
                tokenProgramId = SolanaTokenProgram.ID.TOKEN,
            )

            // Assert
            assertThat(actual.getOrThrow()).isEqualTo(expected)
        }

    @Test
    fun `GIVEN an account of another program WHEN resolving the destination THEN the address is unknown`() = runTest {
        // Arrange
        val builder = createBuilder(accountOwnedBy = OTHER_PROGRAM)

        // Act
        val actual = builder.getDestinationAssociatedSolanaTokenAddressIfNeeded(
            destinationAccount = DESTINATION,
            mint = MINT,
            tokenProgramId = SolanaTokenProgram.ID.TOKEN,
        )

        // Assert
        assertThat(actual.exceptionOrNull()).isEqualTo(BlockchainSdkError.Solana.UnknownDestinationAddress)
    }

    private fun createBuilder(accountOwnedBy: String): SolanaTransactionBuilder {
        val accountInfo = SolanaSplAccountInfo(
            value = mockk<NewSolanaTokenResultObjects.Value> {
                every { owner } returns accountOwnedBy
                every { data } returns null
            },
            associatedPubK = DESTINATION,
        )
        val service = mockk<SolanaNetworkService> {
            every { baseUrl } returns "https://provider.test/rpc"
            coEvery { getTokenAccountInfoIfExist(any()) } returns Result.Success(accountInfo)
        }

        return SolanaTransactionBuilder(
            account = PublicKey(ByteArray(PUBLIC_KEY_LENGTH) { 0x31 }),
            multiNetworkProvider = MultiNetworkProvider(providers = listOf(service), blockchain = Blockchain.Solana),
        )
    }

    private companion object {
        const val PUBLIC_KEY_LENGTH = 32
        const val OTHER_PROGRAM = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
        val DESTINATION = PublicKey(ByteArray(PUBLIC_KEY_LENGTH) { 0x32 })
        val MINT = PublicKey(ByteArray(PUBLIC_KEY_LENGTH) { 0x33 })
    }
}