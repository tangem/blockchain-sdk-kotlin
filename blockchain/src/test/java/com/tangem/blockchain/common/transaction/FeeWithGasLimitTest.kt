package com.tangem.blockchain.common.transaction

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger

class FeeWithGasLimitTest {

    private val gwei = BigInteger.TEN.pow(9)
    private val gasLimit = BigInteger.valueOf(180_000)

    @Test
    fun `legacy fee gets new gas limit and amount`() {
        val fee = Fee.Ethereum.Legacy(
            amount = Amount(BigDecimal("0.001"), Blockchain.Ethereum),
            gasLimit = BigInteger.valueOf(21_000),
            gasPrice = gwei * BigInteger.valueOf(30),
        )

        val actual = fee.withGasLimit(gasLimit)

        val expected = fee.copy(
            gasLimit = gasLimit,
            amount = Amount(
                BigDecimal(gwei * BigInteger.valueOf(30) * gasLimit).movePointLeft(18),
                Blockchain.Ethereum,
            ),
        )
        assertThat(actual).isEqualTo(expected)
        assertThat(actual?.amount?.value?.compareTo(BigDecimal("0.0054"))).isEqualTo(0)
    }

    @Test
    fun `eip1559 fee gets new gas limit and amount and keeps priority fee`() {
        val fee = Fee.Ethereum.EIP1559(
            amount = Amount(BigDecimal("0.001"), Blockchain.Ethereum),
            gasLimit = BigInteger.valueOf(21_000),
            maxFeePerGas = gwei * BigInteger.valueOf(20),
            priorityFee = gwei,
        )

        val actual = fee.withGasLimit(gasLimit)

        val expected = fee.copy(
            gasLimit = gasLimit,
            amount = Amount(
                BigDecimal(gwei * BigInteger.valueOf(20) * gasLimit).movePointLeft(18),
                Blockchain.Ethereum,
            ),
        )
        assertThat(actual).isEqualTo(expected)
        assertThat(actual?.amount?.value?.compareTo(BigDecimal("0.0036"))).isEqualTo(0)
    }

    @Test
    fun `legacy fee with zero gas price is repriced at the rate derived from its amount`() {
        val fee = Fee.Ethereum.Legacy(
            amount = Amount(BigDecimal("0.00063"), Blockchain.Ethereum),
            gasLimit = BigInteger.valueOf(21_000),
            gasPrice = BigInteger.ZERO,
        )

        val actual = fee.withGasLimit(gasLimit)

        assertThat(actual?.gasLimit).isEqualTo(gasLimit)
        assertThat(actual?.amount?.value?.compareTo(BigDecimal("0.0054"))).isEqualTo(0)
    }

    @Test
    fun `token currency fee returns null`() {
        val fee = Fee.Ethereum.TokenCurrency(
            amount = Amount(BigDecimal("1"), Blockchain.Ethereum),
            gasLimit = BigInteger.valueOf(21_000),
            coinPriceInToken = BigInteger.ONE,
            feeTransferGasLimit = BigInteger.ONE,
            baseGas = BigInteger.ONE,
        )

        assertThat(fee.withGasLimit(gasLimit)).isNull()
    }
}