package com.tangem.blockchain.blockchains.ink

import com.google.common.truth.Truth
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkConfig
import com.tangem.blockchain.common.network.providers.ProviderType
import org.junit.Test

internal class InkProvidersBuilderTest {

    @Test
    fun `InkProvidersBuilder creates mainnet providers from public types`() {
        val builder = InkProvidersBuilder(
            providerTypes = listOf(
                ProviderType.Public(url = "https://rpc-gel.inkonchain.com/"),
                ProviderType.Public(url = "https://ink.drpc.org/"),
            ),
            config = BlockchainSdkConfig(),
        )

        val providers = builder.build(Blockchain.Ink)

        Truth.assertThat(providers.map { it.baseUrl }).containsExactly(
            "https://rpc-gel.inkonchain.com/",
            "https://ink.drpc.org/",
        )
    }

    @Test
    fun `InkProvidersBuilder creates testnet provider`() {
        val builder = InkProvidersBuilder(
            providerTypes = emptyList(),
            config = BlockchainSdkConfig(),
        )

        val providers = builder.build(Blockchain.InkTestnet)

        Truth.assertThat(providers.map { it.baseUrl })
            .containsExactly("https://rpc-gel-sepolia.inkonchain.com/")
    }

    @Test
    fun `InkProvidersBuilder ignores unsupported provider types`() {
        val validUrl = "https://rpc-gel.inkonchain.com/"
        val builder = InkProvidersBuilder(
            providerTypes = listOf(
                ProviderType.NowNodes,
                ProviderType.QuickNode,
                ProviderType.Public(url = validUrl),
            ),
            config = BlockchainSdkConfig(),
        )

        val providers = builder.build(Blockchain.Ink)

        Truth.assertThat(providers.map { it.baseUrl }).containsExactly(validUrl)
    }
}