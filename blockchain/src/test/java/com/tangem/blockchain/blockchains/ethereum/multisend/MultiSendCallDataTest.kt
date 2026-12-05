package com.tangem.blockchain.blockchains.ethereum.multisend

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.yieldsupply.providers.ethereum.selector
import com.tangem.common.extensions.toHexString
import org.junit.Test
import java.math.BigInteger

internal class MultiSendCallDataTest {

    private val approve = MultiSendCallData.Call(
        to = TOKEN,
        value = BigInteger.ZERO,
        data = "0x095ea7b3" + MODULE_WORD + "f".repeat(n = 64),
    )
    private val withdrawAndDeactivate = MultiSendCallData.Call(
        to = MODULE,
        value = BigInteger.ONE,
        data = "0xc65e6dcf" + TOKEN_WORD,
    )

    // operation | to | value | data length | data, one call after another
    private val packedApprove = "00" + TOKEN.drop(n = 2) + word(value = 0) + word(value = 68) +
        approve.data.drop(n = 2)
    private val packedExit = "00" + MODULE.drop(n = 2) + word(value = 1) + word(value = 36) +
        withdrawAndDeactivate.data.drop(n = 2)

    // 153 + 121 = 274 bytes of transactions, padded to 288
    private val batch = "0x8d80ff0a" + word(value = 32) + word(value = 274) + packedApprove + packedExit +
        "00".repeat(n = 14)

    @Test
    fun `method id is the selector of multiSend`() {
        assertThat(MultiSendCallData.METHOD_ID).isEqualTo(selector("multiSend(bytes)"))
    }

    @Test
    fun `calls are packed one after another and padded to a word`() {
        val callData = MultiSendCallData(calls = listOf(approve, withdrawAndDeactivate))

        assertThat("0x" + callData.data.toHexString().lowercase()).isEqualTo(batch)
    }

    @Test
    fun `decode gives the calls back in order`() {
        val actual = MultiSendCallData.decode(batch)

        assertThat(actual).isEqualTo(MultiSendCallData(calls = listOf(approve, withdrawAndDeactivate)))
    }

    @Test
    fun `a call without data is packed and decoded`() {
        val transfer = MultiSendCallData.Call(to = MODULE, value = BigInteger.TEN, data = "0x")
        val callData = MultiSendCallData(calls = listOf(transfer))

        val actual = MultiSendCallData.decode("0x" + callData.data.toHexString())

        assertThat(actual).isEqualTo(callData)
    }

    @Test
    fun `decode refuses a delegate call inside the batch`() {
        val delegateCall = batch.replaceFirst(oldValue = packedApprove, newValue = "01" + packedApprove.drop(n = 2))

        assertThat(MultiSendCallData.decode(delegateCall)).isNull()
    }

    @Test
    fun `decode refuses anything but exactly one batch`() {
        val anotherMethod = batch.replaceFirst(oldValue = "0x8d80ff0a", newValue = "0x8d80ff0b")
        val bytesAfterBatch = batch + "00".repeat(n = 32)
        val cutShort = batch.dropLast(n = 64)
        val dirtyPadding = batch.dropLast(n = 2) + "01"
        val wrongOffset = batch.replaceFirst(oldValue = word(value = 32), newValue = word(value = 64))
        val longerThanCallData = batch.replaceFirst(oldValue = word(value = 274), newValue = word(value = 275))
        val emptyBatch = "0x8d80ff0a" + word(value = 32) + word(value = 0)
        val callDataLongerThanBatch = "0x8d80ff0a" + word(value = 32) + word(value = 85) +
            "00" + MODULE.drop(n = 2) + word(value = 0) + word(value = 4) + "00".repeat(n = 11)

        val malformed = listOf(
            anotherMethod,
            bytesAfterBatch,
            cutShort,
            dirtyPadding,
            wrongOffset,
            longerThanCallData,
            emptyBatch,
            callDataLongerThanBatch,
            "0x8d80ff0azz",
        )

        malformed.forEach { rawData -> assertThat(MultiSendCallData.decode(rawData)).isNull() }
    }

    @Test
    fun `validate accepts only a non-empty batch of well-formed calls`() {
        val blockchain = Blockchain.Ethereum

        assertThat(MultiSendCallData(calls = listOf(approve, withdrawAndDeactivate)).validate(blockchain)).isTrue()
        assertThat(MultiSendCallData(calls = emptyList()).validate(blockchain)).isFalse()
        assertThat(
            MultiSendCallData(calls = listOf(approve.copy(to = EthereumUtils.ZERO_ADDRESS))).validate(blockchain),
        ).isFalse()
        assertThat(MultiSendCallData(calls = listOf(approve.copy(to = "0x1234"))).validate(blockchain)).isFalse()
        assertThat(
            MultiSendCallData(calls = listOf(approve.copy(value = BigInteger.ONE.negate()))).validate(blockchain),
        ).isFalse()
        assertThat(MultiSendCallData(calls = listOf(approve.copy(data = "0xzz"))).validate(blockchain)).isFalse()
    }

    private fun word(value: Int): String = value.toString(radix = 16).padStart(length = 64, padChar = '0')

    private companion object {
        const val TOKEN = "0x1234567890abcdef1234567890abcdef12345678"
        const val MODULE = "0xabcdefabcdefabcdefabcdefabcdefabcdefabcd"
        const val TOKEN_WORD = "0000000000000000000000001234567890abcdef1234567890abcdef12345678"
        const val MODULE_WORD = "000000000000000000000000abcdefabcdefabcdefabcdefabcdefabcdefabcd"
    }
}