package com.tangem.blockchain.blockchains.zeniq

import com.google.common.truth.Truth
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.externallinkprovider.TxExploreState
import org.junit.Test

internal class ZeniqExternalLinkProviderTest {

    private val blockchain = Blockchain.Zeniq

    @Test
    fun `Zeniq generates correct wallet URL`() {
        val walletAddress = "0x827213ED1b09be1Ba6501d26BABD440772834c4A"

        val url = blockchain.getExploreUrl(walletAddress)

        Truth.assertThat(url).isEqualTo("https://zeniqscan.com/address/$walletAddress")
    }

    @Test
    fun `Zeniq generates correct transaction URL`() {
        val txHash = "0x92ecdf63cfe92222524c70367299014dfd6096a9bdb43982b726208329503641"

        val txState = blockchain.getExploreTxUrl(txHash)

        Truth.assertThat(txState).isEqualTo(TxExploreState.Url("https://zeniqscan.com/tx/$txHash"))
    }

    @Test
    fun `Zeniq has no testnet faucet`() {
        Truth.assertThat(blockchain.getTestnetTopUpUrl()).isNull()
    }
}