package com.tangem.blockchain.blockchains.solana.gasless

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessInstructionRule.Effect
import org.junit.Test

internal class SolanaGaslessInstructionRuleTest {

    private val program = ByteArray(32) { 0x16 }

    @Test
    fun `GIVEN Anchor instruction name WHEN anchor THEN discriminator matches the IDL`() {
        val rule = SolanaGaslessInstructionRule.anchor(program, "init_vault", Effect.ExcludedFromGasless)

        val expected = byteArrayOf(77, 79, 85, 150.toByte(), 33, 217.toByte(), 52, 106)
        assertThat(rule.discriminator).isEqualTo(expected)
    }

    @Test
    fun `GIVEN two rules with equal bytes WHEN compared THEN equal`() {
        val first = SolanaGaslessInstructionRule.anchor(program, "init_vault", Effect.ExcludedFromGasless)
        val second = SolanaGaslessInstructionRule.anchor(program.copyOf(), "init_vault", Effect.ExcludedFromGasless)

        assertThat(first).isEqualTo(second)
        assertThat(first.hashCode()).isEqualTo(second.hashCode())
    }

    @Test
    fun `GIVEN rule with empty discriminator WHEN matches THEN only empty data matches`() {
        val rule = SolanaGaslessInstructionRule(program, byteArrayOf(), Effect.ExcludedFromGasless)

        assertThat(rule.matches(program, byteArrayOf())).isTrue()
        assertThat(rule.matches(program, byteArrayOf(0))).isFalse()
    }

    @Test
    fun `GIVEN rule WHEN matches THEN data must start with the discriminator of the same program`() {
        val rule = SolanaGaslessInstructionRule(program, byteArrayOf(1, 2), Effect.ExcludedFromGasless)

        assertThat(rule.matches(program, byteArrayOf(1, 2, 3))).isTrue()
        assertThat(rule.matches(program, byteArrayOf(1))).isFalse()
        assertThat(rule.matches(program, byteArrayOf(2, 1, 3))).isFalse()
        assertThat(rule.matches(ByteArray(32), byteArrayOf(1, 2, 3))).isFalse()
    }
}