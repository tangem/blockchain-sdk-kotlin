package com.tangem.blockchain.blockchains.solana.gasless

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.solana.SolanaTransactionHelper
import com.tangem.blockchain.blockchains.solana.solanaj.model.SolanaBlockhashInfo
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.common.TransactionSigner
import com.tangem.blockchain.common.Wallet
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.extensions.encodeBase58
import com.tangem.common.CompletionResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.bitcoinj.core.Base58
import org.junit.Test

internal class SolanaGaslessSigningTest {

    private val user = ByteArray(32) { 0x11 }
    private val program = ByteArray(32) { 0x22 }
    private val feePayer = ByteArray(32) { 0xAA.toByte() }
    private val newBlockhash = ByteArray(32) { 0x44 }
    private val signature = ByteArray(64) { 0x77 }
    private val walletPublicKey = Wallet.PublicKey(seedKey = user, derivationType = null)
    private val signer: TransactionSigner = mockk()

    private val providerTx = byteArrayOf(1) + ByteArray(64) +
        byteArrayOf(1, 0, 1) + byteArrayOf(2) + user + program + ByteArray(32) { 0x33 } +
        byteArrayOf(1, 1, 1, 0, 1, 0x0A)

    private val mint = ByteArray(32) { 0x14 }
    private val systemProgramForAta = ByteArray(32)
    private val tokenProgramForAta = Base58.decode("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA")
    private val ataProgram = Base58.decode("ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL")
    private val ataAccount = ByteArray(32) { 0x17 }

    /**
     * A single Associated Token `Create` instruction where [user] is both payer and owner, so
     * [SolanaGaslessSigning.sign] with the ATA rules hands its rent to the fee payer (static key order:
     * user, mint, system program, token program, ATA program, ATA account).
     */
    private val providerTxWithAtaCreate = byteArrayOf(1) + ByteArray(64) +
        byteArrayOf(1, 0, 4) + byteArrayOf(6) + user + mint + systemProgramForAta + tokenProgramForAta +
        ataProgram + ataAccount + ByteArray(32) { 0x33 } +
        byteArrayOf(1, ATA_PROGRAM_INDEX, 6) +
        byteArrayOf(USER_INDEX, ATA_INDEX, USER_INDEX, MINT_INDEX, SYSTEM_PROGRAM_INDEX, TOKEN_PROGRAM_INDEX) +
        byteArrayOf(1, 0)

    /** Offset, from the message's end, of the ATA `Create` payer account index — stable across the fee-payer prepend. */
    private fun ByteArray.ataPayerIndex(): Int = this[size - ATA_PAYER_OFFSET_FROM_END].toInt()

    @Test
    fun `GIVEN provider tx WHEN sign THEN user slot signed, fee payer slot empty, height passed through`() = runTest {
        val rewritten = SolanaTransactionHelper.prependFeePayer(providerTx, feePayer, newBlockhash)
            .let { (it as Result.Success).data }
        val message = SolanaTransactionHelper.extractMessage(rewritten)
        coEvery { signer.sign(message, walletPublicKey) } returns CompletionResult.Success(signature)
        val signing = SolanaGaslessSigning(walletPublicKey)

        val result = signing.sign(
            transaction = providerTx,
            feePayer = feePayer.encodeBase58(),
            blockhashInfo = SolanaBlockhashInfo(newBlockhash.encodeBase58(), slot = 1, lastValidBlockHeight = 500),
            signer = signer,
            instructionRules = emptyList(),
        )

        val signed = (result as Result.Success).data
        assertThat(signed.lastValidBlockHeight).isEqualTo(500)
        assertThat(signed.transaction).isEqualTo(byteArrayOf(2) + ByteArray(64) + signature + message)
    }

    @Test
    fun `GIVEN invalid fee payer base58 WHEN sign THEN failure without signing`() = runTest {
        val signing = SolanaGaslessSigning(walletPublicKey)

        val result = signing.sign(
            transaction = providerTx,
            feePayer = "0OIl",
            blockhashInfo = SolanaBlockhashInfo(newBlockhash.encodeBase58(), slot = 1, lastValidBlockHeight = 500),
            signer = signer,
            instructionRules = emptyList(),
        )

        assertThat(result).isInstanceOf(Result.Failure::class.java)
    }

    @Test
    fun `GIVEN wallet is not a required signer WHEN sign THEN SignerPublicKeyNotFound without signing`() = runTest {
        val strangerKey = Wallet.PublicKey(seedKey = ByteArray(32) { 0x55 }, derivationType = null)
        val signing = SolanaGaslessSigning(strangerKey)

        val result = signing.sign(
            transaction = providerTx,
            feePayer = feePayer.encodeBase58(),
            blockhashInfo = SolanaBlockhashInfo(newBlockhash.encodeBase58(), slot = 1, lastValidBlockHeight = 500),
            signer = signer,
            instructionRules = emptyList(),
        )

        assertThat((result as Result.Failure).error).isEqualTo(BlockchainSdkError.Solana.SignerPublicKeyNotFound)
        coVerify(exactly = 0) { signer.sign(any<ByteArray>(), any()) }
    }

    @Test
    fun `GIVEN provider tx needs another signer WHEN sign THEN GaslessUnexpectedSigners without signing`() = runTest {
        val ephemeral = ByteArray(32) { 0x66 }
        val twoSignerTx = byteArrayOf(2) + ByteArray(128) +
            byteArrayOf(2, 0, 1) + byteArrayOf(3) + user + ephemeral + program + ByteArray(32) { 0x33 } +
            byteArrayOf(1, 2, 2, 0, 1, 1, 0x0A)
        val signing = SolanaGaslessSigning(walletPublicKey)

        val result = signing.sign(
            transaction = twoSignerTx,
            feePayer = feePayer.encodeBase58(),
            blockhashInfo = SolanaBlockhashInfo(newBlockhash.encodeBase58(), slot = 1, lastValidBlockHeight = 500),
            signer = signer,
            instructionRules = emptyList(),
        )

        assertThat((result as Result.Failure).error).isEqualTo(BlockchainSdkError.Solana.GaslessUnexpectedSigners)
        coVerify(exactly = 0) { signer.sign(any<ByteArray>(), any()) }
    }

    @Test
    fun `GIVEN wallet-paid ATA create WHEN sign with ATA rules THEN ATA payer becomes fee payer`() = runTest {
        val rewritten = SolanaTransactionHelper.prependFeePayer(providerTxWithAtaCreate, feePayer, newBlockhash)
            .let { (it as Result.Success).data }
        val patched = SolanaTransactionHelper.applyGaslessInstructionRules(
            transaction = rewritten,
            walletPublicKey = user,
            rules = SolanaGaslessInstructionRule.ASSOCIATED_TOKEN_ACCOUNT,
        )
            .let { (it as Result.Success).data }
        val message = SolanaTransactionHelper.extractMessage(patched)
        assertThat(message.ataPayerIndex()).isEqualTo(FEE_PAYER_ACCOUNT_INDEX)
        coEvery { signer.sign(message, walletPublicKey) } returns CompletionResult.Success(signature)
        val signing = SolanaGaslessSigning(walletPublicKey)

        val result = signing.sign(
            transaction = providerTxWithAtaCreate,
            feePayer = feePayer.encodeBase58(),
            blockhashInfo = SolanaBlockhashInfo(newBlockhash.encodeBase58(), slot = 1, lastValidBlockHeight = 500),
            signer = signer,
            instructionRules = SolanaGaslessInstructionRule.ASSOCIATED_TOKEN_ACCOUNT,
        )

        val signed = (result as Result.Success).data
        assertThat(signed.transaction).isEqualTo(byteArrayOf(2) + ByteArray(64) + signature + message)
    }

    @Test
    fun `GIVEN wallet-paid ATA create WHEN sign without rules THEN ATA payer stays the wallet's`() = runTest {
        val rewritten = SolanaTransactionHelper.prependFeePayer(providerTxWithAtaCreate, feePayer, newBlockhash)
            .let { (it as Result.Success).data }
        val message = SolanaTransactionHelper.extractMessage(rewritten)
        assertThat(message.ataPayerIndex()).isEqualTo(WALLET_ACCOUNT_INDEX_AFTER_PREPEND)
        coEvery { signer.sign(message, walletPublicKey) } returns CompletionResult.Success(signature)
        val signing = SolanaGaslessSigning(walletPublicKey)

        val result = signing.sign(
            transaction = providerTxWithAtaCreate,
            feePayer = feePayer.encodeBase58(),
            blockhashInfo = SolanaBlockhashInfo(newBlockhash.encodeBase58(), slot = 1, lastValidBlockHeight = 500),
            signer = signer,
            instructionRules = emptyList(),
        )

        val signed = (result as Result.Success).data
        assertThat(signed.transaction).isEqualTo(byteArrayOf(2) + ByteArray(64) + signature + message)
    }

    private companion object {
        const val USER_INDEX: Byte = 0
        const val MINT_INDEX: Byte = 1
        const val SYSTEM_PROGRAM_INDEX: Byte = 2
        const val TOKEN_PROGRAM_INDEX: Byte = 3
        const val ATA_PROGRAM_INDEX: Byte = 4
        const val ATA_INDEX: Byte = 5

        /** instruction data (2 bytes: length + byte) + 6 account-index bytes, counted back from the message end. */
        const val ATA_PAYER_OFFSET_FROM_END = 8
        const val FEE_PAYER_ACCOUNT_INDEX = 0
        const val WALLET_ACCOUNT_INDEX_AFTER_PREPEND = 1
    }
}