package com.tangem.blockchain.yieldsupply.providers.ethereum.yield

import com.google.common.truth.Truth
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.yieldsupply.providers.ethereum.selector
import com.tangem.common.extensions.hexToBytes
import org.junit.Test

internal class EthereumYieldSupplyNativeReadCallDataTest {
    private val blockchain = Blockchain.Ethereum

    private val tokenContractAddress = "0x1234567890abcdef1234567890abcdef12345678"
    private val tokenAddressData = "0000000000000000000000001234567890abcdef1234567890abcdef12345678".hexToBytes()

    @Test
    fun `method ids match the contract signatures`() {
        Truth.assertThat(EthereumYieldSupplyWrappedNativeCallData.methodId).isEqualTo(selector("wrappedNative()"))
        Truth.assertThat(EthereumYieldSupplyPoolCallData.methodId).isEqualTo(selector("pool()"))
        Truth.assertThat(EthereumYieldSupplyEntrySuspendedCallData(tokenContractAddress).methodId)
            .isEqualTo(selector("entrySuspended(address)"))
    }

    @Test
    fun `wrapped native call data is the bare selector`() {
        Truth.assertThat(EthereumYieldSupplyWrappedNativeCallData.data).isEqualTo("0xeb6d3a11".hexToBytes())
    }

    @Test
    fun `pool call data is the bare selector`() {
        Truth.assertThat(EthereumYieldSupplyPoolCallData.data).isEqualTo("0x16f0115b".hexToBytes())
    }

    @Test
    fun `entry suspended call data encodes the token address`() {
        val callData = EthereumYieldSupplyEntrySuspendedCallData(tokenContractAddress)

        Truth.assertThat(callData.data).isEqualTo("0x729b4fc8".hexToBytes() + tokenAddressData)
        Truth.assertThat(callData.validate(blockchain)).isTrue()
        Truth.assertThat(EthereumYieldSupplyEntrySuspendedCallData(EthereumUtils.ZERO_ADDRESS).validate(blockchain))
            .isFalse()
    }
}