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
        )

        assertThat((result as Result.Failure).error).isEqualTo(BlockchainSdkError.Solana.GaslessUnexpectedSigners)
        coVerify(exactly = 0) { signer.sign(any<ByteArray>(), any()) }
    }
}