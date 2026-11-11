package com.tangem.blockchain.blockchains.katana

import com.google.common.truth.Truth
import com.tangem.blockchain.externallinkprovider.TxExploreState
import com.tangem.blockchain.externallinkprovider.providers.KatanaExternalLinkProvider
import org.junit.Test

internal class KatanaExternalLinkProviderTest {

    @Test
    fun `KatanaExternalLinkProvider mainnet has correct explorer URL`() {
        val provider = KatanaExternalLinkProvider(isTestnet = false)

        Truth.assertThat(provider.explorerBaseUrl).isEqualTo("https://katanascan.com/")
    }

    @Test
    fun `KatanaExternalLinkProvider testnet has correct explorer URL`() {
        val provider = KatanaExternalLinkProvider(isTestnet = true)

        Truth.assertThat(provider.explorerBaseUrl).isEqualTo("https://bokuto.katanascan.com/")
    }

    @Test
    fun `KatanaExternalLinkProvider mainnet generates correct wallet URL`() {
        val provider = KatanaExternalLinkProvider(isTestnet = false)

        val url = provider.explorerUrl(WALLET_ADDRESS, null)

        Truth.assertThat(url).isEqualTo("https://katanascan.com/address/$WALLET_ADDRESS")
    }

    @Test
    fun `KatanaExternalLinkProvider mainnet generates token holder URL for contract address`() {
        val provider = KatanaExternalLinkProvider(isTestnet = false)

        val url = provider.explorerUrl(WALLET_ADDRESS, CONTRACT_ADDRESS)

        Truth.assertThat(url).isEqualTo("https://katanascan.com/token/$CONTRACT_ADDRESS?a=$WALLET_ADDRESS")
    }

    @Test
    fun `KatanaExternalLinkProvider testnet generates correct transaction URL`() {
        val provider = KatanaExternalLinkProvider(isTestnet = true)
        val txHash = "0x3fd5658509a82cd2ba8daf06c6272b9fc7f5543a61d3f5a6a1a5702f35fa80b8"

        val txState = provider.getExplorerTxUrl(txHash)

        Truth.assertThat(txState).isEqualTo(TxExploreState.Url("https://bokuto.katanascan.com/tx/$txHash"))
    }

    @Test
    fun `KatanaExternalLinkProvider has no testnet faucet`() {
        Truth.assertThat(KatanaExternalLinkProvider(isTestnet = true).testNetTopUpUrl).isNull()
        Truth.assertThat(KatanaExternalLinkProvider(isTestnet = false).testNetTopUpUrl).isNull()
    }

    private companion object {
        const val WALLET_ADDRESS = "0xF010f34afF5Ddd52aAF7dA02F1D1a2e0cB1f9b9C"
        const val CONTRACT_ADDRESS = "0x4200000000000000000000000000000000000006"
    }
}