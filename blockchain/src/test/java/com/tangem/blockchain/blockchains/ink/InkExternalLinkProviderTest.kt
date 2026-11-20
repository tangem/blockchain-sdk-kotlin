package com.tangem.blockchain.blockchains.ink

import com.google.common.truth.Truth
import com.tangem.blockchain.externallinkprovider.TxExploreState
import com.tangem.blockchain.externallinkprovider.providers.InkExternalLinkProvider
import com.tangem.blockchain.nft.models.NFTAsset
import org.junit.Test
import java.math.BigInteger

internal class InkExternalLinkProviderTest {

    @Test
    fun `InkExternalLinkProvider mainnet has correct explorer URL`() {
        val provider = InkExternalLinkProvider(isTestnet = false)

        Truth.assertThat(provider.explorerBaseUrl).isEqualTo("https://explorer.inkonchain.com/")
    }

    @Test
    fun `InkExternalLinkProvider testnet has correct explorer URL`() {
        val provider = InkExternalLinkProvider(isTestnet = true)

        Truth.assertThat(provider.explorerBaseUrl).isEqualTo("https://explorer-sepolia.inkonchain.com/")
    }

    @Test
    fun `InkExternalLinkProvider mainnet generates correct wallet URL`() {
        val provider = InkExternalLinkProvider(isTestnet = false)

        val url = provider.explorerUrl(WALLET_ADDRESS, null)

        Truth.assertThat(url).isEqualTo("https://explorer.inkonchain.com/address/$WALLET_ADDRESS")
    }

    @Test
    fun `InkExternalLinkProvider testnet generates correct transaction URL`() {
        val provider = InkExternalLinkProvider(isTestnet = true)
        val txHash = "0xde6081b2086c9055961202ee93fdf9fbc2b6b8a0f0c53c79583fd9d2ff5e01a3"

        val txState = provider.getExplorerTxUrl(txHash)

        Truth.assertThat(txState)
            .isEqualTo(TxExploreState.Url("https://explorer-sepolia.inkonchain.com/tx/$txHash"))
    }

    @Test
    fun `InkExternalLinkProvider generates Blockscout NFT instance URL`() {
        val provider = InkExternalLinkProvider(isTestnet = false)
        val contractAddress = "0xabcdefabcdefabcdefabcdefabcdefabcdefabcd"
        val identifier = NFTAsset.Identifier.EVM(
            tokenId = BigInteger.valueOf(42),
            tokenAddress = contractAddress,
            contractType = NFTAsset.Identifier.EVM.ContractType.ERC721,
        )

        val url = provider.getNFTExplorerUrl(identifier)

        Truth.assertThat(url).isEqualTo("https://explorer.inkonchain.com/token/$contractAddress/instance/42")
    }

    @Test
    fun `InkExternalLinkProvider has no testnet faucet`() {
        Truth.assertThat(InkExternalLinkProvider(isTestnet = true).testNetTopUpUrl).isNull()
        Truth.assertThat(InkExternalLinkProvider(isTestnet = false).testNetTopUpUrl).isNull()
    }

    @Test
    fun `InkExternalLinkProvider ignores contract address in explorer URL`() {
        val provider = InkExternalLinkProvider(isTestnet = false)
        val contractAddress = "0xabcdefabcdefabcdefabcdefabcdefabcdefabcd"

        val url = provider.explorerUrl(WALLET_ADDRESS, contractAddress)

        Truth.assertThat(url).isEqualTo("https://explorer.inkonchain.com/address/$WALLET_ADDRESS")
    }

    private companion object {
        const val WALLET_ADDRESS = "0xF010f34afF5Ddd52aAF7dA02F1D1a2e0cB1f9b9C"
    }
}