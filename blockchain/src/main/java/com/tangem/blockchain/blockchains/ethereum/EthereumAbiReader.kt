package com.tangem.blockchain.blockchains.ethereum

import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.HEX_PREFIX
import com.tangem.blockchain.extensions.hexToBytesOrNull
import com.tangem.common.extensions.toHexString
import java.math.BigInteger

/**
 * Bounds-checked reads of ABI-encoded call data. Each one gives `null` instead of reading past the end or accepting
 * a malformed value, so call data cut short or pointing past its end never decodes to a wrong call.
 */
internal object EthereumAbiReader {

    private const val SELECTOR_LENGTH = 4
    private const val WORD_LENGTH = EthereumUtils.WORD_BYTES
    private const val ADDRESS_PADDING_LENGTH = WORD_LENGTH - EthereumUtils.ADDRESS_BYTES

    /** The arguments of a call to [methodId], or `null` when [this] is not hex or calls another method */
    fun String.abiArgumentsOrNull(methodId: String): ByteArray? {
        val bytes = removePrefix(HEX_PREFIX).hexToBytesOrNull() ?: return null
        if (bytes.size < SELECTOR_LENGTH) return null

        val selector = HEX_PREFIX + bytes.copyOfRange(0, SELECTOR_LENGTH).toLowerHex()
        if (!selector.equals(methodId, ignoreCase = true)) return null

        return bytes.copyOfRange(SELECTOR_LENGTH, bytes.size)
    }

    fun ByteArray.abiWord(at: Int): ByteArray? {
        if (at < 0 || at > size - WORD_LENGTH) return null
        return copyOfRange(at, at + WORD_LENGTH)
    }

    fun ByteArray.abiUint(at: Int): BigInteger? = abiWord(at)?.let { BigInteger(1, it) }

    /**
     * A `uint` read as an amount in the smallest units: the call data does not say whose decimals they are, so the
     * amount carries none and encodes back to the same word.
     */
    fun ByteArray.abiRawAmount(at: Int): Amount? {
        return abiUint(at)?.let { Amount(value = it.toBigDecimal(), blockchain = Blockchain.Unknown) }
    }

    /** A word read as an offset or a length, which can never exceed the call data it points into */
    fun ByteArray.abiOffset(at: Int): Int? {
        return abiUint(at)?.takeIf { it <= BigInteger.valueOf(size.toLong()) }?.toInt()
    }

    /** `0x`-prefixed lower-case address, or `null` when the word carries anything above its 20 bytes */
    fun ByteArray.abiAddress(at: Int): String? {
        val word = abiWord(at) ?: return null
        if (word.take(ADDRESS_PADDING_LENGTH).any { it != 0.toByte() }) return null
        return HEX_PREFIX + word.copyOfRange(ADDRESS_PADDING_LENGTH, WORD_LENGTH).toLowerHex()
    }

    /** A dynamic `bytes` value: the length word at [at] and that many bytes after it */
    fun ByteArray.abiBytes(at: Int): ByteArray? {
        val length = abiOffset(at = at) ?: return null
        val start = at + WORD_LENGTH
        if (start > size || length > size - start) return null
        return copyOfRange(start, start + length)
    }

    fun ByteArray.toLowerHex(): String = toHexString().lowercase()
}