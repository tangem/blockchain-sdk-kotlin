package com.tangem.blockchain.yieldsupply.providers.ethereum.aave

import com.google.common.truth.Truth
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.yieldsupply.providers.ethereum.selector
import com.tangem.common.extensions.hexToBytes
import org.junit.Test

internal class AaveV3VirtualUnderlyingBalanceCallDataTest {
    private val blockchain = Blockchain.Ethereum

    private val tokenContractAddress = "0x1234567890abcdef1234567890abcdef12345678"
    private val tokenAddressData = "0000000000000000000000001234567890abcdef1234567890abcdef12345678".hexToBytes()

    @Test
    fun `method id matches the contract signature`() {
        Truth.assertThat(AaveV3VirtualUnderlyingBalanceCallData(tokenContractAddress).methodId)
            .isEqualTo(selector("getVirtualUnderlyingBalance(address)"))
    }

    @Test
    fun `virtual underlying balance call data encodes the asset address`() {
        val callData = AaveV3VirtualUnderlyingBalanceCallData(tokenContractAddress)

        Truth.assertThat(callData.data).isEqualTo("0x6fb07f96".hexToBytes() + tokenAddressData)
        Truth.assertThat(callData.validate(blockchain)).isTrue()
        Truth.assertThat(AaveV3VirtualUnderlyingBalanceCallData("").validate(blockchain)).isFalse()
    }
}