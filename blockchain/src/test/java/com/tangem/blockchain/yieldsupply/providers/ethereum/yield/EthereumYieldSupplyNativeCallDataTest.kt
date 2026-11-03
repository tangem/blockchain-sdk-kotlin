package com.tangem.blockchain.yieldsupply.providers.ethereum.yield

import com.google.common.truth.Truth
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.Token
import com.tangem.blockchain.yieldsupply.providers.ethereum.selector
import com.tangem.common.extensions.hexToBytes
import com.tangem.common.extensions.toHexString
import org.junit.Test
import java.math.BigDecimal

internal class EthereumYieldSupplyNativeCallDataTest {
    private val blockchain = Blockchain.Ethereum

    private val amount = Amount(value = BigDecimal("0.01"), blockchain = blockchain)

    // 0.01 ETH = 10^16 wei
    private val amountData = "000000000000000000000000000000000000000000000000002386f26fc10000".hexToBytes()

    @Test
    fun `method ids match the contract signatures`() {
        Truth.assertThat(EthereumYieldSupplyEnterWithNativeCallData.METHOD_ID)
            .isEqualTo(selector("enterProtocolByOwnerWithNative()"))
        Truth.assertThat(EthereumYieldSupplyWithdrawNativeCallData.METHOD_ID)
            .isEqualTo(selector("withdrawNative(uint256)"))
        Truth.assertThat(EthereumYieldSupplyExitNativeCallData.METHOD_ID)
            .isEqualTo(selector("withdrawAndDeactivateNative()"))
    }

    @Test
    fun `enter with native call data is the bare selector`() {
        Truth.assertThat(EthereumYieldSupplyEnterWithNativeCallData.data).isEqualTo("0x0921ecd4".hexToBytes())
        Truth.assertThat(EthereumYieldSupplyEnterWithNativeCallData.validate(blockchain)).isTrue()
    }

    @Test
    fun `exit native call data is the bare selector`() {
        Truth.assertThat(EthereumYieldSupplyExitNativeCallData.data).isEqualTo("0x4423380d".hexToBytes())
        Truth.assertThat(EthereumYieldSupplyExitNativeCallData.validate(blockchain)).isTrue()
    }

    @Test
    fun `withdraw native call data encodes the amount in wei`() {
        val callData = EthereumYieldSupplyWithdrawNativeCallData(amount = amount)

        Truth.assertThat(callData.data).isEqualTo("0x84276d81".hexToBytes() + amountData)
        Truth.assertThat(callData.validate(blockchain)).isTrue()
    }

    @Test
    fun `withdraw native call data is invalid for a zero amount`() {
        val callData = EthereumYieldSupplyWithdrawNativeCallData(
            amount = Amount(value = BigDecimal.ZERO, blockchain = blockchain),
        )

        Truth.assertThat(callData.validate(blockchain)).isFalse()
    }

    @Test
    fun `withdraw native call data is invalid for a token amount`() {
        val token = Token(
            name = "USD Coin",
            symbol = "USDC",
            contractAddress = "0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48",
            decimals = 6,
        )
        val callData = EthereumYieldSupplyWithdrawNativeCallData(
            amount = Amount(token = token, value = BigDecimal("0.01")),
        )

        Truth.assertThat(callData.validate(blockchain)).isFalse()
    }

    @Test
    fun `withdraw native call data is invalid for a coin amount of another blockchain`() {
        val callData = EthereumYieldSupplyWithdrawNativeCallData(
            amount = Amount(value = BigDecimal("0.01"), blockchain = Blockchain.BSC),
        )

        Truth.assertThat(callData.validate(blockchain)).isFalse()
    }

    @Test
    fun `decode recognizes enter with native`() {
        Truth.assertThat(EthereumYieldSupplyEnterWithNativeCallData.decode("0x0921ecd4"))
            .isSameInstanceAs(EthereumYieldSupplyEnterWithNativeCallData)
        Truth.assertThat(EthereumYieldSupplyEnterWithNativeCallData.decode("0x0921ECD4"))
            .isSameInstanceAs(EthereumYieldSupplyEnterWithNativeCallData)
        Truth.assertThat(EthereumYieldSupplyEnterWithNativeCallData.decode("0x4423380d")).isNull()
        Truth.assertThat(EthereumYieldSupplyEnterWithNativeCallData.decode("0x0921ecd400")).isNull()
    }

    @Test
    fun `decode recognizes exit native`() {
        Truth.assertThat(EthereumYieldSupplyExitNativeCallData.decode("0x4423380d"))
            .isSameInstanceAs(EthereumYieldSupplyExitNativeCallData)
        Truth.assertThat(EthereumYieldSupplyExitNativeCallData.decode("0x0921ecd4")).isNull()
    }

    @Test
    fun `decode recognizes withdraw native and restores the amount`() {
        val rawData = "0x84276d81" + amountData.toHexString().lowercase()

        val actual = EthereumYieldSupplyWithdrawNativeCallData.decode(rawData, blockchain)

        Truth.assertThat(actual).isNotNull()
        Truth.assertThat(actual!!.amount.value).isEquivalentAccordingToCompareTo(BigDecimal("0.01"))
        Truth.assertThat(actual.amount.currencySymbol).isEqualTo(blockchain.currency)
        Truth.assertThat(actual.data).isEqualTo(EthereumYieldSupplyWithdrawNativeCallData(amount).data)
    }

    @Test
    fun `decode returns null for a malformed withdraw native`() {
        Truth.assertThat(EthereumYieldSupplyWithdrawNativeCallData.decode("0x84276d81", blockchain)).isNull()
        Truth.assertThat(EthereumYieldSupplyWithdrawNativeCallData.decode("0x84276d81zz", blockchain)).isNull()
        Truth.assertThat(
            EthereumYieldSupplyWithdrawNativeCallData.decode(
                rawData = "0xf3fef3a3" + amountData.toHexString().lowercase(),
                blockchain = blockchain,
            ),
        ).isNull()
    }
}