package com.tangem.blockchain.yieldsupply.providers.ethereum.yield

import com.google.common.truth.Truth
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.common.extensions.hexToBytes
import org.junit.Test
import java.math.BigDecimal

/**
 * Test for [EthereumYieldSupplySendCallData]
 */
internal class EthereumYieldSupplySendCallDataTest {
    private val blockchain = Blockchain.Ethereum

    private val signature = "0x0779afe6".hexToBytes()
    private val tokenContractAddress = "0x1234567890abcdef1234567890abcdef12345678"
    private val destinationAddress = "0xabcdefabcdefabcdefabcdefabcdefabcdefabcd"
    private val amount = Amount(Blockchain.Ethereum).copy(
        value = "100".toBigDecimal(),
    )

    private val tokenAddressData = "0000000000000000000000001234567890abcdef1234567890abcdef12345678".hexToBytes()
    private val destinationAddressData = "000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd".hexToBytes()
    private val amountData = "0000000000000000000000000000000000000000000000056bc75e2d63100000".hexToBytes()

    @Test
    fun `Is call data is correct`() {
        val callData = EthereumYieldSupplySendCallData(
            tokenContractAddress = tokenContractAddress,
            destinationAddress = destinationAddress,
            amount = amount,
        )
        val expected = signature + tokenAddressData + destinationAddressData + amountData
        Truth.assertThat(callData.data).isEqualTo(expected)
    }

    @Test
    fun `Validate call data`() {
        val validCallData = EthereumYieldSupplySendCallData(
            tokenContractAddress = tokenContractAddress,
            destinationAddress = destinationAddress,
            amount = amount,
        )
        Truth.assertThat(validCallData.validate(blockchain)).isTrue()

        val invalidCallData = EthereumYieldSupplySendCallData(
            tokenContractAddress = "",
            destinationAddress = destinationAddress,
            amount = amount,
        )
        Truth.assertThat(invalidCallData.validate(blockchain)).isFalse()

        val invalidCallData1 = EthereumYieldSupplySendCallData(
            tokenContractAddress = tokenContractAddress,
            destinationAddress = "",
            amount = amount,
        )
        Truth.assertThat(invalidCallData1.validate(blockchain)).isFalse()

        val invalidCallData3 = EthereumYieldSupplySendCallData(
            tokenContractAddress = EthereumUtils.ZERO_ADDRESS,
            destinationAddress = destinationAddress,
            amount = amount,
        )
        Truth.assertThat(invalidCallData3.validate(blockchain)).isFalse()

        val invalidCallData4 = EthereumYieldSupplySendCallData(
            tokenContractAddress = "0xG234567890123456789012345678901234567890",
            destinationAddress = destinationAddress,
            amount = amount,
        )
        Truth.assertThat(invalidCallData4.validate(blockchain)).isFalse()

        val invalidCallData5 = EthereumYieldSupplySendCallData(
            tokenContractAddress = tokenContractAddress,
            destinationAddress = EthereumUtils.ZERO_ADDRESS,
            amount = amount,
        )
        Truth.assertThat(invalidCallData5.validate(blockchain)).isFalse()

        val invalidCallData6 = EthereumYieldSupplySendCallData(
            tokenContractAddress = tokenContractAddress,
            destinationAddress = "0xG234567890123456789012345678901234567890",
            amount = amount,
        )
        Truth.assertThat(invalidCallData6.validate(blockchain)).isFalse()
    }

    @Test
    fun `decode gives the token, the destination and the amount in the smallest units`() {
        val rawData = "0x0779afe60000000000000000000000001234567890abcdef1234567890abcdef12345678000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd0000000000000000000000000000000000000000000000056bc75e2d63100000"

        val actual = EthereumYieldSupplySendCallData.decode(rawData)

        Truth.assertThat(actual).isNotNull()
        Truth.assertThat(actual!!.tokenContractAddress).isEqualTo(tokenContractAddress)
        Truth.assertThat(actual.destinationAddress).isEqualTo(destinationAddress)
        Truth.assertThat(actual.amount.value).isEqualTo(BigDecimal("100000000000000000000"))
        Truth.assertThat(actual.data).isEqualTo(signature + tokenAddressData + destinationAddressData + amountData)
    }

    @Test
    fun `decode refuses anything but a flat send call`() {
        val anotherMethod = "0xa9059cbb0000000000000000000000001234567890abcdef1234567890abcdef12345678000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd0000000000000000000000000000000000000000000000056bc75e2d63100000"
        val extraBytes = "0x0779afe60000000000000000000000001234567890abcdef1234567890abcdef12345678000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd0000000000000000000000000000000000000000000000056bc75e2d6310000000"
        val cutShort = "0x0779afe60000000000000000000000001234567890abcdef1234567890abcdef12345678000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd"
        val dirtyDestination = "0x0779afe60000000000000000000000001234567890abcdef1234567890abcdef12345678100000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd0000000000000000000000000000000000000000000000056bc75e2d63100000"
        val zeroDestination = "0x0779afe60000000000000000000000001234567890abcdef1234567890abcdef1234567800000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000056bc75e2d63100000"

        listOf(anotherMethod, extraBytes, cutShort, dirtyDestination, zeroDestination).forEach { rawData ->
            Truth.assertThat(EthereumYieldSupplySendCallData.decode(rawData)).isNull()
        }
    }
}