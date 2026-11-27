package com.tangem.blockchain.blockchains.solana

import com.tangem.blockchain.common.TransactionExtras

@Deprecated(
    message = "Ignored: the recent blockhash of every compiled Solana transaction the wallet signs alone is now " +
        "refreshed before signing.",
)
data class SolanaTransactionExtras(
    val shouldRefreshRecentBlockhash: Boolean,
) : TransactionExtras