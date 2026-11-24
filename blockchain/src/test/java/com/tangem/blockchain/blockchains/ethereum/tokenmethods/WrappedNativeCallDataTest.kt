package com.tangem.blockchain.blockchains.ethereum.tokenmethods

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger

internal class WrappedNativeCallDataTest {

    @Test
    fun `GIVEN one ether WHEN withdraw call data built THEN selector and padded amount`() {
        // Arrange
        val amount = Amount(value = BigDecimal.ONE, blockchain = Blockchain.Ethereum)

        // Act
        val callData = WrappedNativeWithdrawCallData(amount)

        // Assert
        assertThat(callData.methodId).isEqualTo("0x2e1a7d4d")
        assertThat(callData.dataHex.lowercase()).isEqualTo("0x2e1a7d4d" + "0de0b6b3a7640000".padStart(64, '0'))
        assertThat(callData.validate(Blockchain.Ethereum)).isTrue()
    }

    @Test
    fun `GIVEN zero amount WHEN validate THEN false`() {
        // Arrange
        val callData = WrappedNativeWithdrawCallData(Amount(value = BigDecimal.ZERO, blockchain = Blockchain.Ethereum))

        // Act
        val actual = callData.validate(Blockchain.Ethereum)

        // Assert
        assertThat(actual).isFalse()
    }

    @Test
    fun `GIVEN amount finer than wei WHEN validate THEN false`() {
        // Arrange
        val amount = Amount(value = BigDecimal("1.0000000000000000009"), blockchain = Blockchain.Ethereum)

        // Act
        val actual = WrappedNativeWithdrawCallData(amount).validate(Blockchain.Ethereum)

        // Assert
        assertThat(actual).isFalse()
    }

    @Test
    fun `GIVEN amount wider than uint256 WHEN validate THEN false`() {
        // Arrange
        val wei = BigInteger.TWO.pow(256)
        val amount = Amount(value = BigDecimal(wei).movePointLeft(18), blockchain = Blockchain.Ethereum)

        // Act
        val actual = WrappedNativeWithdrawCallData(amount).validate(Blockchain.Ethereum)

        // Assert
        assertThat(actual).isFalse()
    }

    @Test
    fun `GIVEN deposit WHEN call data built THEN only selector`() {
        // Act
        val callData = WrappedNativeDepositCallData

        // Assert
        assertThat(callData.methodId).isEqualTo("0xd0e30db0")
        assertThat(callData.dataHex.lowercase()).isEqualTo("0xd0e30db0")
    }
}