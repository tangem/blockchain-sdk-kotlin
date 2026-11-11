package com.tangem.blockchain.blockchains.zeniq

import com.google.common.truth.Truth
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkConfig
import com.tangem.blockchain.transactionhistory.TransactionHistoryProviderFactory
import com.tangem.blockchain.transactionhistory.blockchains.polygon.EtherscanTransactionHistoryProvider
import org.junit.Test

internal class ZeniqTransactionHistoryTest {

    @Test
    fun `Zeniq uses etherscan compatible transaction history provider`() {
        val provider = TransactionHistoryProviderFactory.makeProvider(
            blockchain = Blockchain.Zeniq,
            config = BlockchainSdkConfig(),
        )

        Truth.assertThat(provider).isInstanceOf(EtherscanTransactionHistoryProvider::class.java)
    }
}