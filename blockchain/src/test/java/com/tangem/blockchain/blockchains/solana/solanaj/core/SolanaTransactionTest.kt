package com.tangem.blockchain.blockchains.solana.solanaj.core

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.p2p.solanaj.core.PublicKey
import org.p2p.solanaj.core.TransactionInstruction
import org.p2p.solanaj.programs.SystemProgram

internal class SolanaTransactionTest {

    private val feePayer = PublicKey(ByteArray(32) { 0x11 })
    private val coSigner = PublicKey(ByteArray(32) { 0x22 })

    @Test
    fun `GIVEN one signer WHEN getUnsignedWireBytes THEN one empty slot precedes the message`() {
        // Arrange
        val transaction = transaction(SystemProgram.transfer(feePayer, PublicKey(ByteArray(32) { 0x33 }), 1))

        // Act
        val wire = transaction.getUnsignedWireBytes()

        // Assert
        assertThat(wire).isEqualTo(byteArrayOf(1) + ByteArray(64) + transaction.getSerializedMessage())
    }

    @Test
    fun `GIVEN two signers WHEN getUnsignedWireBytes THEN two empty slots precede the message`() {
        // Arrange
        val transaction = transaction(SystemProgram.transfer(coSigner, feePayer, 1))

        // Act
        val wire = transaction.getUnsignedWireBytes()

        // Assert
        assertThat(wire).isEqualTo(byteArrayOf(2) + ByteArray(128) + transaction.getSerializedMessage())
    }

    private fun transaction(instruction: TransactionInstruction) = SolanaTransaction(feePayer).apply {
        addInstruction(instruction)
        setRecentBlockHash(PublicKey(ByteArray(32) { 0x44 }).toBase58())
    }
}