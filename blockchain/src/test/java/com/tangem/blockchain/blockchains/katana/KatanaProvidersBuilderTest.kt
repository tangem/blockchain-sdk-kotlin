package com.tangem.blockchain.blockchains.katana

import com.google.common.truth.Truth
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkConfig
import com.tangem.blockchain.common.network.providers.ProviderType
import org.junit.Test

internal class KatanaProvidersBuilderTest {

    @Test
    fun `KatanaProvidersBuilder creates mainnet providers from public types`() {
        val builder = KatanaProvidersBuilder(
            providerTypes = listOf(
                ProviderType.Public(url = "https://rpc.katana.network/"),
                ProviderType.Public(url = "https://rpc.katanarpc.com/"),
                ProviderType.Public(url = "https://katana.drpc.org/"),
            ),
            config = BlockchainSdkConfig(),
        )

        val providers = builder.build(Blockchain.Katana)

        Truth.assertThat(providers.map { it.baseUrl }).containsExactly(
            "https://rpc.katana.network/",
            "https://rpc.katanarpc.com/",
            "https://katana.drpc.org/",
        ).inOrder()
    }

    @Test
    fun `KatanaProvidersBuilder creates testnet provider`() {
        val builder = KatanaProvidersBuilder(
            providerTypes = emptyList(),
            config = BlockchainSdkConfig(),
        )

        val providers = builder.build(Blockchain.KatanaTestnet)

        Truth.assertThat(providers.map { it.baseUrl }).containsExactly("https://rpc-bokuto.katanarpc.com/")
    }

    @Test
    fun `KatanaProvidersBuilder ignores unsupported provider types`() {
        val validUrl = "https://rpc.katana.network/"
        val builder = KatanaProvidersBuilder(
            providerTypes = listOf(
                ProviderType.NowNodes,
                ProviderType.QuickNode,
                ProviderType.Public(url = validUrl),
            ),
            config = BlockchainSdkConfig(),
        )

        val providers = builder.build(Blockchain.Katana)

        Truth.assertThat(providers.map { it.baseUrl }).containsExactly(validUrl)
    }
}