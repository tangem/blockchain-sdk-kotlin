package com.tangem.blockchain.blockchains.xlayer

import com.google.common.truth.Truth
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkConfig
import com.tangem.blockchain.common.network.providers.ProviderType
import org.junit.Test

internal class XLayerProvidersBuilderTest {

    @Test
    fun `XLayerProvidersBuilder creates mainnet providers from public types`() {
        val builder = XLayerProvidersBuilder(
            providerTypes = listOf(
                ProviderType.Public(url = "https://rpc.xlayer.tech/"),
                ProviderType.Public(url = "https://xlayerrpc.okx.com/"),
            ),
            config = BlockchainSdkConfig(),
        )

        val providers = builder.build(Blockchain.XLayer)

        Truth.assertThat(providers.map { it.baseUrl }).containsExactly(
            "https://rpc.xlayer.tech/",
            "https://xlayerrpc.okx.com/",
        )
    }

    @Test
    fun `XLayerProvidersBuilder creates testnet provider`() {
        val builder = XLayerProvidersBuilder(
            providerTypes = emptyList(),
            config = BlockchainSdkConfig(),
        )

        val providers = builder.build(Blockchain.XLayerTestnet)

        Truth.assertThat(providers.map { it.baseUrl }).containsExactly("https://testrpc.xlayer.tech/")
    }

    @Test
    fun `XLayerProvidersBuilder ignores unsupported provider types`() {
        val validUrl = "https://rpc.xlayer.tech/"
        val builder = XLayerProvidersBuilder(
            providerTypes = listOf(
                ProviderType.NowNodes,
                ProviderType.QuickNode,
                ProviderType.Public(url = validUrl),
            ),
            config = BlockchainSdkConfig(),
        )

        val providers = builder.build(Blockchain.XLayer)

        Truth.assertThat(providers.map { it.baseUrl }).containsExactly(validUrl)
    }
}