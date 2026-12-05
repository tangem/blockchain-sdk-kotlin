package com.tangem.blockchain.nft.providers.moralis.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.nft.models.NFTAsset
import com.tangem.blockchain.nft.models.NFTCollection
import org.junit.Test

internal class MoralisSolanaCollectionsMergerTest {

    @Test
    fun `core assets join the legacy collection with the same address`() {
        val legacy = listOf(collection("CC", "pnft"))
        val core = listOf(collection("CC", "core"))

        val merged = MoralisSolanaCollectionsMerger.merge(legacy, core)

        assertThat(merged).hasSize(1)
        assertThat(merged.single().assets.map { it.identifier.stringValue() }).containsExactly("pnft", "core").inOrder()
        assertThat(merged.single().count).isEqualTo(2)
    }

    @Test
    fun `legacy logo is kept when core assets merge into it`() {
        val legacy = listOf(collection("CC", "pnft").copy(logoUrl = "https://legacy.example.com/logo.png"))
        val core = listOf(collection("CC", "core").copy(logoUrl = "https://core.example.com/first-asset.png"))

        val merged = MoralisSolanaCollectionsMerger.merge(legacy, core)

        assertThat(merged.single().logoUrl).isEqualTo("https://legacy.example.com/logo.png")
    }

    @Test
    fun `GIVEN legacy collection without a logo WHEN core assets merge THEN the first core image is its logo`() {
        // Arrange
        val legacy = listOf(collection("CC", "pnft"))
        val core = listOf(collection("CC", "core").copy(logoUrl = "https://core.example.com/first-asset.png"))

        // Act
        val merged = MoralisSolanaCollectionsMerger.merge(legacy, core)

        // Assert
        assertThat(merged.single().logoUrl).isEqualTo("https://core.example.com/first-asset.png")
    }

    @Test
    fun `GIVEN core asset without a description WHEN merged THEN it shows the legacy collection description`() {
        // Arrange
        val legacy = listOf(collection("CC", "pnft").copy(description = "Graded cards"))
        val core = listOf(collection("CC", "core"))

        // Act
        val merged = MoralisSolanaCollectionsMerger.merge(legacy, core)

        // Assert
        assertThat(merged.single().assets.map { it.description }).containsExactly(null, "Graded cards").inOrder()
    }

    @Test
    fun `core collection without a legacy match is appended`() {
        val merged = MoralisSolanaCollectionsMerger.merge(listOf(collection("A", "a")), listOf(collection("B", "b")))

        assertThat(merged.map { it.identifier }).containsExactly(
            NFTCollection.Identifier.Solana("A"),
            NFTCollection.Identifier.Solana("B"),
        ).inOrder()
    }

    @Test
    fun `without core assets legacy collections are returned as is`() {
        val legacy = listOf(collection("A", "a"))

        assertThat(MoralisSolanaCollectionsMerger.merge(legacy, emptyList())).isSameInstanceAs(legacy)
    }

    @Test
    fun `GIVEN legacy pNFT without traits WHEN wallet copy has traits THEN legacy copy is filled in place`() {
        // Arrange
        val legacyAsset = asset("CC", "mint").copy(name = "Legacy", media = media("legacy.png"))
        val legacy = listOf(collection("CC", legacyAsset))
        val walletCopy = asset("Other", "mint").copy(
            name = "Pikachu",
            description = "Graded card",
            media = media("wallet.png"),
            traits = listOf(NFTAsset.Trait("Category", "Pokemon")),
        )
        val wallet = listOf(collection("Other", walletCopy))

        // Act
        val merged = MoralisSolanaCollectionsMerger.merge(legacy, wallet)

        // Assert
        val expected = legacyAsset.copy(
            name = "Pikachu",
            description = "Graded card",
            traits = listOf(NFTAsset.Trait("Category", "Pokemon")),
        )
        assertThat(merged).containsExactly(collection("CC", expected))
    }

    @Test
    fun `GIVEN wallet copy with fewer traits WHEN merged THEN legacy copy is kept`() {
        // Arrange
        val legacyAsset = asset("CC", "mint").copy(
            traits = listOf(NFTAsset.Trait("Category", "Pokemon"), NFTAsset.Trait("Grade", "10")),
        )
        val walletCopy = asset("CC", "mint").copy(name = "Wallet", traits = listOf(NFTAsset.Trait("Grade", "10")))

        // Act
        val merged = MoralisSolanaCollectionsMerger.merge(
            listOf(collection("CC", legacyAsset)),
            listOf(collection("CC", walletCopy)),
        )

        // Assert
        assertThat(merged).containsExactly(collection("CC", legacyAsset))
    }

    @Test
    fun `GIVEN wallet copy without traits WHEN merged THEN legacy copy is kept`() {
        // Arrange
        val legacyAsset = asset("CC", "mint")
        val walletCopy = asset("CC", "mint").copy(name = "Wallet", description = "Wallet description")

        // Act
        val merged = MoralisSolanaCollectionsMerger.merge(
            listOf(collection("CC", legacyAsset)),
            listOf(collection("CC", walletCopy)),
        )

        // Assert
        assertThat(merged).containsExactly(collection("CC", legacyAsset))
    }

    @Test
    fun `GIVEN legacy pNFT without media WHEN filled THEN wallet image is shown`() {
        // Arrange
        val legacyAsset = asset("CC", "mint")
        val walletCopy = asset("CC", "mint").copy(
            media = media("wallet.png"),
            traits = listOf(NFTAsset.Trait("Category", "Pokemon")),
        )

        // Act
        val merged = MoralisSolanaCollectionsMerger.merge(
            listOf(collection("CC", legacyAsset)),
            listOf(collection("CC", walletCopy)),
        )

        // Assert
        assertThat(merged.single().assets.single().media).isEqualTo(media("wallet.png"))
    }

    @Test
    fun `GIVEN pNFT missing from legacy WHEN merged THEN it joins the collection with the same address`() {
        // Arrange
        val legacy = listOf(collection("CC", "known"))
        val wallet = listOf(collection("CC", asset("CC", "known"), asset("CC", "new")))

        // Act
        val merged = MoralisSolanaCollectionsMerger.merge(legacy, wallet)

        // Assert
        assertThat(merged.single().assets.map { it.identifier.stringValue() }).containsExactly("known", "new").inOrder()
        assertThat(merged.single().count).isEqualTo(2)
    }

    @Test
    fun `GIVEN wallet collection with a legacy pNFT first WHEN appended THEN its logo comes from the remaining asset`() {
        // Arrange
        val legacy = listOf(collection("CC", "known"))
        val wallet = listOf(
            collection(
                "Other",
                asset("Other", "known").copy(media = media("known.png")),
                asset("Other", "new").copy(media = media("new.png")),
            ).copy(logoUrl = "known.png"),
        )

        // Act
        val merged = MoralisSolanaCollectionsMerger.merge(legacy, wallet)

        // Assert
        val appended = merged.last()
        assertThat(appended.assets.map { it.identifier.stringValue() }).containsExactly("new")
        assertThat(appended.count).isEqualTo(1)
        assertThat(appended.logoUrl).isEqualTo("new.png")
    }

    private fun collection(address: String, asset: String): NFTCollection = collection(address, asset(address, asset))

    private fun collection(address: String, vararg assets: NFTAsset) = NFTCollection(
        name = address,
        identifier = NFTCollection.Identifier.Solana(address),
        blockchainId = "solana",
        description = null,
        logoUrl = null,
        count = assets.size,
        assets = assets.toList(),
    )

    private fun asset(collectionAddress: String, tokenAddress: String) = NFTAsset(
        identifier = NFTAsset.Identifier.Solana(tokenAddress, null),
        collectionIdentifier = NFTCollection.Identifier.Solana(collectionAddress),
        blockchainId = "solana",
        contractType = "",
        owner = "Owner",
        name = tokenAddress,
        description = null,
        salePrice = null,
        rarity = null,
        media = null,
        traits = emptyList(),
        amount = 1.toBigInteger(),
        decimals = 0,
    )

    private fun media(imageUrl: String) = NFTAsset.Media(animationUrl = null, imageUrl = imageUrl)

    private fun NFTAsset.Identifier.stringValue() = (this as NFTAsset.Identifier.Solana).tokenAddress
}