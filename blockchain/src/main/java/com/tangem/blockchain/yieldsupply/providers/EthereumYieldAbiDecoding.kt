package com.tangem.blockchain.yieldsupply.providers

import com.tangem.blockchain.blockchains.ethereum.EthereumAddressService
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils.isNotZeroAddress
import com.tangem.blockchain.common.HEX_PREFIX
import com.tangem.blockchain.extensions.formatHex
import java.math.BigInteger

private const val HEX_RADIX = 16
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