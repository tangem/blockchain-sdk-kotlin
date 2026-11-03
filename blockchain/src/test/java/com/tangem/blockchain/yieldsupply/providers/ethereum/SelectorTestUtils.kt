package com.tangem.blockchain.yieldsupply.providers.ethereum

import com.tangem.blockchain.blockchains.ethereum.EthereumUtils.toKeccak
import com.tangem.common.extensions.toHexString

internal fun selector(signature: String): String {
    val hash = signature.toByteArray().toKeccak()
    return "0x" + hash.copyOfRange(0, 4).toHexString().lowercase()
}