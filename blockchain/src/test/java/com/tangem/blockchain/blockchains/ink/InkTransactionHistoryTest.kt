package com.tangem.blockchain.blockchains.ink

import com.google.common.truth.Truth
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkConfig
import com.tangem.blockchain.transactionhistory.TransactionHistoryProviderFactory
import com.tangem.blockchain.transactionhistory.blockchains.polygon.EtherscanTransactionHistoryProvider
import org.junit.Test

internal class InkTransactionHistoryTest {

    @Test
    fun `Ink uses etherscan compatible transaction history provider without api key`() {
        listOf(Blockchain.Ink, Blockchain.InkTestnet).forEach { blockchain ->
            val provider = TransactionHistoryProviderFactory.makeProvider(
                blockchain = blockchain,
                config = BlockchainSdkConfig(),
            )

            Truth.assertThat(provider).isInstanceOf(EtherscanTransactionHistoryProvider::class.java)
        }
    }
}