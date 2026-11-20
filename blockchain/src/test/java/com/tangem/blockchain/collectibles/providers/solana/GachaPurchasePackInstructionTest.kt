package com.tangem.blockchain.collectibles.providers.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaMemoProgram
import com.tangem.blockchain.collectibles.providers.solana.instruction.GachaPurchasePackInstruction
import org.junit.Test
import org.p2p.solanaj.core.PublicKey

internal class GachaPurchasePackInstructionTest {

    @Test
    fun `GIVEN amount fee and memo WHEN creating purchase_pack THEN data is the discriminator then borsh args`() {
        // Act
        val instruction = createInstruction(amount = 250_000_000L, feeAmount = 2_500_000L, memo = "abc")

        // Assert
        // sha256("global:purchase_pack")[0..8] ‖ amount u64 LE ‖ fee_amount u64 LE ‖ string
        val expected = byteArrayOf(43, 116, -121, 75, -5, 67, 81, 26) +
            byteArrayOf(-128, -78, -26, 14, 0, 0, 0, 0) +
            byteArrayOf(-96, 37, 38, 0, 0, 0, 0, 0) +
            byteArrayOf(3, 0, 0, 0) +
            "abc".toByteArray()
        assertThat(instruction.data).isEqualTo(expected)
        assertThat(instruction.programId).isEqualTo(GachaVaultProgram.MAINNET.programId)
    }

    @Test
    fun `GIVEN purchase_pack WHEN listing accounts THEN they follow the IDL order and flags`() {
        // Act
        val instruction = createInstruction(amount = 1L, feeAmount = 0L, memo = "m")

        // Assert
        val actual = instruction.keys.map { Triple(it.publicKey.toBase58(), it.isSigner, it.isWritable) }
        assertThat(actual).containsExactly(
            Triple(CONFIG, false, false),
            Triple(VAULT, false, true),
            Triple(SESSION_KEY, true, false),
            Triple(USDC_MINT, false, false),
            Triple(VAULT_USDC, false, true),
            Triple(GACHA_USDC, false, true),
            Triple(FEE_USDC, false, true),
            Triple(TOKEN_PROGRAM, false, false),
        ).inOrder()
    }

    @Test
    fun `GIVEN a memo WHEN creating the memo instruction THEN it carries the utf8 string and no accounts`() {
        // Act
        val instruction = SolanaMemoProgram.createMemoInstruction("slug-uuid:open")

        // Assert
        assertThat(instruction.programId.toBase58()).isEqualTo("MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr")
        assertThat(instruction.keys).isEmpty()
        assertThat(instruction.data).isEqualTo("slug-uuid:open".toByteArray())
    }

    private fun createInstruction(amount: Long, feeAmount: Long, memo: String) = GachaPurchasePackInstruction.create(
        programId = GachaVaultProgram.MAINNET.programId,
        config = PublicKey(CONFIG),
        vault = PublicKey(VAULT),
        sessionKey = PublicKey(SESSION_KEY),
        usdcMint = PublicKey(USDC_MINT),
        vaultUsdc = PublicKey(VAULT_USDC),
        gachaUsdc = PublicKey(GACHA_USDC),
        feeUsdc = PublicKey(FEE_USDC),
        amount = amount,
        feeAmount = feeAmount,
        memo = memo,
    )

    private companion object {
        const val CONFIG = "6KYqD3JnqeqGVQfF2f5FrxKKNuKvsb1LS2TFrd25o6C7"
        const val VAULT = "6AKsbXpShuotdPM2PSjnmtf6y1gy5JVa93g9pb2bE8Tu"
        const val SESSION_KEY = "CfzgiAsor8k46oAr1zLybapCbAK44892DYxBJUerNX31"
        const val USDC_MINT = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        const val VAULT_USDC = "DDNGkb4JqVArVD5rBkMrMjEyoRu7uyvHzQjTZ1hVvSw2"
        const val GACHA_USDC = "D9CEogjHA6CpS12F8St9zpSco7pQKJB5uR1RqDsuzQZk"
        const val FEE_USDC = "F8Svzbz9geNzLYEo6dtyEYhXwTkKT6auJcpC4Nx5aGAB"
        const val TOKEN_PROGRAM = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
    }
}