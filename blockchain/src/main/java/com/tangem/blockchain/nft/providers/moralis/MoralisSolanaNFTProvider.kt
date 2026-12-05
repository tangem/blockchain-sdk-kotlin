package com.tangem.blockchain.nft.providers.moralis

import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.di.DepsContainer
import com.tangem.blockchain.common.logging.AddHeaderInterceptor
import com.tangem.blockchain.common.moralis.MoralisConstants
import com.tangem.blockchain.network.createRetrofitInstance
import com.tangem.blockchain.nft.NFTProvider
import com.tangem.blockchain.nft.models.NFTAsset
import com.tangem.blockchain.nft.models.NFTCollection
import com.tangem.blockchain.nft.models.SolanaNFTTokenStandard
import com.tangem.blockchain.nft.providers.moralis.solana.MoralisCursorPaginator
import com.tangem.blockchain.nft.providers.moralis.solana.MoralisSolanaCollectionsMerger
import com.tangem.blockchain.nft.providers.moralis.solana.MoralisSolanaLegacyNFTMapper
import com.tangem.blockchain.nft.providers.moralis.solana.MoralisSolanaWalletNFTMapper
import com.tangem.blockchain.nft.providers.moralis.solana.Page
import com.tangem.blockchain.nft.providers.moralis.solana.network.MoralisSolanaApi
import com.tangem.blockchain.nft.providers.moralis.solana.network.MoralisWalletNFTsApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

internal class MoralisSolanaNFTProvider(
    private val blockchain: Blockchain,
    private val moralisSolanaApi: MoralisSolanaApi,
    private val walletNFTsApi: MoralisWalletNFTsApi,
) : NFTProvider {

    private val paginator = MoralisCursorPaginator()
    private val walletMapper = MoralisSolanaWalletNFTMapper(blockchain)
    private val legacyMapper = MoralisSolanaLegacyNFTMapper(blockchain)

    constructor(blockchain: Blockchain, apiKey: String?) : this(
        blockchain = blockchain,
        moralisSolanaApi = createApi(MoralisConstants.SOLANA_GATEWAY_API_URL, apiKey),
        walletNFTsApi = createApi(MoralisConstants.API_URL, apiKey),
    )

    /**
     * Fails when any Moralis call fails, even if the other one answered: a partial list can't be told from a complete
     * one, and replacing the cached list with it would hide the user's NFTs.
     */
    override suspend fun getCollections(walletAddress: String): List<NFTCollection> = coroutineScope {
        val wallet = if (DepsContainer.blockchainFeatureToggles.isSolanaCoreNftEnabled) {
            async { getWalletCollections(walletAddress) }
        } else {
            null
        }
        val legacy = getLegacyCollections(walletAddress)
        MoralisSolanaCollectionsMerger.merge(legacy = legacy, wallet = wallet?.await().orEmpty())
    }

    private suspend fun getWalletCollections(walletAddress: String): List<NFTCollection> {
        val tokenStandards = walletTokenStandards()
        val items = paginator.loadAll { cursor ->
            val response = walletNFTsApi.getWalletNFTs(
                address = walletAddress,
                tokenStandards = tokenStandards.joinToString(separator = ","),
                cursor = cursor,
            )
            // Moralis reports a failed chain inside an HTTP 200, alongside whatever the page still holds. That page
            // may be incomplete, so it fails like any other.
            val failedChains = response.meta?.failedChains
            if (!failedChains.isNullOrEmpty()) error("Moralis failed chains: $failedChains")
            Page(items = response.result.orEmpty(), nextCursor = response.cursor)
        }
        return walletMapper.toCollections(items, owner = walletAddress, tokenStandards = tokenStandards)
    }

    private fun walletTokenStandards(): Set<String> =
        if (DepsContainer.blockchainFeatureToggles.isSolanaPnftUniversalApiEnabled) {
            setOf(SolanaNFTTokenStandard.MPL_CORE, SolanaNFTTokenStandard.PROGRAMMABLE_NFT)
        } else {
            setOf(SolanaNFTTokenStandard.MPL_CORE)
        }

    private suspend fun getLegacyCollections(walletAddress: String): List<NFTCollection> =
        legacyMapper.toCollections(moralisSolanaApi.getNFTAssets(address = walletAddress), owner = walletAddress)

    override suspend fun getAssets(
        walletAddress: String,
        collectionIdentifier: NFTCollection.Identifier,
    ): List<NFTAsset> {
        throw UnsupportedOperationException(
            "Use getCollections() to get all assets grouped into collection",
        )
    }

    override suspend fun getAsset(
        collectionIdentifier: NFTCollection.Identifier,
        assetIdentifier: NFTAsset.Identifier,
    ): NFTAsset? {
        throw UnsupportedOperationException(
            "Moralis Solana NFT API doesn't support this method, use getAssets() instead",
        )
    }

    override suspend fun getSalePrice(
        collectionIdentifier: NFTCollection.Identifier,
        assetIdentifier: NFTAsset.Identifier,
    ): NFTAsset.SalePrice? {
        throw UnsupportedOperationException("Moralis Solana NFT API doesn't support this method")
    }

    private companion object {
        inline fun <reified T> createApi(baseUrl: String, apiKey: String?): T = createRetrofitInstance(
            baseUrl = baseUrl,
            headerInterceptors = listOf(
                AddHeaderInterceptor(headers = buildMap { apiKey?.let { put(MoralisConstants.API_KEY_HEADER, it) } }),
            ),
        ).create(T::class.java)
    }
}