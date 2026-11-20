package com.tangem.blockchain.blockchains.ethereum

import java.math.BigInteger

/**
 * @property rawTransaction `0x`-prefixed hex, ready for `eth_sendRawTransaction`
 * @property txHash `0x`-prefixed keccak-256 of [rawTransaction]
 */
data class EthereumSignedTransaction(
    val rawTransaction: String,
    val txHash: String,
    val nonce: BigInteger,
)