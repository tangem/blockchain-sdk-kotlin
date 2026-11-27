package com.tangem.blockchain.blockchains.ethereum.gasless

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.ethereum.gasless.GaslessExecuteCallFixture.FEE_RECEIVER
import com.tangem.blockchain.blockchains.ethereum.gasless.GaslessExecuteCallFixture.FEE_TOKEN
import com.tangem.blockchain.blockchains.ethereum.gasless.GaslessExecuteCallFixture.FEE_TOKEN_WITHDRAWAL_CALL
import com.tangem.blockchain.blockchains.ethereum.gasless.GaslessExecuteCallFixture.MODULE
import com.tangem.blockchain.blockchains.ethereum.gasless.GaslessExecuteCallFixture.WALLET
import com.tangem.blockchain.blockchains.ethereum.gasless.GaslessExecuteCallFixture.WITHDRAWAL_CALL
import com.tangem.blockchain.blockchains.ethereum.gasless.GaslessExecuteCallFixture.WORDS_BEFORE_SIGNATURE
import com.tangem.blockchain.yieldsupply.providers.ethereum.yield.EthereumYieldSupplyExitNativeCallData
import org.junit.Test

class GaslessExecuteCallTest {

    @Test
    fun `relayed call gives who signed it, the call they made and the fee they agreed to`() {
        val actual = GaslessExecuteCall.decode(GaslessExecuteCallFixture.callData)

        assertThat(actual).isEqualTo(
            GaslessExecuteCall(
                executor = WALLET,
                calls = listOf(GaslessExecuteCall.Call(target = MODULE, data = WITHDRAWAL_CALL)),
                feeToken = FEE_TOKEN,
                feeReceiver = FEE_RECEIVER,
            ),
        )
    }

    @Test
    fun `mainnet Lending exit gives the wallet's exit call to its module and the USDC fee`() {
        val exit = GaslessExecuteCallFixture.MainnetExit

        val actual = GaslessExecuteCall.decode(exit.CALL_DATA)

        assertThat(actual).isEqualTo(
            GaslessExecuteCall(
                executor = exit.WALLET,
                calls = listOf(
                    GaslessExecuteCall.Call(
                        target = exit.MODULE,
                        data = EthereumYieldSupplyExitNativeCallData.METHOD_ID,
                    ),
                ),
                feeToken = exit.FEE_TOKEN,
                feeReceiver = exit.FEE_RECEIVER,
            ),
        )
    }

    @Test
    fun `batch call gives every call in its order`() {
        val calls = listOf(WITHDRAWAL_CALL, FEE_TOKEN_WITHDRAWAL_CALL)

        val actual = GaslessExecuteCall.decode(GaslessExecuteCallFixture.batchCallData(calls))

        assertThat(actual).isEqualTo(
            GaslessExecuteCall(
                executor = WALLET,
                calls = calls.map { GaslessExecuteCall.Call(target = MODULE, data = it) },
                feeToken = FEE_TOKEN,
                feeReceiver = FEE_RECEIVER,
            ),
        )
    }

    @Test
    fun `batch claiming more calls than its data holds is not decoded`() {
        val callData = GaslessExecuteCallFixture.batchCallData(calls = listOf(WITHDRAWAL_CALL), count = 1_000)

        assertThat(GaslessExecuteCall.decode(callData)).isNull()
    }

    @Test
    fun `call cut off before the end of the wrapped call is not decoded`() {
        val decoded = (0 until WORDS_BEFORE_SIGNATURE).associateWith { wordCount ->
            GaslessExecuteCall.decode(GaslessExecuteCallFixture.callData(wordCount))
        }

        assertThat(decoded.filterValues { it != null }).isEmpty()
    }

    @Test
    fun `offset pointing past the call is not followed`() {
        val decoded = listOf(0, 4, 15, 16).associateWith { word ->
            GaslessExecuteCall.decode(GaslessExecuteCallFixture.callData(replacingWord = word, with = "f".repeat(64)))
        }

        assertThat(decoded.filterValues { it != null }).isEmpty()
    }

    @Test
    fun `another method is not a relayed call`() {
        assertThat(GaslessExecuteCall.decode("0xa9059cbb")).isNull()
    }
}