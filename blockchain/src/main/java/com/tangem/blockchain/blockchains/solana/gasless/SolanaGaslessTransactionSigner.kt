package com.tangem.blockchain.blockchains.solana.gasless

import com.tangem.blockchain.common.TransactionData
import com.tangem.blockchain.common.TransactionSigner
import com.tangem.blockchain.extensions.Result

/**
 * Signs a provider-built Solana transaction for a backend fee payer: the [feePayer] goes to account index 0 with
 * an empty signature slot that the backend fills, the wallet signs its own slot, nothing is broadcast.
 * Implemented by [com.tangem.blockchain.blockchains.solana.SolanaWalletManager]; the app reaches it by casting.
 */
interface SolanaGaslessTransactionSigner {
    suspend fun signGaslessTransaction(
        transactionData: TransactionData,
        feePayer: String,
        signer: TransactionSigner,
    ): Result<SolanaGaslessSignedTransaction>

    /**
     * Dry-runs the transaction [signGaslessTransaction] would sign, before any signature: the backend simulates
     * the same bytes and refuses what fails, e.g. an account the wallet must fund the rent of but cannot.
     * A [Result.Failure] means the simulation itself could not run, not that the transaction fails.
     */
    suspend fun simulateGaslessTransaction(
        transactionData: TransactionData,
        feePayer: String,
    ): Result<SolanaGaslessSimulation>
}

/** [lastValidBlockHeight] belongs to the blockhash inside [transaction]; the backend refuses a tx about to expire. */
class SolanaGaslessSignedTransaction(val transaction: ByteArray, val lastValidBlockHeight: Long)

sealed interface SolanaGaslessSimulation {
    data object Succeeded : SolanaGaslessSimulation

    data class Failed(val error: String, val logs: List<String>) : SolanaGaslessSimulation
}