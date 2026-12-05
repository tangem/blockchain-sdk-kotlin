package com.tangem.blockchain.yieldsupply.providers

import com.tangem.blockchain.blockchains.ethereum.EthereumAddressService
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils.isNotZeroAddress
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.HEX_PREFIX
import com.tangem.blockchain.extensions.formatHex
import java.math.BigInteger

private const val HEX_RADIX = 16

/** `maxFee` of the Yield Module methods is a `uint240` */
internal const val YIELD_MAX_FEE_BITS = 240
private val addressService = EthereumAddressService()

private val abiWordRegex = Regex("[0-9a-fA-F]{${EthereumUtils.WORD_HEX_LENGTH}}")

/**
 * Reads a single ABI word, so a short, overlong or non-hex (e.g. signed) response is rejected instead of misread.
 */
internal fun String.decodeAbiWord(): BigInteger {
    val word = removePrefix(HEX_PREFIX)
    check(word.length == EthereumUtils.WORD_HEX_LENGTH) { "Unexpected response length: ${word.length}" }
    check(abiWordRegex.matches(word)) { "Malformed response" }
    return BigInteger(word, HEX_RADIX)
}

internal fun String.decodeAbiBool(): Boolean = when (decodeAbiWord()) {
    BigInteger.ZERO -> false
    BigInteger.ONE -> true
    else -> error("Response is not a bool")
}

internal fun String.decodeAbiAddress(): String {
    val wordValue = decodeAbiWord()
    check(wordValue.bitLength() <= EthereumUtils.ADDRESS_BYTES * Byte.SIZE_BITS) { "Response is not an address" }
    val address = takeLast(EthereumUtils.ADDRESS_HEX_LENGTH).formatHex()
    check(addressService.validate(address) && address.isNotZeroAddress()) { "Invalid address: $address" }
    return address
}

/**
 * The max fee of `initYieldToken` / `reactivateToken` arguments, the word after the token address, in the smallest
 * units. Zero when the word is absent, malformed or wider than the method takes: the history reads these calls for
 * the token alone.
 */
internal fun String.decodeMaxNetworkFee(): Amount {
    val value = drop(EthereumUtils.WORD_HEX_LENGTH)
        .take(EthereumUtils.WORD_HEX_LENGTH)
        .takeIf { it.length == EthereumUtils.WORD_HEX_LENGTH && abiWordRegex.matches(it) }
        ?.let { BigInteger(it, HEX_RADIX) }
        ?.takeIf { it.bitLength() <= YIELD_MAX_FEE_BITS }
        ?: BigInteger.ZERO

    return Amount(value = value.toBigDecimal(), blockchain = Blockchain.Unknown)
}