package com.tangem.blockchain.yieldsupply.providers.ethereum.factory

import com.google.common.truth.Truth
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.common.extensions.hexToBytes
import org.junit.Test
import java.math.BigDecimal

/**
 * Test for [EthereumYieldSupplyDeployCallData]
 */
internal class EthereumYieldSupplyDeployCallDataTest {
    private val blockchain = Blockchain.Ethereum

    private val signature = "0xcbeda14c".hexToBytes()
    private val walletAddress = "0x1234567890abcdef1234567890abcdef12345678"
    private val tokenContractAddress = "0xabcdefabcdefabcdefabcdefabcdefabcdefabcd"
    private val maxNetworkFee = Amount(Blockchain.Ethereum).copy(
        value = "100".toBigDecimal(),
    )

    private val walletAddressData = "0000000000000000000000001234567890abcdef1234567890abcdef12345678".hexToBytes()
    private val tokenAddressData = "000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd".hexToBytes()
    private val maxNetworkFeeData = "0000000000000000000000000000000000000000000000056bc75e2d63100000".hexToBytes()

    @Test
    fun `Is call data is correct`() {
        val callData = EthereumYieldSupplyDeployCallData(
            address = walletAddress,
            tokenContractAddress = tokenContractAddress,
            maxNetworkFee = maxNetworkFee,
        )
        val expected = signature + walletAddressData + tokenAddressData + maxNetworkFeeData
        Truth.assertThat(callData.data).isEqualTo(expected)
    }

    @Test
    fun `Validate call data`() {
        val validCallData = EthereumYieldSupplyDeployCallData(
            address = walletAddress,
            tokenContractAddress = tokenContractAddress,
            maxNetworkFee = maxNetworkFee,
        )
        Truth.assertThat(validCallData.validate(blockchain)).isTrue()

        val invalidCallData = EthereumYieldSupplyDeployCallData(
            address = "",
            tokenContractAddress = tokenContractAddress,
            maxNetworkFee = maxNetworkFee,
        )
        Truth.assertThat(invalidCallData.validate(blockchain)).isFalse()

        val invalidCallData1 = EthereumYieldSupplyDeployCallData(
            address = walletAddress,
            tokenContractAddress = "",
            maxNetworkFee = maxNetworkFee,
        )
        Truth.assertThat(invalidCallData1.validate(blockchain)).isFalse()

        val invalidCallData2 = EthereumYieldSupplyDeployCallData(
            address = walletAddress,
            tokenContractAddress = tokenContractAddress,
            maxNetworkFee = Amount(Blockchain.Ethereum).copy(value = BigDecimal.ZERO),
        )
        Truth.assertThat(invalidCallData2.validate(blockchain)).isFalse()

        val invalidCallData3 = EthereumYieldSupplyDeployCallData(
            address = EthereumUtils.ZERO_ADDRESS,
            tokenContractAddress = tokenContractAddress,
            maxNetworkFee = maxNetworkFee,
        )
        Truth.assertThat(invalidCallData3.validate(blockchain)).isFalse()

        val invalidCallData4 = EthereumYieldSupplyDeployCallData(
            address = walletAddress,
            tokenContractAddress = EthereumUtils.ZERO_ADDRESS,
            maxNetworkFee = maxNetworkFee,
        )
        Truth.assertThat(invalidCallData4.validate(blockchain)).isFalse()

        val invalidCallData5 = EthereumYieldSupplyDeployCallData(
            address = "0xG234567890123456789012345678901234567890",
            tokenContractAddress = tokenContractAddress,
            maxNetworkFee = maxNetworkFee,
        )
        Truth.assertThat(invalidCallData5.validate(blockchain)).isFalse()

        val invalidCallData6 = EthereumYieldSupplyDeployCallData(
            address = walletAddress,
            tokenContractAddress = "0xG234567890123456789012345678901234567890",
            maxNetworkFee = maxNetworkFee,
        )
        Truth.assertThat(invalidCallData6.validate(blockchain)).isFalse()
    }

    @Test
    fun `decode gives the owner, the token and the max fee in the smallest units`() {
        val rawData = "0xcbeda14c0000000000000000000000001234567890abcdef1234567890abcdef12345678000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd0000000000000000000000000000000000000000000000056bc75e2d63100000"

        val actual = EthereumYieldSupplyDeployCallData.decode(rawData)

        Truth.assertThat(actual).isNotNull()
        Truth.assertThat(actual!!.address).isEqualTo(walletAddress)
        Truth.assertThat(actual.tokenContractAddress).isEqualTo(tokenContractAddress)
        Truth.assertThat(actual.maxNetworkFee.value).isEqualTo(BigDecimal("100000000000000000000"))
        Truth.assertThat(actual.data).isEqualTo(signature + walletAddressData + tokenAddressData + maxNetworkFeeData)
    }

    @Test
    fun `decode keeps a zero max fee of a wrapped native token valid`() {
        val rawData = "0xcbeda14c0000000000000000000000001234567890abcdef1234567890abcdef12345678000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd0000000000000000000000000000000000000000000000000000000000000000"

        val actual = EthereumYieldSupplyDeployCallData.decode(rawData)

        Truth.assertThat(actual).isNotNull()
        Truth.assertThat(actual!!.maxNetworkFee.value).isEqualTo(BigDecimal.ZERO)
        Truth.assertThat(actual.validate(blockchain)).isTrue()
    }

    @Test
    fun `decode refuses anything but a flat deployYieldModule call`() {
        val anotherMethod = "0xebd4b81c0000000000000000000000001234567890abcdef1234567890abcdef12345678000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd0000000000000000000000000000000000000000000000056bc75e2d63100000"
        val extraBytes = "0xcbeda14c0000000000000000000000001234567890abcdef1234567890abcdef12345678000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd0000000000000000000000000000000000000000000000056bc75e2d6310000000"
        val cutShort = "0xcbeda14c0000000000000000000000001234567890abcdef1234567890abcdef12345678000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd"
        val dirtyOwner = "0xcbeda14c1000000000000000000000001234567890abcdef1234567890abcdef12345678000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd0000000000000000000000000000000000000000000000056bc75e2d63100000"
        val zeroToken = "0xcbeda14c0000000000000000000000001234567890abcdef1234567890abcdef1234567800000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000056bc75e2d63100000"
        val feeAboveUint240 = "0xcbeda14c0000000000000000000000001234567890abcdef1234567890abcdef12345678000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd0100000000000000000000000000000000000000000000000000000000000000"
        val notHex = "0xcbeda14czz"

        listOf(anotherMethod, extraBytes, cutShort, dirtyOwner, zeroToken, feeAboveUint240, notHex).forEach { rawData ->
            Truth.assertThat(EthereumYieldSupplyDeployCallData.decode(rawData)).isNull()
        }
    }
}