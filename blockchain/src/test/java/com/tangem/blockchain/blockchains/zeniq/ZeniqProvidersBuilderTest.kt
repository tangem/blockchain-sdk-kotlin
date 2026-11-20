package com.tangem.blockchain.blockchains.zeniq

import com.google.common.truth.Truth
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkConfig
import com.tangem.blockchain.common.network.providers.ProviderType
import org.junit.Test

internal class ZeniqProvidersBuilderTest {

    @Test
    fun `ZeniqProvidersBuilder creates providers from public types`() {
        val builder = ZeniqProvidersBuilder(
            providerTypes = listOf(
                ProviderType.Public(url = "https://api.zeniq.network/"),
                ProviderType.Public(url = "https://zsc.nomo.rest/"),
            ),
            config = BlockchainSdkConfig(),
        )

        val providers = builder.build(Blockchain.Zeniq)

        Truth.assertThat(providers.map { it.baseUrl }).containsExactly(
            "https://api.zeniq.network/",
            "https://zsc.nomo.rest/",
        )
    }

    @Test
    fun `ZeniqProvidersBuilder ignores unsupported provider types`() {
        val validUrl = "https://api.zeniq.network/"
        val builder = ZeniqProvidersBuilder(
            providerTypes = listOf(
                ProviderType.NowNodes,
                ProviderType.QuickNode,
                ProviderType.Public(url = validUrl),
            ),
            config = BlockchainSdkConfig(),
        )

        val providers = builder.build(Blockchain.Zeniq)

        Truth.assertThat(providers.map { it.baseUrl }).containsExactly(validUrl)
    }
}