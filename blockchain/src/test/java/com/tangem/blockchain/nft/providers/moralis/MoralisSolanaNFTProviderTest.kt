package com.tangem.blockchain.nft.providers.moralis

import com.google.common.truth.Truth.assertThat
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainFeatureToggles
import com.tangem.blockchain.common.BlockchainSdkConfig
import com.tangem.blockchain.common.di.DepsContainer
import com.tangem.blockchain.nft.models.NFTAsset
import com.tangem.blockchain.nft.providers.moralis.solana.MoralisSolanaFixtures
import com.tangem.blockchain.nft.providers.moralis.solana.network.MoralisSolanaApi
import com.tangem.blockchain.nft.providers.moralis.solana.network.MoralisSolanaNFTAssetResponse
import com.tangem.blockchain.nft.providers.moralis.solana.network.MoralisWalletNFTsApi
import com.tangem.blockchain.nft.providers.moralis.solana.network.MoralisWalletNFTsResponse
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException

internal class MoralisSolanaNFTProviderTest {

    private val moshi = Moshi.Builder().build()
    private val legacyAdapter = moshi.adapter<List<MoralisSolanaNFTAssetResponse>>(
        Types.newParameterizedType(List::class.java, MoralisSolanaNFTAssetResponse::class.java),
    )
    private val walletAdapter = moshi.adapter(MoralisWalletNFTsResponse::class.java)

    private val legacyApi: MoralisSolanaApi = mockk()
    private val walletApi: MoralisWalletNFTsApi = mockk()
    private val provider = MoralisSolanaNFTProvider(Blockchain.Solana, legacyApi, walletApi)

    private var previousDeps: Pair<BlockchainSdkConfig, BlockchainFeatureToggles>? = null

    @Before
    fun setUp() {
        clearMocks(legacyApi, walletApi)
        previousDeps = runCatching {
            DepsContainer.blockchainSdkConfig to DepsContainer.blockchainFeatureToggles
        }.getOrNull()
        setToggles(isSolanaPnftUniversalApiEnabled = false)
        coEvery { legacyApi.getNFTAssets(address = OWNER) } returns legacy()
    }

    @After
    fun tearDown() {
        val (config, toggles) = previousDeps
            ?: mockk<BlockchainSdkConfig>(relaxed = true) to BlockchainFeatureToggles(isYieldSupplyEnabled = false)
        DepsContainer.onInit(config = config, featureToggles = toggles)
    }

    @Test
    fun `GIVEN both calls succeed WHEN getCollections THEN legacy and wallet assets are returned`() = runTest {
        // Arrange
        coEvery { walletApi.getWalletNFTs(address = OWNER, tokenStandards = any(), cursor = null) } returns
            wallet(MoralisSolanaFixtures.coreResponse).copy(cursor = null)

        // Act
        val collections = provider.getCollections(OWNER)

        // Assert
        assertThat(collections.flatMap { it.assets }.map { (it.identifier as NFTAsset.Identifier.Solana).tokenAddress })
            .containsExactly(
                "Mint1",
                "Mint2",
                "Mint3",
                "CoreAsset1111111111111111111111111111111111",
                "CoreAsset2222222222222222222222222222222222",
            )
    }

    @Test
    fun `GIVEN pNFT toggle is on WHEN getCollections THEN Core and pNFT standards are requested`() = runTest {
        // Arrange
        setToggles(isSolanaPnftUniversalApiEnabled = true)
        coEvery { walletApi.getWalletNFTs(address = OWNER, tokenStandards = any(), cursor = null) } returns
            wallet(MoralisSolanaFixtures.coreResponse).copy(cursor = null)

        // Act
        provider.getCollections(OWNER)

        // Assert
        coVerify(exactly = 1) {
            walletApi.getWalletNFTs(address = OWNER, tokenStandards = "MplCore,ProgrammableNft", cursor = null)
        }
    }

    @Test
    fun `GIVEN pNFT toggle is off WHEN getCollections THEN only Core is requested`() = runTest {
        // Arrange
        coEvery { walletApi.getWalletNFTs(address = OWNER, tokenStandards = any(), cursor = null) } returns
            wallet(MoralisSolanaFixtures.coreResponse).copy(cursor = null)

        // Act
        provider.getCollections(OWNER)

        // Assert
        coVerify(exactly = 1) { walletApi.getWalletNFTs(address = OWNER, tokenStandards = "MplCore", cursor = null) }
    }

    @Test
    fun `GIVEN wallet call keeps failing WHEN getCollections THEN it fails instead of returning the legacy list`() =
        runTest {
            // Arrange
            coEvery { walletApi.getWalletNFTs(address = OWNER, tokenStandards = any(), cursor = null) } throws
                IOException("429 Too Many Requests")

            // Act
            val error = failure { provider.getCollections(OWNER) }

            // Assert
            assertThat(error).isInstanceOf(IOException::class.java)
            assertThat(error).hasMessageThat().isEqualTo("429 Too Many Requests")
        }

    @Test
    fun `GIVEN Moralis reports a failed chain WHEN getCollections THEN it fails`() = runTest {
        // Arrange
        coEvery { walletApi.getWalletNFTs(address = OWNER, tokenStandards = any(), cursor = null) } returns
            wallet(MoralisSolanaFixtures.failedChainResponse)

        // Act
        val error = failure { provider.getCollections(OWNER) }

        // Assert
        assertThat(error).isInstanceOf(IllegalStateException::class.java)
        assertThat(error).hasMessageThat().startsWith("Moralis failed chains:")
    }

    @Test
    fun `GIVEN a later wallet page keeps failing WHEN getCollections THEN it fails instead of returning a partial list`() =
        runTest {
            // Arrange
            coEvery { walletApi.getWalletNFTs(address = OWNER, tokenStandards = any(), cursor = null) } returns
                wallet(MoralisSolanaFixtures.coreResponse)
            coEvery { walletApi.getWalletNFTs(address = OWNER, tokenStandards = any(), cursor = "next-page") } throws
                IOException("timeout")

            // Act
            val error = failure { provider.getCollections(OWNER) }

            // Assert
            assertThat(error).hasMessageThat().isEqualTo("timeout")
        }

    @Test
    fun `GIVEN Core NFTs toggle is off WHEN getCollections THEN only the legacy list is loaded`() = runTest {
        // Arrange
        DepsContainer.onInit(
            config = mockk(relaxed = true),
            featureToggles = BlockchainFeatureToggles(isYieldSupplyEnabled = false, isSolanaCoreNftEnabled = false),
        )

        // Act
        val collections = provider.getCollections(OWNER)

        // Assert
        assertThat(collections.flatMap { it.assets }.map { (it.identifier as NFTAsset.Identifier.Solana).tokenAddress })
            .containsExactly("Mint1", "Mint2", "Mint3")
        coVerify(exactly = 0) { walletApi.getWalletNFTs(address = any(), tokenStandards = any(), cursor = any()) }
    }

    @Test
    fun `GIVEN legacy call fails WHEN getCollections THEN it fails`() = runTest {
        // Arrange
        coEvery { legacyApi.getNFTAssets(address = OWNER) } throws IOException("legacy down")
        coEvery { walletApi.getWalletNFTs(address = OWNER, tokenStandards = any(), cursor = null) } returns
            wallet(MoralisSolanaFixtures.coreResponse).copy(cursor = null)

        // Act
        val error = failure { provider.getCollections(OWNER) }

        // Assert
        assertThat(error).hasMessageThat().isEqualTo("legacy down")
    }

    private suspend fun failure(block: suspend () -> Unit): Exception? = try {
        block()
        null
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        e
    }

    private fun setToggles(isSolanaPnftUniversalApiEnabled: Boolean) {
        DepsContainer.onInit(
            config = mockk(relaxed = true),
            featureToggles = BlockchainFeatureToggles(
                isYieldSupplyEnabled = false,
                isSolanaCoreNftEnabled = true,
                isSolanaPnftUniversalApiEnabled = isSolanaPnftUniversalApiEnabled,
            ),
        )
    }

    private fun legacy() = requireNotNull(legacyAdapter.fromJson(MoralisSolanaFixtures.legacyOneAddressVariousNames))

    private fun wallet(json: String) = requireNotNull(walletAdapter.fromJson(json))

    private companion object {
        const val OWNER = "Owner"
    }
}