package com.tangem.blockchain.blockchains.solana.solanaj.model

data class SolanaBlockhashInfo(
    val blockhash: String,
    val slot: Long,
    val lastValidBlockHeight: Long,
)