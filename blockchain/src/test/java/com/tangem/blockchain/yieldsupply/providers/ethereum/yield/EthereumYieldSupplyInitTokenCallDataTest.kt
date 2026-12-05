package com.tangem.blockchain.yieldsupply.providers.ethereum.yield

import com.google.common.truth.Truth
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.common.extensions.hexToBytes
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger

/**
 * Test for [EthereumYieldSupplyInitTokenCallData]
 */
internal class EthereumYieldSupplyInitTokenCallDataTest {
    private val blockchain = Blockchain.Ethereum

    private val signature = "0xebd4b81c".hexToBytes()
    private val tokenContractAddress = "0xabcdefabcdefabcdefabcdefabcdefabcdefabcd"
    private val maxNetworkFee = Amount(Blockchain.Ethereum).copy(
        value = "100".toBigDecimal(),
    )

    private val tokenAddressData = "000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd".hexToBytes()
    private val maxNetworkFeeData = "0000000000000000000000000000000000000000000000056bc75e2d63100000".hexToBytes()

    @Test
    fun `Is call data is correct`() {
        val callData = EthereumYieldSupplyInitTokenCallData(
            tokenContractAddress = tokenContractAddress,
            maxNetworkFee = maxNetworkFee,
        )
        val expected = signature + tokenAddressData + maxNetworkFeeData
        Truth.assertThat(callData.data).isEqualTo(expected)
    }

    @Test
    fun `WHEN correct data THEN return RESULT`() {
        val rawCallData = "0xebd4b81c000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd" +
            "0000000000000000000000000000000000000000000000056bc75e2d63100000"

        val actual = EthereumYieldSupplyInitTokenCallData.decode(rawCallData)
        val expected = EthereumYieldSupplyInitTokenCallData(
            tokenContractAddress = tokenContractAddress,
            maxNetworkFee = maxNetworkFee,
        )

        Truth.assertThat(actual).isNotNull()
        Truth.assertThat(actual!!.tokenContractAddress).isEqualTo(expected.tokenContractAddress)
    }

    @Test
    fun `WHEN error data THEN return NULL`() {
        val rawCallData = "0xebd4b81c00000000000000000000000a2defabcdefabcdefabcdefabcdefabcdefabcd" +
            "000000000000000000000000000000000000000000000005c75e2d63100000"

        val actual = EthereumYieldSupplyInitTokenCallData.decode(rawCallData)

        Truth.assertThat(actual).isNull()
    }

    @Test
    fun `WHEN wrong method data THEN return NULL`() {
        val rawCallData = "0xc6526dcf0000000000000000000000001234567890abcdef1234567890abcdef12345678" +
            "000000000000000000000000000000000000000000000005c75e2d63100000"

        val actual = EthereumYieldSupplyInitTokenCallData.decode(rawCallData)

        Truth.assertThat(actual).isNull()
    }

    @Test
    fun `Validate call data`() {
        val validCallData = EthereumYieldSupplyInitTokenCallData(
            tokenContractAddress = tokenContractAddress,
            maxNetworkFee = maxNetworkFee,
        )
        Truth.assertThat(validCallData.validate(blockchain)).isTrue()

        val invalidCallData = EthereumYieldSupplyInitTokenCallData(
            tokenContractAddress = "",
            maxNetworkFee = maxNetworkFee,
        )
        Truth.assertThat(invalidCallData.validate(blockchain)).isFalse()

        val invalidCallData1 = EthereumYieldSupplyInitTokenCallData(
            tokenContractAddress = tokenContractAddress,
            maxNetworkFee = Amount(Blockchain.Ethereum).copy(value = BigDecimal.ZERO),
        )
        Truth.assertThat(invalidCallData1.validate(blockchain)).isFalse()

        val invalidCallData2 = EthereumYieldSupplyInitTokenCallData(
            tokenContractAddress = "0xG234567890123456789012345678901234567890",
            maxNetworkFee = maxNetworkFee,
        )
        Truth.assertThat(invalidCallData2.validate(blockchain)).isFalse()

        val invalidCallData3 = EthereumYieldSupplyInitTokenCallData(
            tokenContractAddress = EthereumUtils.ZERO_ADDRESS,
            maxNetworkFee = maxNetworkFee,
        )
        Truth.assertThat(invalidCallData3.validate(blockchain)).isFalse()
    }

    @Test
    fun `decode gives the max fee in the smallest units`() {
        val rawData = "0xebd4b81c000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd0000000000000000000000000000000000000000000000056bc75e2d63100000"

        val actual = EthereumYieldSupplyInitTokenCallData.decode(rawData)

        Truth.assertThat(actual!!.maxNetworkFee.value).isEqualTo(BigDecimal("100000000000000000000"))
        Truth.assertThat(actual.data).isEqualTo(signature + tokenAddressData + maxNetworkFeeData)
    }

    @Test
    fun `decode gives a zero max fee when the call data carries none`() {
        val rawData = "0xebd4b81c000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd"

        val actual = EthereumYieldSupplyInitTokenCallData.decode(rawData)

        Truth.assertThat(actual!!.tokenContractAddress).isEqualTo(tokenContractAddress)
        Truth.assertThat(actual.maxNetworkFee.value).isEqualTo(BigDecimal.ZERO)
    }

    @Test
    fun `decode reads the largest max fee the method takes and gives zero for a wider one`() {
        val largest = "0xebd4b81c000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd0000" + "f".repeat(n = 60)
        val tooWide = "0xebd4b81c000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd0001" + "0".repeat(n = 60)

        val actualLargest = EthereumYieldSupplyInitTokenCallData.decode(largest)
        val actualTooWide = EthereumYieldSupplyInitTokenCallData.decode(tooWide)

        Truth.assertThat(actualLargest!!.maxNetworkFee.value)
            .isEqualTo(BigInteger.TWO.pow(240).subtract(BigInteger.ONE).toBigDecimal())
        Truth.assertThat(actualTooWide!!.maxNetworkFee.value).isEqualTo(BigDecimal.ZERO)
    }
}