package com.tangem.blockchain.blockchains.katana

import com.google.common.truth.Truth
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkConfig
import com.tangem.blockchain.transactionhistory.DefaultTransactionHistoryProvider
import com.tangem.blockchain.transactionhistory.TransactionHistoryProviderFactory
import com.tangem.blockchain.transactionhistory.blockchains.polygon.EtherscanTransactionHistoryProvider
import org.junit.Test

internal class KatanaTransactionHistoryTest {

    @Test
    fun `Katana uses etherscan transaction history provider when api key is set`() {
        val provider = TransactionHistoryProviderFactory.makeProvider(
            blockchain = Blockchain.Katana,
            config = BlockchainSdkConfig(etherscanApiKey = "key"),
        )

        Truth.assertThat(provider).isInstanceOf(EtherscanTransactionHistoryProvider::class.java)
    }

    @Test
    fun `KatanaTestnet has no transaction history provider`() {
        val provider = TransactionHistoryProviderFactory.makeProvider(
            blockchain = Blockchain.KatanaTestnet,
            config = BlockchainSdkConfig(etherscanApiKey = "key"),
        )

        Truth.assertThat(provider).isEqualTo(DefaultTransactionHistoryProvider)
    }
}