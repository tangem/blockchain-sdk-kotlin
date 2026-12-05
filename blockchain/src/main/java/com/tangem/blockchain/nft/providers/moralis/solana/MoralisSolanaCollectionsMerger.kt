package com.tangem.blockchain.nft.providers.moralis.solana

import com.tangem.blockchain.nft.models.NFTAsset
import com.tangem.blockchain.nft.models.NFTCollection

/**
 * Core assets and pNFTs come from a second endpoint; they are merged before collections are shown so a collection
 * holding both stays one collection. A wallet asset without its own description shows the collection's, and a
 * collection without a logo takes the first wallet asset's image.
 *
 * Both endpoints return a pNFT. The legacy copy stays in place, so its collection, identifier and images don't depend
 * on whether the second call succeeded; the wallet copy only fills its name, description and traits, which the legacy
 * endpoint misses for some collections (Collector Crypt). It fills them only when it carries at least as many traits,
 * so an empty metadata object can't wipe a complete card.
 */
internal object MoralisSolanaCollectionsMerger {

    fun merge(legacy: List<NFTCollection>, wallet: List<NFTCollection>): List<NFTCollection> {
        if (wallet.isEmpty()) return legacy

        val legacyAddresses = legacy.flatMap { it.assets }.mapNotNullTo(mutableSetOf()) { it.tokenAddress() }
        val walletCopies = wallet.flatMap { it.assets }
            .filter { it.tokenAddress() in legacyAddresses }
            .associateBy { it.tokenAddress() }
        val filledLegacy = legacy.map { collection ->
            val assets = collection.assets.map { asset ->
                walletCopies[asset.tokenAddress()]?.let { asset.filledWith(it) } ?: asset
            }
            collection.copy(assets = assets)
        }
        val walletOnly = wallet.mapNotNull { collection -> collection.without(legacyAddresses) }

        return join(legacy = filledLegacy, wallet = walletOnly)
    }

    private fun join(legacy: List<NFTCollection>, wallet: List<NFTCollection>): List<NFTCollection> {
        val walletByIdentifier = wallet.associateBy { it.identifier }
        val merged = legacy.map { collection ->
            val walletCollection = walletByIdentifier[collection.identifier] ?: return@map collection
            val walletAssets = walletCollection.assets.map { asset ->
                asset.copy(description = asset.description ?: collection.description)
            }
            val assets = collection.assets + walletAssets
            collection.copy(
                assets = assets,
                count = assets.size,
                logoUrl = collection.logoUrl ?: walletCollection.logoUrl,
            )
        }
        val legacyIdentifiers = legacy.map { it.identifier }.toSet()
        return merged + wallet.filterNot { it.identifier in legacyIdentifiers }
    }

    private fun NFTAsset.filledWith(walletCopy: NFTAsset): NFTAsset {
        if (walletCopy.traits.isEmpty() || walletCopy.traits.size < traits.size) return this

        return copy(
            name = walletCopy.name ?: name,
            description = walletCopy.description ?: description,
            media = media ?: walletCopy.media,
            traits = walletCopy.traits,
        )
    }

    private fun NFTCollection.without(addresses: Set<String>): NFTCollection? {
        val remaining = assets.filterNot { it.tokenAddress() in addresses }
        return when {
            remaining.isEmpty() -> null
            remaining.size == assets.size -> this
            else -> copy(
                assets = remaining,
                count = remaining.size,
                logoUrl = remaining.firstNotNullOfOrNull { it.media?.imageUrl },
            )
        }
    }

    private fun NFTAsset.tokenAddress(): String? = (identifier as? NFTAsset.Identifier.Solana)?.tokenAddress
}