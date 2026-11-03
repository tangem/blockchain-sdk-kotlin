package com.tangem.blockchain.collectibles.providers.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.collectibles.providers.solana.model.GachaVaultParser
import org.junit.Test
import org.p2p.solanaj.core.PublicKey
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Synthetic: the devnet deployment has no live vault (the smoke run closed its one). The account is assembled from
 * the IDL layout, with distinct values in every field so a swapped offset shows up.
 */
internal class GachaVaultParserTest {

    private val address = PublicKey("6AKsbXpShuotdPM2PSjnmtf6y1gy5JVa93g9pb2bE8Tu")

    private val data: ByteArray = ByteBuffer.allocate(ACCOUNT_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        .put(GachaVaultProgram.discriminator(211, 8, 232, 43, 2, 152, 117, 119))
        .put(PublicKey(OWNER).toByteArray())
        .put(PublicKey(SESSION_KEY).toByteArray())
        .putLong(300_000_000L)
        .putLong(1_000_000_000L)
        .putLong(50_500_000L)
        .putLong(20_760L)
        .put(253.toByte())
        .array()

    @Test
    fun `a vault account is parsed field by field`() {
        val vault = requireNotNull(GachaVaultParser.parse(address, data))

        assertThat(vault.address).isEqualTo(address.toBase58())
        assertThat(vault.owner).isEqualTo(OWNER)
        assertThat(vault.sessionKey).isEqualTo(SESSION_KEY)
        assertThat(vault.perSpinCap).isEqualTo(300_000_000L)
        assertThat(vault.dailyCap).isEqualTo(1_000_000_000L)
        assertThat(vault.spentToday).isEqualTo(50_500_000L)
        assertThat(vault.dayIndex).isEqualTo(20_760L)
    }

    @Test
    fun `fields appended by a compatible upgrade are ignored`() {
        val grown = data + ByteArray(16) { 0x7F }

        assertThat(GachaVaultParser.parse(address, grown)).isEqualTo(GachaVaultParser.parse(address, data))
    }

    @Test
    fun `an account of another type is rejected`() {
        // A Config account read at the vault address would otherwise be parsed into plausible-looking addresses.
        val configDiscriminator = GachaVaultProgram.discriminator(155, 12, 170, 224, 30, 250, 204, 130)
        val foreign = configDiscriminator + data.copyOfRange(configDiscriminator.size, data.size)

        assertThat(GachaVaultParser.parse(address, foreign)).isNull()
    }

    @Test
    fun `truncated data is rejected`() {
        assertThat(GachaVaultParser.parse(address, data.copyOf(data.size - 1))).isNull()
        assertThat(GachaVaultParser.parse(address, ByteArray(0))).isNull()
    }

    private companion object {
        const val ACCOUNT_SIZE = 137
        const val OWNER = "CfzgiAsor8k46oAr1zLybapCbAK44892DYxBJUerNX31"
        const val SESSION_KEY = "9ZSgA3PMjeAU8K6CWzgJ8oDnhZwwSgHZu6KP3X95t7Jq"
    }
}