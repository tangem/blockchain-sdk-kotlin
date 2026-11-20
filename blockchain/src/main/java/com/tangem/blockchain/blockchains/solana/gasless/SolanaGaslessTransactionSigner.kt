package com.tangem.blockchain.blockchains.solana.gasless

import com.tangem.blockchain.common.TransactionData
import com.tangem.blockchain.common.TransactionSigner
import com.tangem.blockchain.extensions.Result

/**
 * Signs a Solana transaction for a backend fee payer — a provider-built [TransactionData.Compiled] or an SPL transfer
 * as [TransactionData.Uncompiled], which the wallet builds itself: the [feePayer] goes to account index 0 with
 * an empty signature slot that the backend fills, the wallet signs its own slot, nothing is broadcast.
 * Implemented by [com.tangem.blockchain.blockchains.solana.SolanaWalletManager]; the app reaches it by casting.
 */
interface SolanaGaslessTransactionSigner {
    /**
     * [instructionRules] — which rents the fee payer pays and which instructions refuse gasless (see
     * [SolanaGaslessInstructionRule]); the backend must accept every sponsored rent.
     */
    suspend fun signGaslessTransaction(
        transactionData: TransactionData,
        feePayer: String,
        signer: TransactionSigner,
        instructionRules: List<SolanaGaslessInstructionRule>,
    ): Result<SolanaGaslessSignedTransaction>

    /**
     * Dry-runs the transaction [signGaslessTransaction] would sign, before any signature: the backend simulates
     * the same bytes and refuses what fails, e.g. an account the wallet must fund the rent of but cannot.
     * A [Result.Failure] means the simulation itself could not run, not that the transaction fails.
     *
     * [instructionRules] — the same rules [signGaslessTransaction] gets, so the same bytes are simulated.
     */
    suspend fun simulateGaslessTransaction(
        transactionData: TransactionData,
        feePayer: String,
        instructionRules: List<SolanaGaslessInstructionRule>,
    ): Result<SolanaGaslessSimulation>
}

/** [lastValidBlockHeight] belongs to the blockhash inside [transaction]; the backend refuses a tx about to expire. */
class SolanaGaslessSignedTransaction(val transaction: ByteArray, val lastValidBlockHeight: Long)

sealed interface SolanaGaslessSimulation {
    data object Succeeded : SolanaGaslessSimulation

    data class Failed(val error: String, val logs: List<String>) : SolanaGaslessSimulation
}